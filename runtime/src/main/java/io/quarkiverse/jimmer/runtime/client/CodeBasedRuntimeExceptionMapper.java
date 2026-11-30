package io.quarkiverse.jimmer.runtime.client;

import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;

import org.babyfish.jimmer.error.CodeBasedRuntimeException;

import io.quarkiverse.jimmer.runtime.cfg.JimmerBuildTimeConfig;

public class CodeBasedRuntimeExceptionMapper implements ExceptionMapper<CodeBasedRuntimeException> {

    private final JimmerBuildTimeConfig.ErrorTranslator config;

    public CodeBasedRuntimeExceptionMapper(JimmerBuildTimeConfig config) {
        this.config = config.errorTranslator().orElseThrow();
    }

    @Override
    public Response toResponse(CodeBasedRuntimeException ex) {
        return JimmerErrorResponse.create(config, ex, ex.getFamily(), ex.getCode(), ex.getFields());
    }
}
