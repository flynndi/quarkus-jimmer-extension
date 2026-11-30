package io.quarkiverse.jimmer.test.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URL;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;

class NativeSwaggerUiManagementTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = SwaggerUiTestSupport.application("jdbc:h2:mem:native-swagger-management")
            .overrideConfigKey("quarkus.management.enabled", "true")
            .overrideConfigKey("quarkus.management.test-port", "0")
            .overrideConfigKey("quarkus.management.root-path", "/operations");

    @TestHTTPResource
    URL applicationUrl;

    @TestHTTPResource(management = true)
    URL managementUrl;

    @Test
    void absoluteUiAndSpecPathsUseTheManagementServerWithDifferentRootPaths() throws Exception {
        String html = SwaggerUiTestSupport.assertUiAndAssets(managementUrl.toURI().resolve("/native/swagger"));
        SwaggerUiTestSupport.assertGroupedSpecifications(managementUrl.toURI(), html);
        for (String path : List.of("/native/swagger", "/native/swagger/swagger-ui-bundle.js", "/jimmer/openapi.yml")) {
            assertEquals(404, HttpFeatureTestSupport.get(applicationUrl.toURI().resolve(path)).statusCode(), path);
        }
        assertEquals(404, HttpFeatureTestSupport.get(managementUrl.toURI().resolve("/operations/openapi")).statusCode());
        assertEquals(200,
                HttpFeatureTestSupport.get(applicationUrl.toURI().resolve("/app/http-feature/status")).statusCode());
    }
}
