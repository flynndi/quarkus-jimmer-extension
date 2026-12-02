package io.quarkiverse.jimmer.deployment;

import java.beans.Introspector;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Default;
import jakarta.inject.Named;
import jakarta.inject.Singleton;

import org.babyfish.jimmer.sql.Entity;
import org.babyfish.jimmer.sql.GeneratedValue;
import org.babyfish.jimmer.sql.JSqlClient;
import org.babyfish.jimmer.sql.JoinTable;
import org.babyfish.jimmer.sql.LogicalDeleted;
import org.babyfish.jimmer.sql.TransientResolver;
import org.babyfish.jimmer.sql.ast.impl.table.TableImplementor;
import org.babyfish.jimmer.sql.ast.table.WeakJoin;
import org.babyfish.jimmer.sql.ast.table.spi.AbstractTypedTable;
import org.babyfish.jimmer.sql.ast.table.spi.UsingWeakJoinMetadataParser;
import org.babyfish.jimmer.sql.dialect.Dialect;
import org.babyfish.jimmer.sql.kt.KSqlClient;
import org.babyfish.jimmer.sql.meta.LogicalDeletedLongGenerator;
import org.babyfish.jimmer.sql.meta.LogicalDeletedUUIDGenerator;
import org.babyfish.jimmer.sql.meta.LogicalDeletedValueGenerator;
import org.babyfish.jimmer.sql.meta.UserIdGenerator;
import org.babyfish.jimmer.sql.runtime.JSqlClientImplementor;
import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTransformation;
import org.jboss.jandex.AnnotationValue;
import org.jboss.jandex.ClassType;
import org.jboss.jandex.DotName;
import org.jboss.jandex.ParameterizedType;
import org.jboss.jandex.Type;

import io.quarkiverse.jimmer.deployment.cfg.JimmerBuildConditions.Enabled;
import io.quarkiverse.jimmer.deployment.cfg.JimmerBuildConditions.JavaEnabled;
import io.quarkiverse.jimmer.deployment.cfg.JimmerBuildConditions.KotlinEnabled;
import io.quarkiverse.jimmer.deployment.cfg.JimmerDataSourceActivation;
import io.quarkiverse.jimmer.runtime.SqlClientCreators;
import io.quarkiverse.jimmer.runtime.cfg.JimmerBuildTimeConfig;
import io.quarkiverse.jimmer.runtime.cfg.JimmerRuntimeConfig;
import io.quarkiverse.jimmer.runtime.dialect.DialectResolver;
import io.quarkiverse.jimmer.runtime.event.QuarkusEventDispatcher;
import io.quarkiverse.jimmer.runtime.lifecycle.JSqlClientDestroyer;
import io.quarkiverse.jimmer.runtime.lifecycle.KSqlClientDestroyer;
import io.quarkiverse.jimmer.runtime.util.Constant;
import io.quarkus.agroal.DataSource;
import io.quarkus.agroal.runtime.AgroalDataSourceUtil;
import io.quarkus.agroal.spi.JdbcDataSourceBuildItem;
import io.quarkus.agroal.spi.JdbcDataSourceSchemaReadyBuildItem;
import io.quarkus.arc.*;
import io.quarkus.arc.deployment.*;
import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.datasource.common.runtime.DataSourceUtil;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.BuildSteps;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.IndexDependencyBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageResourceBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassConditionBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveFieldBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveMethodBuildItem;

@BuildSteps(onlyIf = Enabled.class)
final class JimmerProcessor {

    private static final String FEATURE = "jimmer";

    @BuildStep
    FeatureBuildItem feature() {
        return new FeatureBuildItem(FEATURE);
    }

    @BuildStep
    void indexJimmer(BuildProducer<IndexDependencyBuildItem> indexDependency) {
        indexDependency.produce(new IndexDependencyBuildItem("org.babyfish.jimmer", "jimmer-core"));
        indexDependency.produce(new IndexDependencyBuildItem("org.babyfish.jimmer", "jimmer-sql"));
    }

    @BuildStep(onlyIf = KotlinEnabled.class)
    void indexJimmerForKotlin(BuildProducer<IndexDependencyBuildItem> indexDependency) {
        indexDependency.produce(new IndexDependencyBuildItem("org.babyfish.jimmer", "jimmer-core-kotlin"));
        indexDependency.produce(new IndexDependencyBuildItem("org.babyfish.jimmer", "jimmer-sql-kotlin"));
    }

