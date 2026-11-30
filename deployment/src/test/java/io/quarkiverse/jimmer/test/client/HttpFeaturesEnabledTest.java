package io.quarkiverse.jimmer.test.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.net.http.HttpRequest;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.jimmer.runtime.util.Constant;
import io.quarkus.builder.Version;
import io.quarkus.maven.dependency.Dependency;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import tools.jackson.databind.json.JsonMapper;

class HttpFeaturesEnabledTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
            .withApplicationRoot(HttpFeatureTestSupport::addMetadata)
            .setForcedDependencies(List.of(Dependency.of("io.quarkus", "quarkus-rest-jackson", Version.getVersion())))
            .overrideConfigKey("quarkus.datasource.devservices.enabled", "false")
            .overrideConfigKey("quarkus.redis.devservices.enabled", "false")
            .overrideConfigKey("quarkus.datasource.db-kind", "h2")
            .overrideConfigKey("quarkus.datasource.jdbc.url", "jdbc:h2:mem:http-enabled")
            .overrideConfigKey("quarkus.http.root-path", "/app")
            .overrideConfigKey("quarkus.http.non-application-root-path", "internal")
            .overrideConfigKey("quarkus.jimmer.client.openapi.path", "docs/spec.yml")
            .overrideConfigKey("quarkus.jimmer.client.ts.path", "docs/typescript.zip")
            .overrideConfigKey("quarkus.jimmer.error-translator.enabled", "true")
            .overrideConfigKey("quarkus.jimmer.error-translator.http-status", "409")
            .overrideConfigKey("quarkus.jimmer.error-translator.debug-info-supported", "true")
            .overrideConfigKey("quarkus.jimmer.error-translator.debug-info-max-stack-trace-count", "1");

    @TestHTTPResource
    URL baseUrl;

    @Test
    void servesOnlyConfiguredDocumentsWithQuarkusRelativePathResolution() throws Exception {
        var specUri = baseUrl.toURI().resolve("/app/internal/docs/spec.yml");
        var spec = HttpFeatureTestSupport.send(HttpRequest.newBuilder(specUri).header("Accept", "application/yml").GET());
        assertEquals(200, spec.statusCode());
        assertEquals("application/yml", spec.headers().firstValue("content-type").orElseThrow());
        assertTrue(spec.body().contains("/http-feature/status"));
        var post = HttpFeatureTestSupport.send(HttpRequest.newBuilder(specUri).POST(HttpRequest.BodyPublishers.noBody()));
        assertTrue(post.statusCode() == 404 || post.statusCode() == 405, "Unexpected POST response: " + post.statusCode());
        assertEquals(200,
                HttpFeatureTestSupport.get(baseUrl.toURI().resolve("/app/internal/docs/typescript.zip")).statusCode());
        assertEquals(404, HttpFeatureTestSupport.get(baseUrl.toURI().resolve("/openapi.yml")).statusCode());
        assertEquals(404, HttpFeatureTestSupport.get(baseUrl.toURI().resolve(Constant.BY_IDS)).statusCode());
    }

    @Test
    void explicitlyEnabledMapperWritesAJsonErrorResponse() throws Exception {
        var response = HttpFeatureTestSupport.get(baseUrl.toURI().resolve("/app/http-feature/failure"));
        assertEquals(409, response.statusCode(), response.body());
        assertTrue(response.headers().firstValue("content-type").orElse("").startsWith("application/json"));
        var error = JsonMapper.shared().readTree(response.body());
        assertEquals("HTTP_TEST", error.path("family").asString());
        assertEquals("EXPECTED_FAILURE", error.path("code").asString());
    }

    @Test
    void checkedExceptionIncludesBusinessFieldsAndLimitedDebugInfoForEachCause() throws Exception {
        var response = HttpFeatureTestSupport.get(baseUrl.toURI().resolve("/app/http-feature/checked-failure"));
        assertEquals(409, response.statusCode(), response.body());
        assertTrue(response.headers().firstValue("content-type").orElse("").startsWith("application/json"));
        var error = JsonMapper.shared().readTree(response.body());
        assertEquals("HTTP_TEST", error.path("family").asString());
        assertEquals("BOOK_NOT_FOUND", error.path("code").asString());
        assertEquals(42L, error.path("bookId").asLong());

        var debug = error.path("debugInfo");
        assertEquals("Book lookup failed", debug.path("message").asString());
        assertEquals(1, debug.path("stackFrames").size());
        assertTrue(debug.path("stackFrames").path(0).asString().contains("Endpoint.checkedFailure("));
        var cause = debug.path("causeBy");
        assertEquals("Unknown book", cause.path("message").asString());
        assertEquals(1, cause.path("stackFrames").size());
    }
}
