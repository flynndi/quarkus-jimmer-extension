package io.quarkiverse.jimmer.runtime.cfg;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import org.babyfish.jimmer.sql.EnumType;
import org.babyfish.jimmer.sql.fetcher.ReferenceFetchType;
import org.babyfish.jimmer.sql.runtime.IdOnlyTargetCheckingLevel;

import io.quarkus.runtime.annotations.ConfigDocDefault;
import io.quarkus.runtime.annotations.ConfigGroup;
import io.smallrye.config.WithDefault;

@ConfigGroup
public interface JimmerDataSourceRuntimeConfig {

    /**
     * Whether the Jimmer SQL client for this datasource is active at runtime.
     * Set to {@code false} to deactivate the client independently of its JDBC datasource.
     */
    @ConfigDocDefault("`true` for an active JDBC datasource, `false` otherwise")
    Optional<Boolean> active();

    /**
     * Whether to log SQL statements executed by Jimmer.
     */
    @WithDefault("false")
    boolean showSql();

    /**
     * Whether to format SQL across multiple lines. A custom {@code SqlFormatter} bean takes precedence.
     */
    @WithDefault("false")
    boolean prettySql();

    /**
     * Whether to display bound parameter values inline when using the built-in pretty SQL formatter.
     */
    @WithDefault("false")
    boolean inlineSqlVariables();

    /**
     * Fully qualified class name of the Jimmer SQL dialect. The class must have a public no-argument constructor.
     * By default, the extension resolves the dialect from the datasource configuration or JDBC metadata.
     */
    Optional<String> dialect();

    /**
     * Default fetch strategy for to-one associations. Use {@code SELECT} for a separate query,
     * {@code JOIN_IF_NO_CACHE} to join when no association cache is available, or {@code JOIN_ALWAYS} to join.
     */
    @WithDefault("SELECT")
    ReferenceFetchType defaultReferenceFetchType();

    /**
     * Maximum number of nested to-one associations to fetch with joins.
     */
    @WithDefault("3")
    OptionalInt maxJoinFetchDepth();

    /**
     * Whether to check for existing child rows when an association has no explicit dissociation action.
     * Jimmer uses {@code CHECK} when enabled and {@code LAX} when disabled.
     */
    @WithDefault("true")
    boolean defaultDissociationActionCheckable();

    /**
     * Which association targets to check for existence when a save command references them only by ID.
     * {@code NONE} skips this check by default. {@code FAKE} checks associations without a physical
     * foreign key. {@code ALL} checks every association.
     */
    @WithDefault("NONE")
    IdOnlyTargetCheckingLevel idOnlyTargetCheckingLevel();

    /**
     * Whether to store enum values by name or ordinal when the enum has no explicit mapping.
     */
    @WithDefault("NAME")
    EnumType.Strategy defaultEnumStrategy();

    /**
     * Schema used by Jimmer's default schema strategy for entity tables, association tables and system tables.
     */
    Optional<String> defaultSchema();

    /**
     * Default number of keys to load per fetch batch. Collection associations use {@code default-list-batch-size}.
     */
    @WithDefault("128")
    OptionalInt defaultBatchSize();

    /**
     * Whether to repeat the last value in an SQL {@code IN} list to reduce the number of distinct statement shapes.
     */
    @WithDefault("false")
    boolean inListPaddingEnabled();

    /**
     * Whether to pad tuple {@code IN} predicates when the dialect requires expanding them into individual comparisons.
     */
    @WithDefault("false")
    boolean expandedInListPaddingEnabled();

    /**
     * Default number of parent keys to load per batch when fetching a collection association.
     */
    @WithDefault("16")
    OptionalInt defaultListBatchSize();

    /**
     * Whether a save command may logically delete detached child entities that support logical deletion
     * and have the {@code DELETE} dissociation action.
     */
    @WithDefault("false")
    boolean dissociationLogicalDeleteEnabled();

    /**
     * Minimum pagination offset at which Jimmer can fetch the page's IDs first, then join to the full rows.
     */
    @WithDefault("2147483647")
    OptionalInt offsetOptimizingThreshold();

    /**
     * Whether to fetch a page near the end of an ordered result in reverse order, then restore the requested order.
     */
    @WithDefault("false")
    boolean reverseSortOptimizationEnabled();

    /**
     * Whether Jimmer assumes associations use physical foreign keys when the mapping leaves the foreign key type
     * unspecified and the dialect supports foreign keys.
     */
    @WithDefault("true")
    boolean isForeignKeyEnabledByDefault();

    /**
     * Maximum association depth a mutation can traverse in one SQL statement before querying IDs separately.
     * Valid values range from 0 to 8.
     */
    @WithDefault("2")
    int maxCommandJoinCount();

    /**
     * Whether Jimmer mutation commands require an active transaction.
     */
    @WithDefault("false")
    boolean mutationTransactionRequired();

    /**
     * Whether a save command may move an existing child entity to a different parent by default.
     */
    @WithDefault("false")
    boolean targetTransferable();

    /**
     * Whether to allow JDBC batching for dialects that require an explicit opt-in, such as MySQL.
     */
    @WithDefault("false")
    boolean explicitBatchEnabled();

    /**
     * Whether to allow JDBC batching when the dialect cannot reliably report generated IDs or affected row counts
     * for each statement in a batch.
     */
    @WithDefault("false")
    boolean dumbBatchAcceptable();

    /**
     * Whether Jimmer investigates database constraint violations to produce specific save exceptions,
     * such as a uniqueness violation.
     */
    @WithDefault("true")
    boolean constraintViolationTranslatable();

    /**
     * Package or class name prefixes used to select application stack frames for the SQL executor context.
     * SQL logging includes matching frames.
     */
    Optional<List<String>> executorContextPrefixes();
}