    @BuildStep
    void registerGeneratedTableReflection(CombinedIndexBuildItem combinedIndex,
            BuildProducer<ReflectiveMethodBuildItem> constructors,
            BuildProducer<ReflectiveFieldBuildItem> fields) {
        for (var entity : combinedIndex.getIndex().getAnnotations(DotName.createSimple(Entity.class))) {
            String entityName = entity.target().asClass().name().toString();
            for (String suffix : List.of("Table", "TableEx")) {
                var table = combinedIndex.getComputingIndex().getClassByName(DotName.createSimple(entityName + suffix));
                // Kotlin entities and models generated without Java tables do not have these classes.
                if (table == null) {
                    continue;
                }
                // TableProxies reads the public root field on both table types, but constructs only TableEx.
                if (suffix.equals("TableEx")) {
                    for (var parameter : List.of(TableImplementor.class, AbstractTypedTable.DelayedOperation.class)) {
                        var constructor = table.method("<init>", ClassType.create(parameter));
                        if (constructor != null && Modifier.isPublic(constructor.flags())) {
                            constructors
                                    .produce(new ReflectiveMethodBuildItem("Jimmer generated table construction", constructor));
                        }
                    }
                }
                var root = table.field("$");
                if (root != null && Modifier.isPublic(root.flags()) && Modifier.isStatic(root.flags())) {
                    fields.produce(new ReflectiveFieldBuildItem(root));
                }
            }
        }
    }

    @BuildStep
    void registerWeakJoinConstructors(CombinedIndexBuildItem combinedIndex,
            BuildProducer<ReflectiveMethodBuildItem> reflection) {
        var index = combinedIndex.getIndex();
        for (var join : index.getAllKnownImplementors(DotName.createSimple(WeakJoin.class))) {
            if (!Modifier.isAbstract(join.flags())) {
                var constructor = join.method("<init>");
                // WeakJoinHandle accepts non-public no-arg constructors and makes them accessible.
                if (constructor != null) {
                    reflection.produce(new ReflectiveMethodBuildItem(constructor));
                }
            }
        }
        var parserNames = new HashSet<DotName>();
        for (var using : index.getAnnotations(DotName.createSimple(UsingWeakJoinMetadataParser.class))) {
            parserNames.add(using.value().asClass().name());
        }
        for (var parserName : parserNames) {
            var parser = combinedIndex.getComputingIndex().getClassByName(parserName);
            if (parser != null && !Modifier.isAbstract(parser.flags())) {
                var constructor = parser.method("<init>");
                if (constructor != null && Modifier.isPublic(constructor.flags())) {
                    reflection.produce(new ReflectiveMethodBuildItem(constructor));
                }
            }
        }
    }

    @BuildStep
    void registerDialectConstructors(CombinedIndexBuildItem combinedIndex,
            BuildProducer<ReflectiveMethodBuildItem> constructors,
            BuildProducer<ReflectiveClassConditionBuildItem> conditions) {
        var index = combinedIndex.getComputingIndex();
        // jimmer-sql is indexed along with the application, so the same rules cover built-in and custom dialects.
        for (var dialect : combinedIndex.getIndex().getAllKnownImplementors(DotName.createSimple(Dialect.class))) {
            String driverType = null;
            for (var type = dialect; type != null && type.superName() != null; type = index.getClassByName(type.superName())) {
                driverType = DialectResolver.optionalDriverClass(type.name().toString());
                if (driverType != null) {
                    break;
                }
            }
            if (driverType != null && !QuarkusClassLoader.isClassPresentAtRuntime(driverType)) {
                // Also guard registrations contributed by other extensions for this dialect.
                conditions.produce(new ReflectiveClassConditionBuildItem(dialect.name().toString(), driverType));
                continue;
            }
            var constructor = dialect.method("<init>");
            if (!Modifier.isAbstract(dialect.flags()) && constructor != null && Modifier.isPublic(constructor.flags())) {
                constructors.produce(new ReflectiveMethodBuildItem("Jimmer configured dialect construction", constructor));
            }
        }
    }

