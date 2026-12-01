package io.quarkiverse.jimmer.test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.runtime.util.ExceptionUtil;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.config.ConfigValidationException;

class ConfigBuildTimeValidationTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withEmptyApplication()
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.datasource.jdbc", "false")
            .overrideConfigKey("quarkus.jimmer.language", "scala")
            .assertException(failure -> {
                var problem = assertInstanceOf(ConfigValidationException.class, ExceptionUtil.getRootCause(failure));
                String message = problem.getMessage();
                assertTrue(message.contains("quarkus.jimmer.language"), message);
                assertTrue(message.contains("scala"), message);
                assertTrue(message.contains("java"), message);
                assertTrue(message.contains("kotlin"), message);
            });

    @Test
    void invalidLanguageIsReportedEvenWithoutADatasourceOrALanguageBuildBranch() {
        fail("Invalid fixed configuration must prevent startup");
    }
}
