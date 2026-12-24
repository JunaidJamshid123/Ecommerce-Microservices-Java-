package com.shopsphere.notification.exception;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Checks that error bodies carry the current trace id, and only when there is one. */
class TraceIdProblemAdviceTests {

    private final TraceIdProblemAdvice advice = new TraceIdProblemAdvice();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void addsTraceIdToProblemDetail() {
        MDC.put("traceId", "4bf92f3577b34da6a3ce929d0e0e4736");
        ProblemDetail problem = write(ProblemDetail.forStatus(HttpStatus.NOT_FOUND));
        assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", problem.getProperties().get("traceId"));
    }

    @Test
    void leavesProblemUnchangedWithoutTrace() {
        ProblemDetail problem = write(ProblemDetail.forStatus(HttpStatus.NOT_FOUND));
        assertNull(problem.getProperties());
    }

    @Test
    void ignoresNormalResponses() {
        MDC.put("traceId", "4bf92f3577b34da6a3ce929d0e0e4736");
        assertEquals("ok", advice.beforeBodyWrite("ok", null, null, null, null, null));
    }

    private ProblemDetail write(ProblemDetail problem) {
        return (ProblemDetail) advice.beforeBodyWrite(problem, null, null, null, null, null);
    }
}