    @BuildStep
    void registerGeneratorConstructors(CombinedIndexBuildItem combinedIndex,
            BuildProducer<ReflectiveMethodBuildItem> reflection) {
        var index = combinedIndex.getIndex();
        var generatorNames = new HashSet<DotName>();
        // Jimmer chooses these defaults for long/UUID logical deletion without an explicit generatorType.
        generatorNames.add(DotName.createSimple(LogicalDeletedLongGenerator.class));
        generatorNames.add(DotName.createSimple(LogicalDeletedUUIDGenerator.class));
        for (Class<?> annotationType : List.of(GeneratedValue.class, LogicalDeleted.class, JoinTable.class)) {
            for (var annotation : index.getAnnotations(DotName.createSimple(annotationType))) {
                if (annotationType == JoinTable.class) {
                    var filter = annotation.value("logicalDeletedFilter");
                    if (filter == null) {
                        continue;
                    }
                    annotation = filter.asNested();
                }
                var generatorType = annotation.value("generatorType");
                if (generatorType != null) {
                    generatorNames.add(generatorType.asClass().name());
                }
            }
        }
        generatorNames.remove(DotName.createSimple(UserIdGenerator.None.class));
        generatorNames.remove(DotName.createSimple(LogicalDeletedValueGenerator.None.class));
        for (var generatorName : generatorNames) {
            // The explicitly referenced generator may live in a dependency without a Jandex index.
            var generator = combinedIndex.getComputingIndex().getClassByName(generatorName);
            if (generator == null || Modifier.isAbstract(generator.flags())) {
                continue;
            }
            var constructor = generator.method("<init>");
            // StrategyProvider uses only a public no-arg constructor when ArC does not supply the generator.
            // Constructors used for CDI injection do not need reflective registration.
            if (constructor != null && Modifier.isPublic(constructor.flags())) {
                reflection.produce(new ReflectiveMethodBuildItem(constructor));
            }
        }
    }

    @BuildStep
    void retainJimmerExtensionPoints(BuildProducer<UnremovableBeanBuildItem> unremovableBeans) {
        // These beans are discovered dynamically while constructing each SQL client.
        unremovableBeans.produce(UnremovableBeanBuildItem.beanTypes(
                org.babyfish.jimmer.sql.di.UserIdGeneratorProvider.class,
                org.babyfish.jimmer.sql.di.LogicalDeletedValueGeneratorProvider.class,
                org.babyfish.jimmer.sql.di.TransientResolverProvider.class,
                org.babyfish.jimmer.sql.di.AopProxyProvider.class,
                org.babyfish.jimmer.sql.meta.UserIdGenerator.class,
                org.babyfish.jimmer.sql.meta.LogicalDeletedValueGenerator.class,
                TransientResolver.class,
                org.babyfish.jimmer.sql.runtime.EntityManager.class,
                org.babyfish.jimmer.sql.meta.DatabaseSchemaStrategy.class,
                org.babyfish.jimmer.sql.meta.DatabaseNamingStrategy.class,
                org.babyfish.jimmer.sql.meta.MetaStringResolver.class,
                org.babyfish.jimmer.sql.dialect.Dialect.class,
                io.quarkiverse.jimmer.runtime.dialect.DialectDetector.class,
                org.babyfish.jimmer.sql.runtime.Executor.class,
                org.babyfish.jimmer.sql.runtime.SqlFormatter.class,
                org.babyfish.jimmer.sql.runtime.ConnectionManager.class,
                org.babyfish.jimmer.sql.runtime.MicroServiceExchange.class,
                org.babyfish.jimmer.sql.runtime.ScalarProvider.class,
                org.babyfish.jimmer.sql.runtime.ExceptionTranslator.class,
                org.babyfish.jimmer.sql.DraftInterceptor.class,
                org.babyfish.jimmer.sql.cache.CacheFactory.class,
                org.babyfish.jimmer.sql.cache.CacheOperator.class,
                org.babyfish.jimmer.sql.cache.CacheAbandonedCallback.class,
                org.babyfish.jimmer.sql.filter.Filter.class,
                org.babyfish.jimmer.sql.runtime.Customizer.class,
                org.babyfish.jimmer.sql.runtime.Initializer.class));
        // Keep Kotlin extension points available to manual Kotlin clients too, without loading optional types.
        unremovableBeans.produce(UnremovableBeanBuildItem.beanTypes(
                DotName.createSimple("org.babyfish.jimmer.sql.kt.filter.KFilter"),
                DotName.createSimple("org.babyfish.jimmer.sql.kt.cfg.KCustomizer"),
                DotName.createSimple("org.babyfish.jimmer.sql.kt.cfg.KInitializer")));
        unremovableBeans.produce(new UnremovableBeanBuildItem(bean -> bean.getTypes().stream()
                .anyMatch(type -> type.kind() == Type.Kind.PARAMETERIZED_TYPE
                        && type.name().equals(DotName.createSimple(Consumer.class))
                        && type.asParameterizedType().arguments().get(0).name()
                                .equals(DotName.createSimple(JSqlClient.Builder.class)))));
    }

