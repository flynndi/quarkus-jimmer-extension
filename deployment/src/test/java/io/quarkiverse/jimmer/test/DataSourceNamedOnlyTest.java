package io.quarkiverse.jimmer.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.babyfish.jimmer.sql.JSqlClient;
import org.babyfish.jimmer.sql.cache.CacheOperator;
import org.babyfish.jimmer.sql.cache.TransactionCacheOperator;
import org.babyfish.jimmer.sql.dialect.H2Dialect;
import org.babyfish.jimmer.sql.runtime.Customizer;
import org.babyfish.jimmer.sql.runtime.Initializer;
import org.babyfish.jimmer.sql.runtime.JSqlClientImplementor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.jimmer.runtime.cache.impl.ManagedTransactionCacheOperator;
import io.quarkiverse.jimmer.runtime.cache.impl.TransactionCacheOperatorFlusher;
import io.quarkus.agroal.DataSource;
import io.quarkus.arc.Arc;
import io.quarkus.arc.InactiveBeanException;
import io.quarkus.runtime.util.ExceptionUtil;
import io.quarkus.test.QuarkusExtensionTest;

class DataSourceNamedOnlyTest {

    private static final DataSource.DataSourceLiteral BOOKS = new DataSource.DataSourceLiteral("books");

    @RegisterExtension
    static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
            .withApplicationRoot(archive -> archive.addClass(ClientHooks.class))
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.datasource.jdbc", "false")
            .overrideConfigKey("quarkus.datasource.books.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.books.jdbc.url", "jdbc:h2:mem:named-only;DB_CLOSE_DELAY=-1")
            .overrideConfigKey("quarkus.datasource.books.jdbc.max-size", "1")
            .overrideConfigKey("quarkus.datasource.books.jdbc.acquisition-timeout", "1s")
            .overrideConfigKey("quarkus.jimmer.books.trigger-type", "TRANSACTION_ONLY")
            .overrideConfigKey("quarkus.datasource.disabled.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.disabled.active", "false")
            .overrideConfigKey("quarkus.datasource.disabled.jdbc.url", "jdbc:h2:mem:inactive-data-source")
            .overrideConfigKey("quarkus.jimmer.disabled.trigger-type", "TRANSACTION_ONLY");

    @Inject
    @DataSource("books")
    JSqlClient client;

    @Inject
    @DataSource("disabled")
    JSqlClient disabled;

    @Inject
    @DataSource("books")
    ClientHooks hooks;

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
    void cacheRetrySkipsTheInactiveDataSource() {
        var qualifier = new DataSource.DataSourceLiteral("disabled");
        for (Class<?> type : new Class<?>[] { JSqlClient.class, JSqlClientImplementor.class, TransactionCacheOperator.class }) {
            var bean = Arc.container().select(type, qualifier).getHandle().getBean();
            assertNotNull(bean);
            assertFalse(bean.isActive());
        }
        Arc.container().instance(TransactionCacheOperatorFlusher.class).get().retry();
        assertThrows(InactiveBeanException.class, () -> disabled.getCaches());
    }

    @Test
    void destroyingAClientWithABuilderOverrideKeepsTheUnusedDefaultOperator() {
        Arc.container().instance(JSqlClient.class, BOOKS).destroy();
        var defaults = Arc.container().select(ManagedTransactionCacheOperator.class, BOOKS);
        var unused = defaults.get();
        var replacement = new ManagedTransactionCacheOperator();
        hooks.nextOperator = replacement;

        var handle = Arc.container().instance(JSqlClientImplementor.class, BOOKS);
        assertSame(replacement, handle.get().getCacheOperator());
        handle.destroy();
        assertSame(unused, defaults.get());
    }

    @Test
    void retriesWithAFreshOperatorAfterAnInitializerRejectsTheClient() {
        Arc.container().instance(JSqlClient.class, BOOKS).destroy();
        // Start with an unbound operator to exercise cleanup after the failing initializer.
        Arc.container().instance(ManagedTransactionCacheOperator.class, BOOKS).destroy();
        var rejected = Arc.container().instance(ManagedTransactionCacheOperator.class, BOOKS).get();
        var expected = new IllegalStateException("reject this client");
        hooks.nextFailure = expected;

        RuntimeException failure = assertThrows(RuntimeException.class, client::getCaches);
        assertSame(expected, ExceptionUtil.getRootCause(failure));
        assertSame(rejected, hooks.operatorAtFailure);
        var recovered = ((JSqlClientImplementor) client).getCacheOperator();
        assertNotSame(rejected, recovered);
        assertSame(Arc.container().instance(ManagedTransactionCacheOperator.class, BOOKS).get(), recovered);
    }

    @Singleton
    @DataSource("books")
    public static class ClientHooks implements Customizer, Initializer {
        CacheOperator nextOperator;
        RuntimeException nextFailure;
        CacheOperator operatorAtFailure;

        @Override
        public void customize(JSqlClient.Builder builder) {
            if (nextOperator != null) {
                builder.setCacheOperator(nextOperator);
                nextOperator = null;
            }
        }

        @Override
        public void initialize(JSqlClient sqlClient) {
            if (nextFailure != null) {
                operatorAtFailure = ((JSqlClientImplementor) sqlClient).getCacheOperator();
                RuntimeException failure = nextFailure;
                nextFailure = null;
                throw failure;
            }
        }
    }
}
