package com.agentstudio.finxscope.web;

import java.io.IOException;

import com.agentstudio.finxscope.config.FinXScopeModeService;
import com.agentstudio.finxscope.core.TraceContext;
import com.agentstudio.finxscope.core.TraceContextHolder;
import com.agentstudio.finxscope.observability.MetricsRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Injects traceId / userId / sessionId into MDC and response headers for /api/**.
 * Header protocol:
 *   X-Trace-Id   optional incoming trace id
 *   X-User-Id    optional user id (default demo-user)
 *   X-Session-Id optional session id
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class FinXScopeFilter extends OncePerRequestFilter {

    private final MetricsRegistry metrics;
    private final FinXScopeModeService modeService;

    public FinXScopeFilter(MetricsRegistry metrics, FinXScopeModeService modeService) {
        this.metrics = metrics;
        this.modeService = modeService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/") || modeService.isNormal();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String traceId = sanitize(request.getHeader("X-Trace-Id"), TraceContextHolder.newTraceId(), 64);
        String userId = sanitize(request.getHeader("X-User-Id"), "demo-user", 64);
        String sessionId = sanitize(request.getHeader("X-Session-Id"), "", 64);
        TraceContext context = TraceContextHolder.bind(traceId, sessionId, userId, "http");
        response.setHeader("X-Trace-Id", context.traceId());
        metrics.increment("gateway_requests_total");
        metrics.increment("gateway_active_requests", 1);
        long start = System.currentTimeMillis();
        try {
            filterChain.doFilter(request, response);
        }
        finally {
            metrics.increment("gateway_active_requests", -1);
            metrics.recordTime("gateway_request_duration_ms", System.currentTimeMillis() - start);
            TraceContextHolder.clear();
        }
    }

    private static String sanitize(String raw, String fallback, int maxLength) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String cleaned = raw.trim().replaceAll("[^A-Za-z0-9_.:-]", "");
        if (cleaned.isBlank()) {
            return fallback;
        }
        return cleaned.length() > maxLength ? cleaned.substring(0, maxLength) : cleaned;
    }
}
