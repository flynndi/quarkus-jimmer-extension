package io.quarkiverse.jimmer.test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.quarkiverse.jimmer.runtime.repo.RepoRecord;
import io.quarkiverse.jimmer.runtime.repo.support.RepoOperationsData;

class RepoRecordTest {

    @Test
    void resolvesEntitiesWithoutInitializationBeforePublishingRepositoryMappings() {
        String entity = LoadOnlyEntity.class.getName();
        String missingEntity = "example.MissingEntity";
        String missingRepository = "example.MissingRepository";
        Map<String, String> mappings = new LinkedHashMap<>();
        mappings.put(RepoRecordTest.class.getName(), entity);
        mappings.put(missingRepository, missingEntity);

        Set<String> requested = new HashSet<>();
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        ClassLoader loader = new ClassLoader(original) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                requested.add(name);
                return super.loadClass(name, resolve);
            }
        };
        IllegalStateException failure;
        try {
            Thread.currentThread().setContextClassLoader(loader);
            failure = assertThrows(IllegalStateException.class, () -> new RepoRecord().registerRepositoryEntities(mappings));
        } finally {
            Thread.currentThread().setContextClassLoader(original);
        }

        assertTrue(requested.contains(entity));
        assertTrue(requested.contains(missingEntity));
        assertTrue(failure.getMessage().contains(missingRepository));
        assertTrue(failure.getMessage().contains(missingEntity));
        assertInstanceOf(ClassNotFoundException.class, failure.getCause());
        assertThrows(IllegalArgumentException.class, () -> RepoOperationsData.getEntityClass(RepoRecordTest.class));
    }

    static class LoadOnlyEntity {
        static {
            fail("Resolving the entity class must not initialize it");
        }
    }
}
