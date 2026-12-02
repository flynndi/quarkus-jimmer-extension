package io.quarkiverse.jimmer.runtime.repo.support;

import java.util.HashMap;
import java.util.Map;

/**
 * Entity types of the application repositories indexed during augmentation.
 */
public final class RepoOperationsData {

    private final Map<String, Class<?>> entityTypes;

    public RepoOperationsData(Map<String, String> entityClassNames) {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        Map<String, Class<?>> resolved = new HashMap<>();
        for (var entry : entityClassNames.entrySet()) {
            try {
                resolved.put(entry.getKey(), Class.forName(entry.getValue(), false, classLoader));
            } catch (ClassNotFoundException | LinkageError e) {
                throw new IllegalStateException(
                        "Could not load entity " + entry.getValue() + " for repository " + entry.getKey(), e);
            }
        }
        entityTypes = Map.copyOf(resolved);
    }

    public Class<?> getEntityClass(Class<?> repositoryClass) {
        // ArC creates subclasses for intercepted/decorated beans. Their repository superclass is indexed.
        for (Class<?> current = repositoryClass; current != null; current = current.getSuperclass()) {
            Class<?> entityClass = entityTypes.get(current.getName());
            if (entityClass != null) {
                return entityClass;
            }
        }
        throw new IllegalArgumentException("No Jimmer entity type was registered for repository " + repositoryClass.getName());
    }
}