    @BuildStep
    IgnoreSplitPackageBuildItem splitPackages() {
        return new IgnoreSplitPackageBuildItem(List.of("org.babyfish.jimmer", "org.babyfish.jimmer.sql"));
    }

    @BuildStep
    AnnotationsTransformerBuildItem transform(CustomScopeAnnotationsBuildItem customScopes) {
        return new AnnotationsTransformerBuildItem(AnnotationTransformation.forClasses()
                .whenClass(classInfo -> classInfo.interfaceNames().contains(
                        DotName.createSimple(TransientResolver.class.getName())) && customScopes.isScopeDeclaredOn(classInfo))
                .transform(transformationContext -> {
                    transformationContext.add(AnnotationInstance.builder(Named.class)
                            .add(AnnotationValue.createStringValue("value",
                                    Introspector.decapitalize(transformationContext.declaration().asClass().simpleName())))
                            .build());
                }));
    }

    @BuildStep
    SyntheticBeanBuildItem registerDataSourceDialects(ServiceRegistrar serviceRegistrar,
            List<JdbcDataSourceBuildItem> dataSources) {
        Map<String, String> dbKinds = new LinkedHashMap<>();
        Map<String, String> dbVersions = new LinkedHashMap<>();
        for (JdbcDataSourceBuildItem dataSource : dataSources) {
            if (dataSource.getDbKind() != null) {
                dbKinds.put(dataSource.getName(), dataSource.getDbKind());
            }
            dataSource.getDbVersion().ifPresent(version -> dbVersions.put(dataSource.getName(), version));
        }
        Map<String, String> kinds = Map.copyOf(dbKinds);
        Map<String, String> versions = Map.copyOf(dbVersions);
        serviceRegistrar.forService(DialectResolver.class)
                .atPhase(Phase.STATIC_INIT)
                .onStart(ctx -> new DialectResolver(kinds, versions));
        return SyntheticBeanBuildItem.configure(DialectResolver.class)
                .serviceValue(DialectResolver.class)
                .scope(Singleton.class)
                .unremovable()
                .done();
    }

    @BuildStep(onlyIf = JavaEnabled.class)
    void generateJSqlClientBeans(BuildProducer<AdditionalBeanBuildItem> additionalBeans,
            BuildProducer<SyntheticBeanBuildItem> syntheticBeans, List<JdbcDataSourceBuildItem> dataSources) {
        if (!dataSources.isEmpty()) {
            additionalBeans.produce(new AdditionalBeanBuildItem(JSqlClient.class, JSqlClientImplementor.class));
        }
        for (JdbcDataSourceBuildItem dataSource : dataSources) {
            // Repositories and Jimmer's microservice exporter expect the CDI proxy to implement JSqlClientImplementor.
            var bean = SyntheticBeanBuildItem.configure(JSqlClientImplementor.class)
                    .addType(JSqlClient.class)
                    .creator(SqlClientCreators.Java.class)
                    .destroyer(JSqlClientDestroyer.class);
            syntheticBeans.produce(sqlClientBean(bean, dataSource.getName()));
        }
    }

    @BuildStep(onlyIf = KotlinEnabled.class)
    void generateKSqlClientBeans(BuildProducer<AdditionalBeanBuildItem> additionalBeans,
            BuildProducer<SyntheticBeanBuildItem> syntheticBeans, List<JdbcDataSourceBuildItem> dataSources) {
        if (!dataSources.isEmpty()) {
            additionalBeans.produce(new AdditionalBeanBuildItem(KSqlClient.class));
        }
        for (JdbcDataSourceBuildItem dataSource : dataSources) {
            var bean = SyntheticBeanBuildItem.configure(KSqlClient.class)
                    .creator(SqlClientCreators.Kotlin.class)
                    .destroyer(KSqlClientDestroyer.class);
            syntheticBeans.produce(sqlClientBean(bean, dataSource.getName()));
        }
    }

