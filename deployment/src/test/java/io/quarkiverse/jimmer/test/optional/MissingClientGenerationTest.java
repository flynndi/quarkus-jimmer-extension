package io.quarkiverse.jimmer.test.optional;

import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

class MissingClientGenerationTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = OptionalIntegrationTestSupport
            .isolateExcludedDependencies(new QuarkusExtensionTest(),
                    OptionalIntegrationTestSupport.withoutClientGeneration())
            .withApplicationRoot(archive -> archive.addClass(OptionalIntegrationTestSupport.class))
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.jimmer.client.openapi.path", "schema.yml")
            .overrideConfigKey("quarkus.jimmer.client.ts.path", "client.zip")
            .assertException(failure -> OptionalIntegrationTestSupport.assertConfigurationFailure(failure,
                    "org.babyfish.jimmer:jimmer-client",
                    "quarkus.jimmer.client.openapi.path",
                    "quarkus.jimmer.client.ts.path"));

    @Test
    void configuredDocumentEndpointsRequireTheGenerationLibrary() {
        fail("Expected a configuration failure before startup");
    }
}
