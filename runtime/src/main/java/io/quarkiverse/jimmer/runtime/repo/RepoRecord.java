package io.quarkiverse.jimmer.runtime.repo;

import java.util.HashMap;
import java.util.Map;

import io.quarkiverse.jimmer.runtime.repo.support.RepoOperationsData;
import io.quarkus.runtime.annotations.Recorder;

/**
 * Internal build-time/runtime bridge for repository entity metadata.
 * Applications use CDI repositories and must not populate this registry themselves.
 */
@Recorder
public class RepoRecord {

    public void registerRepositoryEntities(Map<String, String> entityClassNames) {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        Map<String, Class<?>> entityTypes = new HashMap<>();
        for (var entry : entityClassNames.entrySet()) {
            try {
                entityTypes.put(entry.getKey(), Class.forName(entry.getValue(), false, classLoader));
            } catch (ClassNotFoundException | LinkageError e) {
                throw new IllegalStateException(
                        "Could not load entity " + entry.getValue() + " for repository " + entry.getKey(), e);
            }
        }
        RepoOperationsData.setEntityTypes(entityTypes);
    }
}
