package io.quarkiverse.jimmer.runtime.client;

import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;

import org.babyfish.jimmer.error.CodeBasedException;

import io.quarkiverse.jimmer.runtime.cfg.JimmerBuildTimeConfig;

public class CodeBasedExceptionMapper implements ExceptionMapper<CodeBasedException> {

    private final JimmerBuildTimeConfig.ErrorTranslator config;

    public CodeBasedExceptionMapper(JimmerBuildTimeConfig config) {
        this.config = config.errorTranslator().orElseThrow();
    }

    @Override
    public Response toResponse(CodeBasedException ex) {
        return JimmerErrorResponse.create(config, ex, ex.getFamily(), ex.getCode(), ex.getFields());
    }
}
