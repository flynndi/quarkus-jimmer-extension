package io.quarkiverse.jimmer.deployment.event;

import java.lang.constant.ClassDesc;
import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.enterprise.event.Event;
import jakarta.enterprise.inject.Any;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.babyfish.jimmer.sql.Entity;
import org.babyfish.jimmer.sql.event.EntityEvent;
import org.jboss.jandex.DotName;

import io.quarkiverse.jimmer.deployment.cfg.JimmerBuildConditions.Enabled;
import io.quarkiverse.jimmer.runtime.event.QuarkusEventDispatcher;
import io.quarkiverse.jimmer.runtime.util.Constant;
import io.quarkus.arc.Unremovable;
import io.quarkus.arc.deployment.GeneratedBeanBuildItem;
import io.quarkus.arc.deployment.GeneratedBeanGizmo2Adaptor;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.BuildSteps;
import io.quarkus.deployment.builditem.AdditionalApplicationArchiveMarkerBuildItem;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ConstantBootstrapBuildItem;
import io.quarkus.gizmo2.ClassVersion;
import io.quarkus.gizmo2.Const;
import io.quarkus.gizmo2.GenericType;
import io.quarkus.gizmo2.Gizmo;
import io.quarkus.gizmo2.TypeArgument;
import io.quarkus.gizmo2.desc.ConstructorDesc;
import io.quarkus.gizmo2.desc.FieldDesc;
import io.quarkus.gizmo2.desc.MethodDesc;

@BuildSteps(onlyIf = Enabled.class)
final class JimmerEventProcessor {

    @BuildStep
    AdditionalApplicationArchiveMarkerBuildItem indexEntityLibraries() {
        // Include entity libraries without a Jandex index, using the same marker as Jimmer's EntityManager.
        return new AdditionalApplicationArchiveMarkerBuildItem(Constant.ENTITIES_RESOURCE);
    }

    @BuildStep
    void generateEventDispatcher(CombinedIndexBuildItem index, BuildProducer<GeneratedBeanBuildItem> generatedBeans,
            BuildProducer<ConstantBootstrapBuildItem> constantBootstraps) {
        var entityNames = index.getIndex().getAnnotations(DotName.createSimple(Entity.class)).stream()
                .map(annotation -> annotation.target().asClass().name().toString()).sorted().toList();
        var gizmo = Gizmo.create(new GeneratedBeanGizmo2Adaptor(generatedBeans, constantBootstraps))
                .withVersion(ClassVersion.V21);
        gizmo.class_(QuarkusEventDispatcher.class.getPackageName() + ".GeneratedQuarkusEventDispatcher", dispatcher -> {
            dispatcher.public_();
            dispatcher.extends_(QuarkusEventDispatcher.class);
            dispatcher.addAnnotation(Singleton.class);
            dispatcher.addAnnotation(Unremovable.class);
            // Constructor injection also works when the runtime superclass uses a different dev-mode class loader.
            dispatcher.constructor(constructor -> {
                constructor.public_();
                constructor.addAnnotation(Inject.class);
                var events = constructor.parameter("events", parameter -> {
                    parameter.setType(GenericType.ofClass(Event.class, TypeArgument.of(Object.class)));
                    parameter.addAnnotation(Any.class);
                });
                constructor.body(body -> {
                    body.invokeSpecial(ConstructorDesc.of(QuarkusEventDispatcher.class, Event.class), constructor.this_(),
                            events);
                    body.return_();
                });
            });

            Map<String, FieldDesc> eventFields = new LinkedHashMap<>();
            for (String entityName : entityNames) {
                var entityEvent = GenericType.ofClass(EntityEvent.class, TypeArgument.of(ClassDesc.of(entityName)));
                var field = dispatcher.field("entityEvents" + eventFields.size(), publisher -> {
                    publisher.packagePrivate();
                    // ArC resolves Event<EntityEvent<Book>> from this signature.
                    publisher.setType(GenericType.ofClass(Event.class, TypeArgument.ofExact(entityEvent)));
                    publisher.addAnnotation(Inject.class);
                    publisher.addAnnotation(Any.class);
                });
                eventFields.put(entityName, field);
            }
            dispatcher.method("registerEntityEvents", method -> {
                method.protected_();
                var publishers = method.parameter("publishers", Map.class);
                method.body(body -> {
                    if (!eventFields.isEmpty()) {
                        var loader = body.localVar("loader", body.invokeVirtual(
                                MethodDesc.of(Thread.class, "getContextClassLoader", ClassLoader.class), body.currentThread()));
                        eventFields.forEach((name, field) -> {
                            var entityClass = body.classForName(Const.of(name), Const.of(false), loader);
                            body.withMap(publishers).put(entityClass, method.this_().field(field));
                        });
                    }
                    body.return_();
                });
            });
        });
    }
}
