package io.quarkiverse.jimmer.test.optional;

import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

class MissingRestMapperTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
            .withApplicationRoot(archive -> archive.addClass(OptionalIntegrationTestSupport.class))
            .setExcludedDependencies(OptionalIntegrationTestSupport.withoutHttp())
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.jimmer.error-translator.disabled", "false")
            .assertException(failure -> OptionalIntegrationTestSupport.assertConfigurationFailure(failure,
                    "quarkus.jimmer.error-translator",
                    "quarkus-rest"));

    @Test
    void explicitExceptionTranslationRequiresRestEvenWithoutAMapperConsumer() {
        fail("Expected a configuration failure before startup");
    }
}
