package io.quarkiverse.jimmer.test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;

import org.babyfish.jimmer.sql.dialect.DefaultDialect;
import org.babyfish.jimmer.sql.runtime.DatabaseValidationMode;
import org.junit.jupiter.api.Test;

import io.quarkiverse.jimmer.runtime.cfg.JimmerBuildTimeConfig;
import io.quarkiverse.jimmer.runtime.cfg.JimmerBuildTimeConfig.Language;
import io.quarkiverse.jimmer.runtime.cfg.JimmerConfigValidator;
import io.quarkiverse.jimmer.runtime.cfg.JimmerRuntimeConfig;
import io.quarkus.datasource.common.runtime.DataSourceUtil;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.smallrye.config.ConfigValidationException;
import io.smallrye.config.SmallRyeConfigBuilder;
import io.smallrye.config.common.MapBackedConfigSource;

class JimmerConfigValidationTest {

    @Test
    void extensionIsEnabledByDefault() {
        assertTrue(config(JimmerBuildTimeConfig.class, Map.of()).enabled());
        assertFalse(config(JimmerBuildTimeConfig.class, Map.of("quarkus.jimmer.enabled", "false")).enabled());
    }

    @Test
    void languageDefaultsToJavaAndAcceptsMixedCaseNames() {
        String key = "quarkus.jimmer.language";
        assertEquals(Language.JAVA, config(JimmerBuildTimeConfig.class, Map.of()).language());
        assertEquals(Language.JAVA, config(JimmerBuildTimeConfig.class, Map.of(key, "jAvA")).language());
        assertEquals(Language.KOTLIN, config(JimmerBuildTimeConfig.class, Map.of(key, "KoTlIn")).language());
    }

    @Test
    void errorTranslatorRequiresExplicitOptIn() {
        assertFalse(config(JimmerBuildTimeConfig.class, Map.of()).errorTranslator()
                .map(JimmerBuildTimeConfig.ErrorTranslator::enabled).orElse(false));
        assertFalse(config(JimmerBuildTimeConfig.class, Map.of("quarkus.jimmer.error-translator.http-status", "400"))
                .errorTranslator().orElseThrow().enabled());
        assertTrue(config(JimmerBuildTimeConfig.class, Map.of("quarkus.jimmer.error-translator.enabled", "true"))
                .errorTranslator().orElseThrow().enabled());
    }

    @Test
    void aggregatesBuildTimeProblemsWithTheirConfigurationKeys() {
        var config = config(JimmerBuildTimeConfig.class, Map.of(
                "quarkus.jimmer.client.ts.indent", "-1",
                "quarkus.jimmer.error-translator.http-status", "600",
                "quarkus.jimmer.error-translator.debug-info-max-stack-trace-count", "-1"));
        ConfigurationException failure = assertThrows(ConfigurationException.class,
                () -> JimmerConfigValidator.validateBuildTime(config));
        assertEquals(Set.of("quarkus.jimmer.client.ts.indent",
                "quarkus.jimmer.error-translator.http-status",
                "quarkus.jimmer.error-translator.debug-info-max-stack-trace-count"), failure.getConfigKeys());
        failure.getConfigKeys().forEach(key -> assertTrue(failure.getMessage().contains(key)));
    }

    @Test
    void acceptsQuarkusRelativeRoutesWithoutImplicitEndpoints() {
        var defaults = config(JimmerBuildTimeConfig.class, Map.of());
        assertFalse(defaults.client().openapi().path().isPresent());
        assertFalse(defaults.client().ts().path().isPresent());
        var config = config(JimmerBuildTimeConfig.class, Map.of(
                "quarkus.jimmer.client.ts.path", "generated/typescript",
                "quarkus.jimmer.client.ts.indent", "0",
                "quarkus.jimmer.client.openapi.path", "generated/spec.yml",
                "quarkus.jimmer.error-translator.http-status", "299",
                "quarkus.jimmer.error-translator.debug-info-max-stack-trace-count", "0"));
        assertDoesNotThrow(() -> JimmerConfigValidator.validateBuildTime(config));
        assertEquals("generated/spec.yml", config.client().openapi().path().orElseThrow());
    }

