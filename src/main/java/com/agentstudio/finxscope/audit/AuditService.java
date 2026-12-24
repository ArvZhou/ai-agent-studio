package com.agentstudio.finxscope.audit;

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

import com.agentstudio.finxscope.config.FinXScopeProperties;
import com.agentstudio.finxscope.core.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Full-link audit trail: one record per request, kept in memory and appended to
 * data/finxscope/audit.jsonl as structured JSON lines.
 */
@Component
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final FinXScopeProperties properties;
    private final ObjectMapper objectMapper;
    private final Map<String, AuditRecord> records = new LinkedHashMap<>();

    public AuditService(FinXScopeProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public synchronized AuditRecord start(TraceContext trace, String threadId) {
        AuditRecord record = new AuditRecord();
        record.setTraceId(trace == null ? "" : trace.traceId());
        record.setSessionId(threadId == null ? (trace == null ? "" : trace.sessionId()) : threadId);
        record.setUserId(trace == null ? "" : trace.userId());
        record.setChannel(trace == null ? "" : trace.channel());
        record.setStartedAt(Instant.now().toString());
        if (properties.getAudit().isEnabled()) {
            records.put(record.getTraceId(), record);
            trim();
        }
        return record;
    }

    public void finish(AuditRecord record, String status, String error) {
        if (record == null) {
            return;
        }
        long now = System.currentTimeMillis();
        record.setStatus(status == null ? "UNKNOWN" : status);
        if (error != null && !error.isBlank()) {
            record.setError(error);
        }
        record.setFinishedAt(Instant.now().toString());
        try {
            long start = Instant.parse(record.getStartedAt()).toEpochMilli();
            record.setDurationMs(Math.max(0, now - start));
        }
        catch (Exception ignored) {
            record.setDurationMs(0);
        }
        if (properties.getAudit().isEnabled() && properties.getAudit().isPersist()) {
            append(record);
        }
    }

    public synchronized List<AuditRecord> recent(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, Math.max(1, properties.getAudit().getMaxEntries())));
        List<AuditRecord> all = new ArrayList<>(records.values());
        List<AuditRecord> result = new ArrayList<>();
        for (int i = all.size() - 1; i >= 0 && result.size() < safeLimit; i--) {
            result.add(all.get(i));
        }
        return result;
    }

    public synchronized AuditRecord find(String traceId) {
        return records.get(traceId);
    }

    public synchronized int size() {
        return records.size();
    }

    private void trim() {
        int max = Math.max(1, properties.getAudit().getMaxEntries());
        while (records.size() > max) {
            var iterator = records.entrySet().iterator();
            if (!iterator.hasNext()) {
                break;
            }
            iterator.next();
            iterator.remove();
        }
    }

    private void append(AuditRecord record) {
        try {
            Path dir = Path.of(properties.getDataDir()).toAbsolutePath().normalize();
            Files.createDirectories(dir);
            String json = objectMapper.writeValueAsString(record);
            Files.writeString(dir.resolve("audit.jsonl"), json + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
        catch (IOException e) {
            log.debug("Cannot append audit record: {}", e.getMessage());
        }
    }
}
