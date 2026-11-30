package io.quarkiverse.jimmer.runtime.client;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;

import org.babyfish.jimmer.error.CodeBasedRuntimeException;
import org.jboss.logging.Logger;

import io.quarkiverse.jimmer.runtime.cfg.JimmerBuildTimeConfig;

public class CodeBasedRuntimeExceptionAdvice extends CommonExceptionAdvice
        implements ExceptionMapper<CodeBasedRuntimeException> {

    private static final Logger LOG = Logger.getLogger(CodeBasedRuntimeExceptionAdvice.class);

    public CodeBasedRuntimeExceptionAdvice(JimmerBuildTimeConfig buildTimeConfig) {
        super(buildTimeConfig);
    }

    @Override
    public Response toResponse(CodeBasedRuntimeException ex) {
        LOG.errorf(ex, "Auto handled HTTP Error(%s)", CodeBasedRuntimeException.class.getName());
        return Response
                .status(buildTimeConfig.errorTranslator().isPresent() ? buildTimeConfig.errorTranslator().get().httpStatus()
                        : 500)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(resultMap(ex))
                .build();
    }
}
