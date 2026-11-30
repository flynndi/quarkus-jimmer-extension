package io.quarkiverse.jimmer.test.optional;

import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

class MissingKotlinSqlTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = OptionalIntegrationTestSupport
            .isolateExcludedDependencies(new QuarkusExtensionTest(),
                    OptionalIntegrationTestSupport.withoutKotlinSql())
            .withApplicationRoot(archive -> archive.addClass(OptionalIntegrationTestSupport.class))
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.datasource.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.jdbc.url", "jdbc:h2:mem:missing-kotlin-sql")
            .overrideConfigKey("quarkus.jimmer.language", "kotlin")
            .overrideConfigKey("quarkus.jimmer.micro-service-name", "inventory")
            .assertException(failure -> OptionalIntegrationTestSupport.assertConfigurationFailure(failure,
                    "org.babyfish.jimmer:jimmer-sql-kotlin",
                    "quarkus.jimmer.language=kotlin"));

    @Test
    void kotlinLanguageRequiresTheKotlinSqlDependency() {
        fail("Expected a configuration failure before startup");
    }
}
