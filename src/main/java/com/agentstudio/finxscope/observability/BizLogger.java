package com.agentstudio.finxscope.observability;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;

import com.agentstudio.finxscope.config.FinXScopeProperties;
import com.agentstudio.finxscope.core.TraceContext;
import com.agentstudio.finxscope.core.TraceContextHolder;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Structured business logger with trace context. Writes human-readable JSON lines
 * to the console and (optionally) to data/finxscope/biz.jsonl.
 */
@Component
public class BizLogger {

    private static final Logger log = LoggerFactory.getLogger("finxscope.biz");
    private static final int MAX_RECENT = 300;

    private final ObjectMapper objectMapper;
    private final FinXScopeProperties properties;
    private final ConcurrentLinkedDeque<Map<String, Object>> recent = new ConcurrentLinkedDeque<>();

    public BizLogger(ObjectMapper objectMapper, FinXScopeProperties properties) {
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    public void event(String name, Map<String, Object> fields) {
        event(name, TraceContextHolder.current(), fields);
    }

    public void event(String name, TraceContext trace, Map<String, Object> fields) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ts", Instant.now().toString());
        payload.put("event", name);
        if (trace != null) {
            payload.put("traceId", trace.traceId());
            if (trace.sessionId() != null && !trace.sessionId().isBlank()) {
                payload.put("sessionId", trace.sessionId());
            }
            payload.put("userId", trace.userId());
            payload.put("channel", trace.channel());
        }
        if (fields != null) {
            fields.forEach((key, value) -> {
                if (value != null) {
                    payload.put(key, value);
                }
            });
        }
        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        }
        catch (Exception e) {
            log.warn("Cannot serialize biz log event '{}': {}", name, e.getMessage());
            return;
        }
        log.info(json);
        append(json);
        recent.addFirst(payload);
        while (recent.size() > MAX_RECENT) {
            recent.pollLast();
        }
    }

    public List<Map<String, Object>> recent(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, MAX_RECENT));
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> item : recent) {
            if (result.size() >= safeLimit) {
                break;
            }
            result.add(item);
        }
        return result;
    }

    public int size() {
        return recent.size();
    }

    private void append(String json) {
        if (!properties.getAudit().isPersist()) {
            return;
        }
        try {
            Path dir = Path.of(properties.getDataDir()).toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("biz.jsonl"), json + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
        catch (IOException e) {
            log.debug("Cannot append biz log file: {}", e.getMessage());
        }
    }
}
