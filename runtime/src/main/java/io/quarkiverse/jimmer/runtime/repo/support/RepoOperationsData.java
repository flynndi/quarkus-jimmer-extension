package io.quarkiverse.jimmer.runtime.repo.support;

import java.util.Map;

/**
 * Internal entity-type registry populated by the extension during initialization.
 * Its public visibility supports the recorder and repository implementations;
 * it is not an application registration API.
 */
public class RepoOperationsData {

    private static volatile Map<String, Class<?>> entityTypes = Map.of();

    public static void setEntityTypes(Map<String, Class<?>> entityTypes) {
        RepoOperationsData.entityTypes = Map.copyOf(entityTypes);
    }

    public static Class<?> getEntityClass(Class<?> repositoryClass) {
        Map<String, Class<?>> registeredTypes = entityTypes;
        // ArC creates subclasses for intercepted/decorated beans. Their repository superclass is indexed.
        for (Class<?> current = repositoryClass; current != null; current = current.getSuperclass()) {
            Class<?> entityClass = registeredTypes.get(current.getName());
            if (entityClass != null) {
                return entityClass;
            }
        }
        throw new IllegalArgumentException("No Jimmer entity type was registered for repository " + repositoryClass.getName());
    }
}