    private static SyntheticBeanBuildItem sqlClientBean(SyntheticBeanBuildItem.ExtendedBeanConfigurator bean, String name) {
        boolean isDefault = DataSourceUtil.isDefault(name);
        bean.scope(ApplicationScoped.class)
                .unremovable()
                .param(SqlClientCreators.DATA_SOURCE_NAME, name)
                .addInjectionPoint(ClassType.create(JimmerRuntimeConfig.class))
                .addInjectionPoint(ClassType.create(JimmerBuildTimeConfig.class))
                .addInjectionPoint(ClassType.create(QuarkusEventDispatcher.class))
                .addInjectionPoint(
                        ParameterizedType.create(InjectableInstance.class, ClassType.create(javax.sql.DataSource.class)),
                        isDefault ? AnnotationInstance.builder(Default.class).build()
                                : AnnotationInstance.builder(DataSource.class).add("value", name).build())
                .checkActive(JimmerDataSourceActivation.checkActive(name));
        if (isDefault) {
            bean.addQualifier(Default.class).priority(10);
        } else {
            bean.addQualifier().annotation(DataSource.class).addValue("value", name).done().priority(5);
        }
        return bean.done();
    }

    @BuildStep(onlyIf = JavaEnabled.class)
    void startJSqlClients(ServiceRegistrar serviceRegistrar, List<JdbcDataSourceBuildItem> dataSources) {
        for (JdbcDataSourceBuildItem dataSource : dataSources) {
            String dataSourceName = dataSource.getName();
            serviceRegistrar.forService(List.of("io.quarkiverse.jimmer.sql-client", dataSourceName))
                    .atPhase(Phase.INIT)
                    .require(ArcContainer.class)
                    .after(JimmerDataSourceActivation.class.getName())
                    .afterBuildItem(JdbcDataSourceSchemaReadyBuildItem.class)
                    .before("io.quarkus.arc.startup-event")
                    .onStart((ctx, container) -> {
                        InjectableInstance<JSqlClient> injectableInstance = container.select(JSqlClient.class,
                                AgroalDataSourceUtil.qualifier(dataSourceName));
                        if (!injectableInstance.isResolvable()) {
                            return;
                        }
                        var handle = injectableInstance.getHandle();
                        InjectableBean<?> bean = handle.getBean();
                        if (bean.getKind() == InjectableBean.Kind.SYNTHETIC && bean.isActive()) {
                            ClientProxy.unwrap(handle.get());
                        }
                    });
        }
    }

    @BuildStep(onlyIf = KotlinEnabled.class)
    void startKSqlClients(ServiceRegistrar serviceRegistrar, List<JdbcDataSourceBuildItem> dataSources) {
        for (JdbcDataSourceBuildItem dataSource : dataSources) {
            String dataSourceName = dataSource.getName();
            serviceRegistrar.forService(List.of("io.quarkiverse.jimmer.sql-client", dataSourceName))
                    .atPhase(Phase.INIT)
                    .require(ArcContainer.class)
                    .after(JimmerDataSourceActivation.class.getName())
                    .afterBuildItem(JdbcDataSourceSchemaReadyBuildItem.class)
                    .before("io.quarkus.arc.startup-event")
                    .onStart((ctx, container) -> {
                        InjectableInstance<KSqlClient> injectableInstance = container.select(KSqlClient.class,
                                AgroalDataSourceUtil.qualifier(dataSourceName));
                        if (!injectableInstance.isResolvable()) {
                            return;
                        }
                        var handle = injectableInstance.getHandle();
                        InjectableBean<KSqlClient> bean = handle.getBean();
                        if (bean.getKind() == InjectableBean.Kind.SYNTHETIC && bean.isActive()) {
                            ClientProxy.unwrap(handle.get());
                        }
                    });
        }
    }

    @BuildStep
    void registerNativeImageResources(BuildProducer<NativeImageResourceBuildItem> resource) {
        resource.produce(new NativeImageResourceBuildItem(
                Constant.ENTITIES_RESOURCE,
                Constant.IMMUTABLES_RESOURCE));
    }
}
