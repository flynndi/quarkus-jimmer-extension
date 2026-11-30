package io.quarkiverse.jimmer.test.optional;

import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

class MicroserviceWithoutFetcherCompilerTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = OptionalIntegrationTestSupport
            .isolateExcludedDependencies(new QuarkusExtensionTest(),
                    OptionalIntegrationTestSupport.withoutAntlr())
            .withApplicationRoot(archive -> archive.addClass(OptionalIntegrationTestSupport.class))
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.datasource.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.jdbc.url", "jdbc:h2:mem:microservice-without-fetcher-compiler")
            .overrideConfigKey("quarkus.jimmer.micro-service-name", "inventory")
            .assertException(failure -> OptionalIntegrationTestSupport.assertConfigurationFailure(failure,
                    "org.antlr:antlr4-runtime",
                    "quarkus.jimmer.micro-service-name",
                    "inbound microservice exporter"));

    @Test
    void inboundExporterRequiresTheFetcherCompilerDependency() {
        fail("Expected a configuration failure before startup");
    }
}
