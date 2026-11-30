package io.quarkiverse.jimmer.runtime.client;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.jboss.logging.Logger;

import io.quarkiverse.jimmer.runtime.cfg.JimmerBuildTimeConfig;

final class JimmerErrorResponse {

    private static final Logger LOG = Logger.getLogger(JimmerErrorResponse.class);

    private JimmerErrorResponse() {
    }

    static Response create(JimmerBuildTimeConfig.ErrorTranslator config, Exception ex,
            String family, String code, Map<String, ?> fields) {
        LOG.errorf(ex, "Mapped Jimmer error %s.%s", family, code);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("family", family);
        body.put("code", code);
        body.putAll(fields);
        if (config.debugInfoSupported()) {
            body.put("debugInfo", debugInfo(ex, config.debugInfoMaxStackTraceCount()));
        }
        return Response.status(config.httpStatus()).type(MediaType.APPLICATION_JSON_TYPE).entity(body).build();
    }

    private static Map<String, Object> debugInfo(Throwable ex, int maxStackTraceCount) {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("message", ex.getMessage());
        info.put("stackFrames", Arrays.stream(ex.getStackTrace())
                .limit(maxStackTraceCount)
                .map(StackTraceElement::toString)
                .toList());
        if (ex.getCause() != null) {
            info.put("causeBy", debugInfo(ex.getCause(), maxStackTraceCount));
        }
        return info;
    }
}
