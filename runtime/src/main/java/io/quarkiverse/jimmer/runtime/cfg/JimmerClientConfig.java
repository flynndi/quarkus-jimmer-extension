package io.quarkiverse.jimmer.runtime.cfg;

import java.util.Optional;

import io.quarkus.runtime.annotations.ConfigGroup;
import io.smallrye.config.WithDefault;

/** Build-time settings for Jimmer's TypeScript and OpenAPI generators. */
@ConfigGroup
public interface JimmerClientConfig {

    /**
     * TypeScript client generation.
     */
    TypeScript ts();

    /**
     * Prefix added to API operation paths in the generated TypeScript client and OpenAPI document.
     */
    Optional<String> uriPrefix();

    /**
     * OpenAPI document generation.
     */
    JimmerOpenApiConfig openapi();

    @ConfigGroup
    interface TypeScript {

        /**
         * HTTP path for the generated TypeScript ZIP archive. Setting a path registers the endpoint.
         * Relative paths use the non-application root, or the management root when the management interface is enabled.
         */
        Optional<String> path();

        /**
         * Name of the exported TypeScript class that provides access to the generated services.
         */
        @WithDefault("Api")
        String apiName();

        /**
         * Number of spaces per indentation level. A value of zero uses the generator's default of four spaces.
         */
        @WithDefault("4")
        int indent();

        /**
         * Whether generated model properties, arrays and maps are writable.
         */
        @WithDefault("false")
        boolean mutable();

        /**
         * Whether generated nullable types accept only {@code undefined} for an absent value,
         * or both {@code null} and {@code undefined}.
         */
        @WithDefault("UNDEFINED")
        NullRenderMode nullRenderMode();

        /**
         * Whether to generate TypeScript enum declarations. By default, enum types are unions of string literals.
         */
        @WithDefault("false")
        boolean isEnumTsStyle();

        /**
         * How nullable values are represented in generated TypeScript clients.
         */
        enum NullRenderMode {
            UNDEFINED,
            NULL_OR_UNDEFINED
        }
    }
}
