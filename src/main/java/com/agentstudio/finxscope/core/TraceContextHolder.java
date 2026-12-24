package com.agentstudio.finxscope.core;

import java.util.UUID;

import org.slf4j.MDC;

/**
 * Thread-local + MDC holder for traceId / sessionId / userId.
 */
public final class TraceContextHolder {

    public static final String TRACE_ID = "traceId";
    public static final String SESSION_ID = "sessionId";
    public static final String USER_ID = "userId";
    public static final String CHANNEL = "channel";

    private static final ThreadLocal<TraceContext> HOLDER = new ThreadLocal<>();

    private TraceContextHolder() {
    }

    public static TraceContext bind(String traceId, String sessionId, String userId, String channel) {
        String safeTrace = isBlank(traceId) ? newTraceId() : traceId.trim();
        String safeSession = isBlank(sessionId) ? "" : sessionId.trim();
        String safeUser = isBlank(userId) ? "demo-user" : userId.trim();
        String safeChannel = isBlank(channel) ? "http" : channel.trim();
        TraceContext context = new TraceContext(safeTrace, safeSession, safeUser, safeChannel);
        HOLDER.set(context);
        putMdc(context);
        return context;
    }

    public static TraceContext current() {
        return HOLDER.get();
    }

    public static String currentUserId() {
        TraceContext context = HOLDER.get();
        return context == null ? "demo-user" : context.userId();
    }

    public static void updateSession(String sessionId) {
        TraceContext context = HOLDER.get();
        if (context == null) {
            return;
        }
        TraceContext updated = new TraceContext(context.traceId(), sessionId, context.userId(), context.channel());
        HOLDER.set(updated);
        putMdc(updated);
    }

    public static void clear() {
        HOLDER.remove();
        MDC.remove(TRACE_ID);
        MDC.remove(SESSION_ID);
        MDC.remove(USER_ID);
        MDC.remove(CHANNEL);
    }

    public static String newTraceId() {
        return "fx-" + UUID.randomUUID().toString().replace("-", "");
    }

    private static void putMdc(TraceContext context) {
        MDC.put(TRACE_ID, context.traceId());
        MDC.put(SESSION_ID, context.sessionId());
        MDC.put(USER_ID, context.userId());
        MDC.put(CHANNEL, context.channel());
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
