package io.quarkiverse.jimmer.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.util.function.Function;

import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.context.Initialized;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.transaction.TransactionScoped;

import org.babyfish.jimmer.meta.ImmutableType;
import org.babyfish.jimmer.sql.JSqlClient;
import org.babyfish.jimmer.sql.cache.CacheOperator;
import org.babyfish.jimmer.sql.cache.TransactionCacheOperator;
import org.babyfish.jimmer.sql.runtime.ConnectionManager;
import org.babyfish.jimmer.sql.runtime.Initializer;
import org.babyfish.jimmer.sql.runtime.JSqlClientImplementor;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.jimmer.runtime.SqlClients;
import io.quarkiverse.jimmer.runtime.cache.impl.TransactionCacheOperatorFlusher;
import io.quarkiverse.jimmer.runtime.cfg.support.QuarkusConnectionManager;
import io.quarkiverse.jimmer.runtime.transaction.QuarkusTransactionExecutor;
import io.quarkiverse.jimmer.test.model.CdiBook;
import io.quarkus.agroal.DataSource;
import io.quarkus.agroal.runtime.AgroalDataSourceUtil;
import io.quarkus.arc.Arc;
import io.quarkus.arc.ClientProxy;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.QuarkusExtensionTest;

class DataSourceTransactionCacheOperatorTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
            .withApplicationRoot(archive -> archive.addPackage(CdiBook.class.getPackage())
                    .addClasses(InitializationProbe.class, CountingConnections.class)
                    .addAsResource(new StringAsset(CdiBook.class.getName() + "\n"), "META-INF/jimmer/entities"))
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.datasource.jdbc", "false")
            .overrideConfigKey("quarkus.datasource.books.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.books.jdbc.url", "jdbc:h2:mem:transaction-cache;DB_CLOSE_DELAY=-1")
            .overrideConfigKey("quarkus.jimmer.books.trigger-type", "TRANSACTION_ONLY");

    @Inject
    @DataSource("books")
    JSqlClient client;

    @Inject
    @DataSource("books")
    InitializationProbe probe;

    @Inject
    TransactionCacheOperatorFlusher flusher;

    @Test
    void bindsAndFlushesTheOperatorForEachManagedClientInstance() {
        assertInitialBinding();

        var container = Arc.container();
        var books = new DataSource.DataSourceLiteral("books");
        var clients = container.select(JSqlClientImplementor.class, books);
        var operators = container.select(TransactionCacheOperator.class, books);
        var operatorBean = operators.getHandle().getBean();
        var handle = clients.getHandle();
        var original = ClientProxy.unwrap(handle.get());
        var oldConnections = (CountingConnections) original.getConnectionManager();
        int beforeRetry = oldConnections.executions;
        int transactionsBeforeRetry = probe.transactionsStarted;
        flusher.retry();
        assertEquals(beforeRetry + 1, oldConnections.executions);
        assertEquals(transactionsBeforeRetry + 1, probe.transactionsStarted);

        handle.destroy();
        int initializations = probe.initializations;
        int transactionsAfterDestroy = probe.transactionsStarted;
        flusher.retry();
        assertEquals(transactionsAfterDestroy, probe.transactionsStarted);
        assertEquals(initializations, probe.initializations);
        assertEquals(beforeRetry + 1, oldConnections.executions);
        assertNull(container.getActiveContext(Singleton.class).get(operatorBean));

        var unbound = operators.get();
        flusher.retry();
        assertEquals(transactionsAfterDestroy, probe.transactionsStarted);

        var replacement = ClientProxy.unwrap(clients.get());
        assertNotSame(original, replacement);
        assertNotSame(original.getCacheOperator(), unbound);
        assertSame(unbound, replacement.getCacheOperator());
        var newConnections = (CountingConnections) replacement.getConnectionManager();
        int afterRecreation = newConnections.executions;
        flusher.retry();
        assertEquals(afterRecreation + 1, newConnections.executions);
        QuarkusTransaction.requiringNew().run(() -> replacement.getTriggers(true)
                .fireEntityEvict(ImmutableType.get(CdiBook.class), 1L, null, null));
        assertEquals(afterRecreation + 2, newConnections.executions);
        assertEquals(beforeRetry + 1, oldConnections.executions);
    }

    private void assertInitialBinding() {
        assertInstanceOf(ClientProxy.class, client);
        assertEquals(1, probe.initializations);
        var operator = Arc.container().select(TransactionCacheOperator.class, new DataSource.DataSourceLiteral("books")).get();
        operator.flush();
        assertEquals(1, probe.initializations);
        CacheOperator selected = ((JSqlClientImplementor) client).getCacheOperator();
        assertNotNull(selected);
        assertSame(operator, selected);
        assertSame(operator, Arc.container().select(CacheOperator.class, new DataSource.DataSourceLiteral("books")).get());
        boolean tableExists = ((JSqlClientImplementor) client).getConnectionManager().execute(connection -> {
            try (var result = connection.getMetaData().getTables(null, null, TransactionCacheOperator.TABLE_NAME, null)) {
                return result.next();
            } catch (java.sql.SQLException e) {
                throw new AssertionError(e);
            }
        });
        assertTrue(tableExists);
        operator.flush();
        assertEquals(1, probe.initializations);
        JSqlClientImplementor manuallyCreated = (JSqlClientImplementor) SqlClients.java(Arc.container(),
                AgroalDataSourceUtil.dataSourceInstance("books").get(), "books");
        assertNull(manuallyCreated.getCacheOperator());
        assertSame(operator, ((JSqlClientImplementor) client).getCacheOperator());
        operator.flush();
    }

    @Dependent
    @DataSource("books")
    public static class CountingConnections implements ConnectionManager {
        private final QuarkusConnectionManager delegate;
        int executions;

        CountingConnections(@DataSource("books") javax.sql.DataSource dataSource, QuarkusTransactionExecutor transactions) {
            delegate = new QuarkusConnectionManager(dataSource, transactions);
        }

        @Override
        public <R> R execute(Connection connection, Function<Connection, R> block) {
            executions++;
            return delegate.execute(connection, block);
        }
    }

    @Singleton
    @DataSource("books")
    public static class InitializationProbe implements Initializer {
        int initializations;
        int transactionsStarted;

        void onTransactionStarted(@Observes @Initialized(TransactionScoped.class) Object event) {
            transactionsStarted++;
        }

        @Override
        public void initialize(JSqlClient sqlClient) {
            initializations++;
        }
    }
}
