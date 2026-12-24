package com.agentstudio.finxscope.core;

/**
 * Request-scoped trace information propagated through the FinXScope pipeline.
 */
public record TraceContext(String traceId, String sessionId, String userId, String channel) {
}
