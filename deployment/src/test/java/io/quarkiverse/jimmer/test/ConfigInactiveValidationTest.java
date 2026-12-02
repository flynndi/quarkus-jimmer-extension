package io.quarkiverse.jimmer.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.util.List;
import java.util.Set;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.babyfish.jimmer.sql.JSqlClient;
import org.babyfish.jimmer.sql.cache.TransactionCacheOperator;
import org.babyfish.jimmer.sql.meta.MetaStringResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.agroal.api.AgroalDataSource;
import io.quarkiverse.jimmer.runtime.SqlClients;
import io.quarkus.agroal.DataSource;
import io.quarkus.agroal.DataSource.DataSourceLiteral;
import io.quarkus.arc.Arc;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.test.QuarkusExtensionTest;

class ConfigInactiveValidationTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
            .withApplicationRoot(archive -> archive.addClasses(UnusedResolver.class, Probe.class))
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.datasource.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.jdbc.url", "jdbc:h2:mem:config-active")
            .overrideConfigKey("quarkus.datasource.audit.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.audit.jdbc.url", "jdbc:h2:mem:audit")
            .overrideConfigKey("quarkus.jimmer.audit.active", "false")
            .overrideConfigKey("quarkus.jimmer.audit.trigger-type", "TRANSACTION_ONLY")
            .overrideConfigKey("quarkus.jimmer.audit.default-batch-size", "0")
            .overrideConfigKey("quarkus.jimmer.audit.dialect", "missing.Dialect")
            .overrideConfigKey("quarkus.jimmer.transaction-cache-operator-fixed-delay", "disabled");

    @Inject
    @DataSource("audit")
    AgroalDataSource audit;

    @Test
    void deactivatingJimmerLeavesJdbcAvailableAndSkipsValidationAndSpiInitialization() throws SQLException {
        try (var connection = audit.getConnection();
                var statement = connection.createStatement();
                var result = statement.executeQuery("select 1")) {
            assertTrue(result.next());
            assertEquals(1, result.getInt(1));
        }
        assertTrue(Arc.container().select(JSqlClient.class).getHandle().getBean().isActive());
        var qualifier = new DataSourceLiteral("audit");
        for (Class<?> type : List.of(JSqlClient.class, TransactionCacheOperator.class)) {
            var activation = Arc.container().select(type, qualifier).getHandle().getBean().checkActive();
            assertFalse(activation.value());
            assertTrue(activation.inactiveReason().contains("quarkus.jimmer.\"audit\".active"), activation::inactiveReason);
        }
        assertEquals(0, Probe.instances);
    }

    @Test
    void manualClientsStillValidateSettingsWhenTheManagedClientIsInactive() {
        ConfigurationException failure = assertThrows(ConfigurationException.class,
                () -> SqlClients.java(Arc.container(), null, "audit"));
        assertEquals(Set.of("quarkus.jimmer.\"audit\".default-batch-size", "quarkus.jimmer.\"audit\".dialect"),
                failure.getConfigKeys());
        assertEquals(0, Probe.instances);
    }

    @Singleton
    @DataSource("audit")
    public static class UnusedResolver implements MetaStringResolver {
        public UnusedResolver() {
            Probe.instances++;
            throw new AssertionError("Configuration validation must not initialize the client or its SPI beans");
        }

        @Override
        public String resolve(String value) {
            return value;
        }
    }

    public static class Probe {
        public static int instances;
    }
}
