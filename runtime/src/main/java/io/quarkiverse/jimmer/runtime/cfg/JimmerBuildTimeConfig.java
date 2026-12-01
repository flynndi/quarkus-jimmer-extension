package io.quarkiverse.jimmer.runtime.cfg;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.eclipse.microprofile.config.spi.Converter;

import io.quarkus.datasource.common.runtime.DataSourceUtil;
import io.quarkus.runtime.annotations.ConfigDocEnum;
import io.quarkus.runtime.annotations.ConfigDocMapKey;
import io.quarkus.runtime.annotations.ConfigGroup;
import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithConverter;
import io.smallrye.config.WithDefault;
import io.smallrye.config.WithDefaults;
import io.smallrye.config.WithParentName;
import io.smallrye.config.WithUnnamedKey;

@ConfigMapping(prefix = "quarkus.jimmer")
@ConfigRoot(phase = ConfigPhase.BUILD_AND_RUN_TIME_FIXED)
public interface JimmerBuildTimeConfig {

    /**
     * Whether to register Jimmer's managed SQL clients, repositories, and optional integrations at build time.
     * Applications can still create independent clients with {@code SqlClients} when this is disabled.
     */
    @WithDefault("true")
    boolean enabled();

    /**
     * Language of the managed SQL clients and repositories. Values are case-insensitive.
     * Kotlin requires the {@code jimmer-sql-kotlin} dependency.
     */
    @WithDefault("java")
    @WithConverter(LanguageConverter.class)
    @ConfigDocEnum(enforceHyphenateValues = true)
    Language language();

    enum Language {
        JAVA,
        KOTLIN;

        public String configValue() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** Accepts mixed-case names such as {@code KoTlIn}, which the default enum converter splits into words. */
    final class LanguageConverter implements Converter<Language> {
        @Override
        public Language convert(String value) {
            if (value.isEmpty()) {
                return null;
            }
            for (Language language : Language.values()) {
                if (language.name().equalsIgnoreCase(value)) {
                    return language;
                }
            }
            throw new IllegalArgumentException("Unknown language '" + value + "', expected java or kotlin");
        }
    }

    /**
     * The Jimmer microservice identity, independent of the transport used to communicate with other services.
     * With HTTP and Jackson available, this also enables the inbound exporter and requires antlr4-runtime.
     */
    Optional<String> microServiceName();

    /** Settings fixed at build time for the default and named data sources. */
    @ConfigDocMapKey("datasource-name")
    @WithParentName
    @WithDefaults
    @WithUnnamedKey(DataSourceUtil.DEFAULT_DATASOURCE_NAME)
    Map<String, JimmerDataSourceBuildTimeConfig> dataSources();

    /**
     * How Quarkus REST maps Jimmer code-based exceptions to JSON error responses.
     */
    Optional<ErrorTranslator> errorTranslator();

    @ConfigGroup
    interface ErrorTranslator {

        /**
         * Whether to register REST exception mappers for Jimmer code-based exceptions.
         * Requires {@code quarkus-rest-jackson}.
         */
        @WithDefault("false")
        boolean enabled();

        /**
         * HTTP status used for Jimmer code-based exceptions in JSON responses and generated OpenAPI documents.
         */
        @WithDefault("500")
        int httpStatus();

        /**
         * Whether error responses include exception messages, stack frames, and nested causes.
         */
        @WithDefault("false")
        boolean debugInfoSupported();

        /**
         * Maximum number of stack frames to include for each exception when debug information is enabled.
         */
        @WithDefault("2147483647")
        int debugInfoMaxStackTraceCount();
    }

    /**
     * Client generation and its optional HTTP endpoints.
     */
    JimmerClientConfig client();
}
