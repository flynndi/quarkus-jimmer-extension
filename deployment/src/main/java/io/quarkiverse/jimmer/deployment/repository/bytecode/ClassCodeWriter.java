package io.quarkiverse.jimmer.deployment.repository.bytecode;

import java.lang.constant.ClassDesc;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.babyfish.jimmer.meta.ImmutableType;

import io.quarkiverse.jimmer.deployment.repository.RepositoryMetadata;
import io.quarkiverse.jimmer.runtime.repository.parser.Context;
import io.quarkiverse.jimmer.runtime.repository.parser.QueryPlan;
import io.quarkus.agroal.DataSource;
import io.quarkus.arc.Unremovable;
import io.quarkus.datasource.common.runtime.DataSourceUtil;
import io.quarkus.gizmo2.Const;
import io.quarkus.gizmo2.Gizmo;
import io.quarkus.gizmo2.creator.ClassCreator;
import io.quarkus.gizmo2.creator.ModifierFlag;
import io.quarkus.gizmo2.desc.ClassMethodDesc;
import io.quarkus.gizmo2.desc.ConstructorDesc;
import io.quarkus.gizmo2.desc.FieldDesc;
import io.quarkus.gizmo2.desc.MethodDesc;
import io.quarkus.runtime.util.HashUtil;

abstract class ClassCodeWriter {

    final RepositoryMetadata metadata;
    final Context ctx = new Context();
    final ClassDesc implType;
    final FieldDesc domainTypeField;

    private final Class<?> sqlClientType;
    private final Class<?> superType;

    protected ClassCodeWriter(RepositoryMetadata metadata, Class<?> sqlClientType, Class<?> superType) {
        this.metadata = metadata;
        this.sqlClientType = sqlClientType;
        this.superType = superType;
        String interfaceName = metadata.getRepositoryInterface().getName();
        // Keep the generated bean name stable across generator versions.
        this.implType = ClassDesc.of(interfaceName + "_" + HashUtil.sha1(interfaceName.replace('.', '/')) + "Impl");
        this.domainTypeField = FieldDesc.of(implType, "DOMAIN_TYPE", ImmutableType.class);
    }

    void write(Gizmo gizmo) {
        gizmo.class_(implType, cc -> {
            cc.public_();
            cc.removeFlag(ModifierFlag.SYNTHETIC);
            cc.extends_(superType);
            cc.implements_(metadata.getRepositoryInterface());
            cc.addAnnotation(Singleton.class);
            cc.addAnnotation(Unremovable.class);
            String dataSource = metadata.getDataSourceName();
            boolean named = !DataSourceUtil.isDefault(dataSource);
            if (named) {
                cc.addAnnotation(DataSource.class, a -> a.add("value", dataSource));
            }
            cc.constructor(ctor -> {
                ctor.public_();
                ctor.addAnnotation(Inject.class);
                var sql = ctor.parameter("sql", p -> {
                    p.setType(sqlClientType);
                    if (named) {
                        p.addAnnotation(DataSource.class, a -> a.add("value", dataSource));
                    }
                });
                ctor.body(b -> {
                    b.invokeSpecial(ConstructorDesc.of(superType, sqlClientType, Class.class),
                            ctor.this_(), sql, Const.of(metadata.getDomainType()));
                    b.return_();
                });
            });
            cc.constructor(ctor -> {
                ctor.public_();
                ctor.body(b -> {
                    b.invokeSpecial(ConstructorDesc.of(superType, sqlClientType), ctor.this_(), Const.ofNull(sqlClientType));
                    b.return_();
                });
            });

            List<MethodCodeWriter> writers = new ArrayList<>();
            Map<String, Integer> counts = new HashMap<>();
            for (Method method : metadata.getRepositoryInterface().getMethods()) {
                if (Modifier.isStatic(method.getModifiers()) || method.getDeclaringClass().isAssignableFrom(superType)) {
                    continue;
                }
                int count = counts.merge(method.getName(), 1, Integer::sum);
                if (!method.isDefault()) {
                    writers.add(createMethodCodeWriter(method, count == 1 ? method.getName() : method.getName() + ":" + count));
                }
            }
            writeQueryPlanFields(cc, writers.stream().filter(writer -> writer.getDefaultImplMethod() == null).toList());
            writers.forEach(writer -> writer.write(cc));
        });
    }

    private void writeQueryPlanFields(ClassCreator cc, List<MethodCodeWriter> derivedMethods) {
        if (derivedMethods.isEmpty()) {
            return;
        }
        var domainType = cc.staticField(domainTypeField.name(), field -> {
            field.private_();
            field.final_();
            field.setType(ImmutableType.class);
            field.setInitializer(b -> b.yield(b.invokeStatic(MethodDesc.of(ImmutableType.class, "get",
                    ImmutableType.class, Class.class), Const.of(metadata.getDomainType()))));
        });
        for (MethodCodeWriter writer : derivedMethods) {
            cc.staticField(writer.queryPlanFieldName(), field -> {
                field.private_();
                field.final_();
                field.setType(QueryPlan.class);
                var factory = ClassMethodDesc.of(implType, writer.queryPlanFactoryName(), QueryPlan.class, ImmutableType.class);
                field.setInitializer(b -> b.yield(b.invokeStatic(factory, domainType)));
            });
        }
    }

    protected abstract MethodCodeWriter createMethodCodeWriter(Method method, String id);
}
