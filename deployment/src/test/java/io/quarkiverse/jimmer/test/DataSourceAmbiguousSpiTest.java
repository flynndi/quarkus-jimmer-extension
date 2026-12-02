package io.quarkiverse.jimmer.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.List;
import java.util.function.Consumer;
import java.util.logging.LogRecord;

import jakarta.enterprise.inject.AmbiguousResolutionException;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

import org.babyfish.jimmer.sql.JSqlClient;
import org.babyfish.jimmer.sql.cache.CacheOperator;
import org.babyfish.jimmer.sql.dialect.Dialect;
import org.babyfish.jimmer.sql.dialect.H2Dialect;
import org.babyfish.jimmer.sql.runtime.Initializer;
import org.jboss.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.BeforeParameterizedClassInvocation;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.EnumSource;

import io.quarkus.agroal.DataSource;
import io.quarkus.runtime.util.ExceptionUtil;
import io.quarkus.test.QuarkusExtensionTest;

@ParameterizedClass
@EnumSource(DataSourceAmbiguousSpiTest.Scenario.class)
class DataSourceAmbiguousSpiTest {

    enum Scenario {
        OPERATORS("quarkus.datasource", Operators.class),
        DIALECTS("quarkus.datasource.dialects", Dialects.class),
        BUILDERS("quarkus.datasource.builders", Builders.class);

        final String configKey;
        final Class<?> producers;

        Scenario(String configKey, Class<?> producers) {
            this.configKey = configKey;
            this.producers = producers;
        }
    }

    @Parameter
    Scenario scenario;

    @RegisterExtension
    static final QuarkusExtensionTest APP = new QuarkusExtensionTest();

    @BeforeParameterizedClassInvocation
    static void configure(Scenario scenario) {
        APP.resetForParameterizedClass()
                .withApplicationRoot(archive -> archive.addClass(scenario.producers))
                .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
                .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
                .overrideConfigKey(scenario.configKey + ".db-kind", "h2")
                .overrideConfigKey(scenario.configKey + ".jdbc.url", "jdbc:h2:mem:ambiguous-" + scenario.name())
                .assertException(failure -> {
                    Throwable cause = ExceptionUtil.getRootCause(failure);
                    assertEquals(AmbiguousResolutionException.class.getName(), cause.getClass().getName(), failure::toString);
                    assertTrue(cause.getMessage().contains(scenario.producers.getName()), cause::toString);
                });

        if (scenario == Scenario.BUILDERS) {
            APP.setLogRecordPredicate(record -> Builders.class.getName().equals(record.getLoggerName()))
                    .assertLogRecords(records -> assertEquals(List.of("created initializer", "disposed initializer"),
                            records.stream().map(LogRecord::getMessage).toList()));
        }
    }

    @Test
    void ambiguousStrategyPreventsStartup() {
        fail("Expected ambiguous " + scenario + " to prevent startup");
    }

    @Singleton
    public static class Operators {
        @Produces
        @Singleton
        CacheOperator defaultOperator() {
            throw new AssertionError("An ambiguous operator must not be instantiated");
        }

        @Produces
        @Singleton
        @DataSource("<default>")
        CacheOperator legacyDefaultOperator() {
            throw new AssertionError("An ambiguous operator must not be instantiated");
        }
    }

    @Singleton
    public static class Dialects {
        @Produces
        @Singleton
        Dialect globalDialect() {
            return new H2Dialect();
        }

        @Produces
        @Singleton
        @DataSource("dialects")
        Dialect firstDialect() {
            return new H2Dialect();
        }

        @Produces
        @Singleton
        @DataSource("dialects")
        Dialect secondDialect() {
            return new H2Dialect();
        }
    }

    @Singleton
    public static class Builders {
        private static final Logger LOG = Logger.getLogger(Builders.class);

        @Produces
        @DataSource("builders")
        Initializer initializer() {
            LOG.info("created initializer");
            return client -> {
                throw new AssertionError("An ambiguous builder must fail before initialization");
            };
        }

        void dispose(@Disposes @DataSource("builders") Initializer initializer) {
            LOG.info("disposed initializer");
        }

        @Produces
        @Singleton
        @DataSource("builders")
        Consumer<JSqlClient.Builder> firstBuilder() {
            return builder -> builder.setDefaultBatchSize(3);
        }

        @Produces
        @Singleton
        @DataSource("builders")
        Consumer<JSqlClient.Builder> secondBuilder() {
            return builder -> builder.setDefaultBatchSize(5);
        }
    }
}
