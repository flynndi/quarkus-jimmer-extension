package io.quarkiverse.jimmer.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.sql.SQLException;

import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.jimmer.runtime.repository.JRepository;
import io.quarkiverse.jimmer.test.model.CdiBook;
import io.quarkus.agroal.DataSource;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.test.QuarkusExtensionTest;

@SuppressWarnings("deprecation")
class RepositoryStartupLifecycleTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = RepositoryStartupTestSupport.application("java",
            DefaultBooks.class, NamedBooks.class, StartupData.class);

    @Inject
    DefaultBooks defaults;

    @Inject
    @DataSource("books")
    NamedBooks named;

    @Test
    void readsFromBothValidatedDataSources() {
        assertEquals("Default", defaults.findById(1L).orElseThrow().name());
        assertEquals("Named", named.findById(1L).orElseThrow().name());
        assertNull(defaults.sql().validateDatabase());
        assertNull(named.sql().validateDatabase());
    }

    public interface DefaultBooks extends JRepository<CdiBook, Long> {
    }

    @DataSource("books")
    public interface NamedBooks extends JRepository<CdiBook, Long> {
    }

    @Singleton
    public static class StartupData {

        void initialize(@Observes StartupEvent event, DefaultBooks defaults, @DataSource("books") NamedBooks named,
                javax.sql.DataSource defaultDataSource, @DataSource("books") javax.sql.DataSource namedDataSource)
                throws SQLException {
            assertNull(defaults.sql().validateDatabase());
            assertNull(named.sql().validateDatabase());
            RepositoryStartupTestSupport.insertBook(defaultDataSource, "Default");
            RepositoryStartupTestSupport.insertBook(namedDataSource, "Named");
        }
    }
}