    @Test
    void aggregatesInvalidTypeScriptAndOpenApiRouteUris() {
        var config = config(JimmerBuildTimeConfig.class, Map.of(
                "quarkus.jimmer.client.ts.path", "https://example.org/download",
                "quarkus.jimmer.client.openapi.path", "spec.yml?version=1"));
        ConfigurationException failure = assertThrows(ConfigurationException.class,
                () -> JimmerConfigValidator.validateBuildTime(config));
        assertEquals(Set.of("quarkus.jimmer.client.ts.path", "quarkus.jimmer.client.openapi.path"), failure.getConfigKeys());
    }

    @Test
    void validatesJimmerBoundsWithoutInventingLoggingOrFetchDepthRestrictions() {
        var config = config(JimmerRuntimeConfig.class, Map.of(
                "quarkus.jimmer.default-batch-size", "1",
                "quarkus.jimmer.default-list-batch-size", "1",
                "quarkus.jimmer.offset-optimizing-threshold", "0",
                "quarkus.jimmer.max-command-join-count", "8",
                "quarkus.jimmer.max-join-fetch-depth", "-1",
                "quarkus.jimmer.pretty-sql", "true",
                "quarkus.jimmer.show-sql", "false",
                "quarkus.jimmer.transaction-cache-operator-fixed-delay", "off"));
        assertDoesNotThrow(() -> JimmerConfigValidator.validateDataSources(config.dataSources()));
        assertEquals("off", config.transactionCacheOperatorFixedDelay());
    }

    @Test
    void databaseValidationModeDefaultsToNoneAndPrefersTheCurrentKey() {
        String current = "quarkus.jimmer.database-validation-mode";
        String legacy = "quarkus.jimmer.database-validation.mode";
        assertEquals(DatabaseValidationMode.NONE, config(JimmerRuntimeConfig.class, Map.of()).databaseValidationMode());
        assertEquals(DatabaseValidationMode.ERROR,
                config(JimmerRuntimeConfig.class, Map.of(current, "ERROR")).databaseValidationMode());
        assertEquals(DatabaseValidationMode.ERROR,
                config(JimmerRuntimeConfig.class, Map.of(legacy, "ERROR")).databaseValidationMode());
        assertEquals(DatabaseValidationMode.NONE,
                config(JimmerRuntimeConfig.class, Map.of(current, "NONE", legacy, "ERROR")).databaseValidationMode());
    }

    @Test
    void inactiveConfigurationStillRequiresValidMappingTypes() {
        ConfigValidationException failure = assertThrows(ConfigValidationException.class,
                () -> config(JimmerRuntimeConfig.class, Map.of(
                        "quarkus.jimmer.disabled.active", "false",
                        "quarkus.jimmer.disabled.default-batch-size", "not-a-number")));
        assertTrue(failure.getMessage().contains("default-batch-size"));
    }

    @Test
    void dialectValidationDoesNotInitializeOrConstructTheApplicationClass() {
        var config = config(JimmerRuntimeConfig.class,
                Map.of("quarkus.jimmer.dialect", DormantDialect.class.getName()));
        JimmerConfigValidator.validateDataSource(DataSourceUtil.DEFAULT_DATASOURCE_NAME,
                config.dataSources().get(DataSourceUtil.DEFAULT_DATASOURCE_NAME));
        assertEquals(0, Probe.initializations);
    }

    @Test
    void missingPostgresDependencyReportsDefaultAndNamedDatasourceKeys() {
        var config = config(JimmerRuntimeConfig.class, Map.of(
                "quarkus.jimmer.dialect", "org.babyfish.jimmer.sql.dialect.PostgresDialect",
                "quarkus.jimmer.books.dialect", "org.babyfish.jimmer.sql.dialect.PostgresDialect"));
        ConfigurationException failure = assertThrows(ConfigurationException.class,
                () -> JimmerConfigValidator.validateDataSources(config.dataSources()));
        assertEquals(Set.of("quarkus.jimmer.dialect", "quarkus.jimmer.\"books\".dialect"), failure.getConfigKeys());
        assertTrue(failure.getMessage().contains("org.postgresql:postgresql"));
        assertTrue(failure.getMessage().contains("org.postgresql.util.PGobject"));
    }

    private <T> T config(Class<T> type, Map<String, String> values) {
        return new SmallRyeConfigBuilder().addDefaultInterceptors().withMapping(type)
                .withSources(new MapBackedConfigSource("test", values) {
                }).build().getConfigMapping(type);
    }

    public static class DormantDialect extends DefaultDialect {
        static {
            Probe.initializations++;
        }

        public DormantDialect() {
            throw new AssertionError("Configuration validation must not construct the dialect");
        }
    }

    private static class Probe {
        private static int initializations;
    }
}
