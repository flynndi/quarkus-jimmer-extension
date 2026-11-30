package io.quarkiverse.jimmer.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.dev.config.ConfigurationProblem;
import io.quarkus.runtime.util.ExceptionUtil;
import io.quarkus.test.QuarkusExtensionTest;

class ConfigBuildTimeValidationTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withEmptyApplication()
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.datasource.jdbc", "false")
            .overrideConfigKey("quarkus.jimmer.language", "scala")
            .overrideConfigKey("quarkus.jimmer.client.ts.indent", "-2")
            .assertException(failure -> {
                var problem = assertInstanceOf(ConfigurationProblem.class, ExceptionUtil.getRootCause(failure));
                assertEquals(Set.of("quarkus.jimmer.language", "quarkus.jimmer.client.ts.indent"), problem.getConfigKeys());
            });

    @Test
    void invalidLanguageIsReportedEvenWithoutADatasourceOrALanguageBuildBranch() {
        fail("Invalid fixed configuration must prevent startup");
    }
}
