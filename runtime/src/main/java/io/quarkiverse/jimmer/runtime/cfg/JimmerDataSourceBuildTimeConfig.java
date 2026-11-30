package io.quarkiverse.jimmer.runtime.cfg;

import org.babyfish.jimmer.sql.event.TriggerType;

import io.quarkus.runtime.annotations.ConfigGroup;
import io.smallrye.config.WithDefault;

@ConfigGroup
public interface JimmerDataSourceBuildTimeConfig {

    /**
     * The source of Jimmer change events for this datasource. {@code BINLOG_ONLY} accepts events
     * from the database change log. Transaction triggers also enable the transaction cache operator.
     */
    @WithDefault("BINLOG_ONLY")
    TriggerType triggerType();
}
