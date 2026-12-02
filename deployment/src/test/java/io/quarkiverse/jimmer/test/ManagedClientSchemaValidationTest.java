package io.quarkiverse.jimmer.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import org.babyfish.jimmer.sql.exception.DatabaseValidationException;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.jimmer.test.model.CdiBook;
import io.quarkus.runtime.util.ExceptionUtil;
import io.quarkus.test.QuarkusExtensionTest;

class ManagedClientSchemaValidationTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
            .withApplicationRoot(archive -> archive.addPackage(CdiBook.class.getPackage())
                    .addAsResource(new StringAsset(CdiBook.class.getName() + "\n"), "META-INF/jimmer/entities"))
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.datasource.jdbc", "false")
            .overrideConfigKey("quarkus.datasource.books.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.books.jdbc.url", "jdbc:h2:mem:missing-schema")
            .overrideConfigKey("quarkus.jimmer.books.trigger-type", "BINLOG_ONLY")
            .overrideConfigKey("quarkus.jimmer.database-validation-mode", "ERROR")
            .assertException(failure -> {
                var validation = ExceptionUtil.getRootCause(failure);
                assertEquals(DatabaseValidationException.class.getName(), validation.getClass().getName());
                assertTrue(validation.getMessage().contains("CDI_BOOK"), validation.getMessage());
            });

    @Test
    void missingTableOnAnUnusedNamedDataSourceFailsStartup() {
        fail("Schema validation must run during startup");
    }
}
