package com.shopsphere.notification.exception;

import org.slf4j.MDC;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import java.util.Optional;

/** Adds the current trace id (from the logging MDC filled by Micrometer Tracing) to every RFC 9457 error body. */
@RestControllerAdvice
public class TraceIdProblemAdvice implements ResponseBodyAdvice<Object> {

    public static final String TRACE_ID = "traceId";

    public static Optional<String> currentTraceId() {
        return Optional.ofNullable(MDC.get(TRACE_ID)).filter(traceId -> !traceId.isBlank());
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
                                  Class<? extends HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (body instanceof ProblemDetail problem) {
            currentTraceId().ifPresent(traceId -> problem.setProperty(TRACE_ID, traceId));
        }
        return body;
    }
}
