package io.quarkiverse.jimmer.test.optional;

import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

class InvalidHttpConfigurationTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
            .withApplicationRoot(archive -> archive.addClass(OptionalIntegrationTestSupport.class))
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.jimmer.client.ts.path", "https://example.org/download")
            .overrideConfigKey("quarkus.jimmer.client.openapi.path", "spec.yml?version=1")
            .assertException(failure -> OptionalIntegrationTestSupport.assertConfigurationFailure(failure,
                    "quarkus.jimmer.client.ts.path",
                    "quarkus.jimmer.client.openapi.path",
                    "Invalid Jimmer configuration"));

    @Test
    void reportsAllConfigurationProblemsBeforeBuildingRoutes() {
        fail("Expected a configuration failure before route construction");
    }
}
