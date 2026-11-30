package io.quarkiverse.jimmer.runtime.cfg;

import java.util.Map;
import java.util.Optional;

import org.babyfish.jimmer.sql.runtime.DatabaseValidationMode;

import io.quarkus.datasource.common.runtime.DataSourceUtil;
import io.quarkus.runtime.annotations.ConfigDocDefault;
import io.quarkus.runtime.annotations.ConfigDocIgnore;
import io.quarkus.runtime.annotations.ConfigDocMapKey;
import io.quarkus.runtime.annotations.ConfigGroup;
import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import io.smallrye.config.WithDefaults;
import io.smallrye.config.WithParentName;
import io.smallrye.config.WithUnnamedKey;

@ConfigMapping(prefix = "quarkus.jimmer")
@ConfigRoot(phase = ConfigPhase.RUN_TIME)
public interface JimmerRuntimeConfig {

    /**
     * SQL client settings for the default and named data sources.
     */
    @ConfigDocMapKey("datasource-name")
    @WithParentName
    @WithDefaults
    @WithUnnamedKey(DataSourceUtil.DEFAULT_DATASOURCE_NAME)
    Map<String, JimmerDataSourceRuntimeConfig> dataSources();

    /**
     * Interval for transaction-cache retry when the application includes Quarkus Scheduler or Quartz.
     * Set to {@code off} or {@code disabled} to disable periodic retry. Successful-commit callbacks still run.
     * Without a scheduler extension this value does not schedule a task.
     */
    @WithDefault("5s")
    String transactionCacheOperatorFixedDelay();

    /**
     * How Jimmer checks entity mappings against the database when it builds a SQL client.
     * {@code NONE} skips the check, {@code WARNING} logs mismatches, and {@code ERROR} fails client creation.
     * If unset, Jimmer uses the legacy {@code quarkus.jimmer.database-validation.mode} value.
     */
    @WithDefault("${quarkus.jimmer.database-validation.mode:NONE}")
    @ConfigDocDefault("NONE")
    DatabaseValidationMode databaseValidationMode();

    /**
     * Legacy database validation settings.
     *
     * @deprecated Use {@code quarkus.jimmer.database-validation-mode}.
     */
    @Deprecated
    DatabaseValidation databaseValidation();

    @Deprecated
    @ConfigGroup
    interface DatabaseValidation {

        /**
         * Fallback used when {@code quarkus.jimmer.database-validation-mode} is absent.
         */
        @ConfigDocIgnore
        @WithDefault("NONE")
        DatabaseValidationMode mode();

        /**
         * Legacy catalog override. This setting has no effect on validation.
         *
         * @deprecated Jimmer resolves the catalog from the mapping and database connection.
         */
        @Deprecated
        Optional<String> catalog();

        /**
         * Legacy schema override. This setting has no effect on validation.
         *
         * @deprecated Jimmer resolves the schema from the mapping and database connection.
         */
        @Deprecated
        Optional<String> schema();
    }
}
