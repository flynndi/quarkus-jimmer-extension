package io.quarkiverse.jimmer.test.optional;

import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

class InvalidOpenApiWithoutClientGenerationTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = OptionalIntegrationTestSupport
            .isolateExcludedDependencies(new QuarkusExtensionTest(),
                    OptionalIntegrationTestSupport.withoutClientGeneration())
            .withApplicationRoot(archive -> archive.addClass(OptionalIntegrationTestSupport.class))
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.jimmer.client.openapi.properties.components.securitySchemes.token.type", "http")
            .assertException(failure -> OptionalIntegrationTestSupport.assertConfigurationFailure(failure,
                    "Invalid Jimmer configuration",
                    "quarkus.jimmer.client.openapi.properties.components.securitySchemes.\"token\".scheme"));

    @Test
    void validatesConfiguredSecurityWithoutLoadingTheGenerationLibrary() {
        fail("Expected build-time validation to report the missing HTTP security scheme");
    }
}
