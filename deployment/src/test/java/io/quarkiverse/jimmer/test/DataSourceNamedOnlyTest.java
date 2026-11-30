package io.quarkiverse.jimmer.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.inject.Inject;

import org.babyfish.jimmer.sql.JSqlClient;
import org.babyfish.jimmer.sql.cache.TransactionCacheOperator;
import org.babyfish.jimmer.sql.dialect.H2Dialect;
import org.babyfish.jimmer.sql.runtime.JSqlClientImplementor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.jimmer.runtime.cache.impl.TransactionCacheOperatorFlusher;
import io.quarkus.agroal.DataSource;
import io.quarkus.arc.Arc;
import io.quarkus.arc.InactiveBeanException;
import io.quarkus.test.QuarkusExtensionTest;

class DataSourceNamedOnlyTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.datasource.jdbc", "false")
            .overrideConfigKey("quarkus.datasource.books.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.books.jdbc.url", "jdbc:h2:mem:named-only;DB_CLOSE_DELAY=-1")
            .overrideConfigKey("quarkus.datasource.books.jdbc.max-size", "1")
            .overrideConfigKey("quarkus.datasource.books.jdbc.acquisition-timeout", "1s")
            .overrideConfigKey("quarkus.datasource.disabled.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.disabled.active", "false")
            .overrideConfigKey("quarkus.datasource.disabled.jdbc.url", "jdbc:h2:mem:inactive-data-source")
            .overrideConfigKey("quarkus.jimmer.disabled.trigger-type", "TRANSACTION_ONLY")
            .overrideConfigKey("quarkus.datasource.optout.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.optout.jdbc.url", "jdbc:h2:mem:inactive-jimmer")
            .overrideConfigKey("quarkus.jimmer.optout.active", "false")
            .overrideConfigKey("quarkus.jimmer.optout.trigger-type", "TRANSACTION_ONLY");

    @Inject
    @DataSource("books")
    JSqlClient client;

    @Inject
    @DataSource("disabled")
    JSqlClient disabled;

    @Inject
    @DataSource("optout")
    JSqlClient optout;

    @Test
    void namedClientNeedsNoDefaultDataSourceAndDetectsDialectWithOneConnection() {
        JSqlClientImplementor implementation = (JSqlClientImplementor) client;
        assertTrue(Arc.container().select(JSqlClient.class).isUnsatisfied());
        assertInstanceOf(H2Dialect.class, implementation.getDialect());
        int value = implementation.getConnectionManager().execute(connection -> {
            try (var statement = connection.createStatement(); var result = statement.executeQuery("select 1")) {
                assertTrue(result.next());
                return result.getInt(1);
            } catch (java.sql.SQLException e) {
                throw new AssertionError(e);
            }
        });
        assertEquals(1, value);
        assertNotNull(client.getCaches());
    }

    @Test
    void inactiveDataSourceAndOptedOutClientAreSkippedDuringCacheRetry() {
        for (String name : new String[] { "disabled", "optout" }) {
            var qualifier = new DataSource.DataSourceLiteral(name);
            for (Class<?> type : new Class<?>[] { JSqlClient.class, JSqlClientImplementor.class,
                    TransactionCacheOperator.class }) {
                var bean = Arc.container().select(type, qualifier).getHandle().getBean();
                assertNotNull(bean);
                assertFalse(bean.isActive());
            }
        }
        Arc.container().instance(TransactionCacheOperatorFlusher.class).get().retry();
        assertThrows(InactiveBeanException.class, () -> disabled.getCaches());
        assertThrows(InactiveBeanException.class, () -> optout.getCaches());
    }
}
