package io.quarkiverse.jimmer.test;

import java.sql.SQLException;

import javax.sql.DataSource;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;

import io.quarkiverse.jimmer.test.model.CdiBook;
import io.quarkus.test.QuarkusExtensionTest;

public final class RepositoryStartupTestSupport {

    private RepositoryStartupTestSupport() {
    }

    private static final String SCHEMA = "create table if not exists CDI_BOOK (ID bigint primary key, NAME varchar(100) not null)";

    public static QuarkusExtensionTest application(String language, Class<?>... beans) {
        return new QuarkusExtensionTest()
                .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                        .addPackage(CdiBook.class.getPackage())
                        .addClasses(beans)
                        .addClass(RepositoryStartupTestSupport.class)
                        .addAsResource(new StringAsset(CdiBook.class.getName() + "\n"), "META-INF/jimmer/entities"))
                .overrideConfigKey("quarkus.jimmer.language", language)
                .overrideConfigKey("quarkus.jimmer.database-validation-mode", "ERROR")
                .overrideConfigKey("quarkus.jimmer.trigger-type", "BINLOG_ONLY")
                .overrideConfigKey("quarkus.jimmer.books.trigger-type", "BINLOG_ONLY")
                .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
                .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
                .overrideConfigKey("quarkus.datasource.db-kind", "h2")
                .overrideConfigKey("quarkus.datasource.jdbc.new-connection-sql", SCHEMA)
                .overrideConfigKey("quarkus.datasource.jdbc.url",
                        "jdbc:h2:mem:repository-startup-" + language + "-default;DB_CLOSE_DELAY=-1")
                .overrideConfigKey("quarkus.datasource.books.db-kind", "h2")
                .overrideConfigKey("quarkus.datasource.books.jdbc.new-connection-sql", SCHEMA)
                .overrideConfigKey("quarkus.datasource.books.jdbc.url",
                        "jdbc:h2:mem:repository-startup-" + language + "-named;DB_CLOSE_DELAY=-1");
    }

    public static void insertBook(DataSource dataSource, String bookName) throws SQLException {
        try (var connection = dataSource.getConnection();
                var insert = connection.prepareStatement("insert into CDI_BOOK(ID, NAME) values (1, ?)")) {
            insert.setString(1, bookName);
            insert.executeUpdate();
        }
    }
}
