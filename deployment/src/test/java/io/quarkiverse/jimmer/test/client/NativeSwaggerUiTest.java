package io.quarkiverse.jimmer.test.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URL;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;

class NativeSwaggerUiTest {

    @RegisterExtension
    static final QuarkusExtensionTest APP = SwaggerUiTestSupport.application("jdbc:h2:mem:native-swagger");

    @TestHTTPResource
    URL baseUrl;

    @Test
    void nativeUiServesAllLinkedAssetsAndLoadsTheSelectedJimmerGroup() throws Exception {
        String html = SwaggerUiTestSupport.assertUiAndAssets(baseUrl.toURI().resolve("/native/swagger"));
        SwaggerUiTestSupport.assertGroupedSpecifications(baseUrl.toURI(), html);
        assertEquals(200, HttpFeatureTestSupport.get(baseUrl.toURI().resolve("/app/http-feature/status")).statusCode());
        assertEquals(200, HttpFeatureTestSupport.get(baseUrl.toURI().resolve("/app/http-feature/administration")).statusCode());
    }

    @Test
    void standaloneUiDoesNotInstallTheSmallRyeScannerOrItsDefaultEndpoint() throws Exception {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        assertThrows(ClassNotFoundException.class,
                () -> Class.forName("io.quarkus.smallrye.openapi.runtime.OpenApiDocumentService", false, loader));
        for (String path : List.of("/app/internal/openapi", "/q/openapi", "/openapi", "/openapi.html",
                "/jimmer-client/swagger-ui.css", "/jimmer-client/swagger-ui.js")) {
            assertEquals(404, HttpFeatureTestSupport.get(baseUrl.toURI().resolve(path)).statusCode(), path);
        }
    }
}
