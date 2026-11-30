package io.quarkiverse.jimmer.runtime.cfg;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.quarkus.runtime.annotations.ConfigDocMapKey;
import io.quarkus.runtime.annotations.ConfigGroup;
import io.smallrye.config.WithDefault;
import io.smallrye.config.WithName;

/** Build-time settings for Jimmer's OpenAPI document and its HTTP endpoint. */
@ConfigGroup
public interface JimmerOpenApiConfig {

    /**
     * HTTP path that serves the generated OpenAPI document as YAML. Setting a path registers the endpoint.
     * Relative paths use the non-application root, or the management root when the management interface is enabled.
     */
    Optional<String> path();

    /**
     * Properties of the generated OpenAPI document.
     */
    Properties properties();

    @ConfigGroup
    interface Properties {

        /**
         * General information about the API.
         */
        Info info();

        /**
         * Server URLs available to API consumers.
         */
        Optional<List<Server>> servers();

        /**
         * Security requirements for the API. Each list entry is an alternative.
         * Within an entry, all named schemes apply together and each scheme maps to its required scopes.
         */
        Optional<List<Map<String, List<String>>>> securities();

        /**
         * Reusable security definitions.
         */
        Components components();
    }

    @ConfigGroup
    interface Info {

        /**
         * Title in the document's {@code info} section. Defaults to {@code <No title>}.
         */
        Optional<String> title();

        /**
         * Description in the document's {@code info} section. Defaults to {@code <No Description>}.
         */
        Optional<String> description();

        /**
         * URL of the terms of service.
         */
        Optional<String> termsOfService();

        /**
         * Contact information for the API.
         */
        Contact contact();

        /**
         * License information for the API.
         */
        License license();

        /**
         * Version of the documented API. Defaults to {@code 1.0.0}.
         */
        Optional<String> version();
    }

    @ConfigGroup
    interface Contact {

        /**
         * Name of the API contact.
         */
        Optional<String> name();

        /**
         * URL for the API contact.
         */
        Optional<String> url();

        /**
         * Email address of the API contact.
         */
        Optional<String> email();
    }

    @ConfigGroup
    interface License {

        /**
         * Name of the API license.
         */
        Optional<String> name();

        /**
         * License identifier written to {@code info.license.identifier}, for example {@code Apache-2.0}.
         */
        Optional<String> identifier();
    }

    @ConfigGroup
    interface Server {

        /**
         * Server URL, optionally containing named variables.
         */
        Optional<String> url();

        /**
         * Description of the server.
         */
        Optional<String> description();

        /**
         * Variables keyed by their placeholder names in the server URL.
         */
        @ConfigDocMapKey("variable")
        Map<String, Variable> variables();
    }

    @ConfigGroup
    interface Variable {

        /**
         * Allowed values of this server variable.
         */
        Optional<List<String>> enums();

        /**
         * Default value of this server variable.
         */
        @WithName("defaultValue")
        Optional<String> defaultValue();

        /**
         * Description of this server variable.
         */
        Optional<String> description();
    }

    @ConfigGroup
    interface Components {

        /**
         * Reusable security schemes keyed by the names used in the document's security requirements.
         */
        @ConfigDocMapKey("scheme")
        @WithName("securitySchemes")
        Map<String, SecurityScheme> securitySchemes();
    }

    @ConfigGroup
    interface SecurityScheme {

        /**
         * Type of security scheme. Accepted values are {@code apiKey}, {@code http}, {@code oauth2}
         * and {@code openIdConnect}.
         */
        Optional<String> type();

        /**
         * Description of the security scheme.
         */
        Optional<String> description();

        /**
         * Name of the header, query parameter or cookie that carries the key. Required for an {@code apiKey} scheme.
         */
        Optional<String> name();

        /**
         * Location of an API key in the request.
         */
        @WithDefault("HEADER")
        In in();

        /**
         * HTTP authentication scheme, for example {@code basic} or {@code bearer}. Required for an {@code http} scheme.
         */
        Optional<String> scheme();

        /**
         * Hint describing the format of a bearer token.
         */
        Optional<String> bearerFormat();

        /**
         * OAuth 2 flows supported by this scheme.
         */
        Flows flows();

        /**
         * URL of the provider's discovery document. Required for an {@code openIdConnect} scheme.
         */
        Optional<String> openIdConnectUrl();

        /**
         * The location of an API key in a request.
         */
        enum In {
            QUERY,
            HEADER,
            COOKIE
        }
    }

    @ConfigGroup
    interface Flows {

        /**
         * OAuth implicit flow.
         */
        Optional<Flow> implicit();

        /**
         * OAuth password flow.
         */
        Optional<Flow> password();

        /**
         * OAuth client credentials flow.
         */
        @WithName("clientCredentials")
        Optional<Flow> clientCredentials();

        /**
         * OAuth authorization code flow.
         */
        @WithName("authorizationCode")
        Optional<Flow> authorizationCode();
    }

    @ConfigGroup
    interface Flow {

        /**
         * Authorization endpoint URL. Required for the implicit and authorization code flows.
         */
        @WithName("authorizationUrl")
        Optional<String> authorizationUrl();

        /**
         * Token endpoint URL. Required for the password, client credentials and authorization code flows.
         */
        @WithName("tokenUrl")
        Optional<String> tokenUrl();

        /**
         * Endpoint URL for refreshing an access token.
         */
        @WithName("refreshUrl")
        Optional<String> refreshUrl();

        /**
         * OAuth scopes available in this flow, keyed by scope name with a description for each scope.
         */
        @ConfigDocMapKey("flowScopes")
        Map<String, String> scopes();
    }
}
