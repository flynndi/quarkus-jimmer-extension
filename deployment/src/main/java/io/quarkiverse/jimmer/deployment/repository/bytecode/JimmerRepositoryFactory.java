package io.quarkiverse.jimmer.deployment.repository.bytecode;

import io.quarkiverse.jimmer.deployment.repository.RepositoryMetadata;
import io.quarkiverse.jimmer.runtime.repository.JRepository;
import io.quarkiverse.jimmer.runtime.repository.KRepository;
import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.gizmo2.Gizmo;

public final class JimmerRepositoryFactory {

    private JimmerRepositoryFactory() {
    }

    public static void generate(Gizmo gizmo, RepositoryMetadata metadata) {
        Class<?> repositoryInterface = metadata.getRepositoryInterface();
        boolean jRepository = JRepository.class.isAssignableFrom(repositoryInterface);
        boolean kRepository = QuarkusClassLoader.isClassPresentAtRuntime("org.babyfish.jimmer.sql.kt.KSqlClient")
                && KRepository.class.isAssignableFrom(repositoryInterface);
        if (jRepository && kRepository) {
            throw new IllegalStateException(
                    "Illegal repository interface \"" +
                            repositoryInterface.getName() +
                            "\", it can not extend both \"" +
                            JRepository.class.getName() +
                            "\" and \"" +
                            KRepository.class.getName() +
                            "\"");
        }
        if (repositoryInterface.getTypeParameters().length != 0) {
            throw new IllegalStateException(
                    "Illegal repository interface \"" +
                            repositoryInterface.getName() +
                            "\", It itself must not contain any generic parameters, " +
                            "because it must solidify the generic parameters for the super interface \"" +
                            (jRepository ? JRepository.class : KRepository.class).getName() +
                            "\"");
        }
        ClassCodeWriter classCodeWriter = jRepository ? new JavaClassCodeWriter(metadata) : new KotlinClassCodeWriter(metadata);
        classCodeWriter.write(gizmo);
    }
}
