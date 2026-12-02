package io.quarkiverse.jimmer.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.babyfish.jimmer.sql.cache.TransactionCacheOperator;
import org.babyfish.jimmer.sql.dialect.H2Dialect;
import org.babyfish.jimmer.sql.kt.KSqlClient;
import org.babyfish.jimmer.sql.kt.cfg.KInitializer;
import org.babyfish.jimmer.sql.runtime.JSqlClientImplementor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.agroal.api.AgroalDataSource;
import io.quarkiverse.jimmer.runtime.cache.impl.TransactionCacheOperatorFlusher;
import io.quarkus.agroal.DataSource;
import io.quarkus.arc.Arc;
import io.quarkus.arc.ClientProxy;
import io.quarkus.arc.InactiveBeanException;
import io.quarkus.test.QuarkusExtensionTest;

class DataSourceKotlinTest {
    @RegisterExtension
    static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
            .withApplicationRoot(archive -> archive.addClass(InitializationProbe.class))
            .overrideConfigKey("quarkus.jimmer.language", "kotlin")
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.datasource.jdbc", "false")
            .overrideConfigKey("quarkus.datasource.books.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.books.jdbc.url", "jdbc:h2:mem:kotlin-client;DB_CLOSE_DELAY=-1")
            .overrideConfigKey("quarkus.datasource.books.jdbc.max-size", "1")
            .overrideConfigKey("quarkus.jimmer.books.trigger-type", "TRANSACTION_ONLY")
            .overrideConfigKey("quarkus.datasource.disabled.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.disabled.active", "false")
            .overrideConfigKey("quarkus.jimmer.disabled.active", "true")
            .overrideConfigKey("quarkus.jimmer.disabled.default-batch-size", "0")
            .overrideConfigKey("quarkus.jimmer.disabled.trigger-type", "TRANSACTION_ONLY");

    @Inject
    @DataSource("books")
    KSqlClient client;

    @Inject
    @DataSource("books")
    InitializationProbe probe;

    @Inject
    @DataSource("disabled")
    KSqlClient disabled;

    @Test
    void startsTheActiveKotlinClientAndBindsItsOperatorOnce() {
        assertInstanceOf(ClientProxy.class, client);
        assertEquals(1, probe.initializations);
        var operator = Arc.container().select(TransactionCacheOperator.class, new DataSource.DataSourceLiteral("books")).get();
        operator.flush();
        assertEquals(1, probe.initializations);

        JSqlClientImplementor javaClient = client.getJavaClient();
        assertTrue(javaClient.getDialect() instanceof H2Dialect);
        assertSame(operator, javaClient.getCacheOperator());
        assertSame(javaClient, probe.initializedClient);
        boolean tableExists = javaClient.getConnectionManager().execute(connection -> {
            try (var result = connection.getMetaData().getTables(null, null, TransactionCacheOperator.TABLE_NAME, null)) {
                return result.next();
            } catch (java.sql.SQLException e) {
                throw new AssertionError(e);
            }
        });
        assertTrue(tableExists);
        operator.flush();
        Arc.container().instance(TransactionCacheOperatorFlusher.class).get().retry();
        assertEquals(1, probe.initializations);
    }

    @Test
    void enablingJimmerInheritsTheInactiveDataSourceReason() {
        var qualifier = new DataSource.DataSourceLiteral("disabled");
        var dataSource = Arc.container().select(AgroalDataSource.class, qualifier).getHandle().getBean().checkActive();
        assertFalse(dataSource.value());
        for (Class<?> type : new Class<?>[] { KSqlClient.class, TransactionCacheOperator.class }) {
            var activation = Arc.container().select(type, qualifier).getHandle().getBean().checkActive();
            assertFalse(activation.value());
            assertEquals(dataSource.inactiveReason(), activation.inactiveReason());
        }
        assertThrows(InactiveBeanException.class, () -> disabled.getJavaClient());
    }

    @Singleton
    @DataSource("books")
    public static class InitializationProbe implements KInitializer {
        int initializations;
        JSqlClientImplementor initializedClient;

        @Override
        public void initialize(KSqlClient sqlClient) {
            initializations++;
            initializedClient = sqlClient.getJavaClient();
        }
    }
}
