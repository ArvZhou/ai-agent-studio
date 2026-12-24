package com.agentstudio.finxscope.gateway;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import com.agentstudio.agent.AgentInvocation;
import com.agentstudio.agent.AgentService;
import com.agentstudio.agent.ChatRequest;
import com.agentstudio.finxscope.audit.AuditRecord;
import com.agentstudio.finxscope.audit.AuditService;
import com.agentstudio.finxscope.config.FinXScopeModeService;
import com.agentstudio.finxscope.config.FinXScopeProperties;
import com.agentstudio.finxscope.core.TraceContext;
import com.agentstudio.finxscope.core.TraceContextHolder;
import com.agentstudio.finxscope.intent.IntentEngine;
import com.agentstudio.finxscope.intent.IntentResult;
import com.agentstudio.finxscope.memory.MemoryContext;
import com.agentstudio.finxscope.memory.MemoryManager;
import com.agentstudio.finxscope.observability.BizLogger;
import com.agentstudio.finxscope.observability.MetricsRegistry;
import com.agentstudio.finxscope.security.InputSecurityGuard;
import com.agentstudio.finxscope.security.PermissionDecision;
import com.agentstudio.finxscope.security.PermissionService;
import com.agentstudio.finxscope.security.SecurityDecision;
import com.agentstudio.skill.Skill;
import com.agentstudio.skill.SkillRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * FinXScope access gateway: protocol adaptation, safety gate, intent analysis,
 * unified execution through AgentProcessEngine semantics, memory, audit and metrics.
 */
@Service
public class FinXScopeGateway {

    private static final Logger log = LoggerFactory.getLogger(FinXScopeGateway.class);
    private static final String AGENT_NAME = "studio-agent";

    private final FinXScopeProperties properties;
    private final FinXScopeModeService modeService;
    private final InputSecurityGuard securityGuard;
    private final PermissionService permissionService;
    private final IntentEngine intentEngine;
    private final MemoryManager memoryManager;
    private final AuditService auditService;
    private final MetricsRegistry metrics;
    private final BizLogger bizLogger;
    private final AgentService agentService;
    private final SkillRegistry skillRegistry;
    private final ObjectMapper objectMapper;

    public FinXScopeGateway(FinXScopeProperties properties,
                            FinXScopeModeService modeService,
                            InputSecurityGuard securityGuard,
                            PermissionService permissionService,
                            IntentEngine intentEngine,
                            MemoryManager memoryManager,
                            AuditService auditService,
                            MetricsRegistry metrics,
                            BizLogger bizLogger,
                            AgentService agentService,
                            SkillRegistry skillRegistry,
                            ObjectMapper objectMapper) {
        this.properties = properties;
        this.modeService = modeService;
        this.securityGuard = securityGuard;
        this.permissionService = permissionService;
        this.intentEngine = intentEngine;
        this.memoryManager = memoryManager;
        this.auditService = auditService;
        this.metrics = metrics;
        this.bizLogger = bizLogger;
        this.agentService = agentService;
        this.skillRegistry = skillRegistry;
        this.objectMapper = objectMapper;
    }

    /**
     * Streams a chat turn.
     *
     * @param request chat request
     * @param agui    true to emit AG-UI protocol events, false for legacy SSE events
     */
    public SseEmitter stream(ChatRequest request, boolean agui) {
        if (modeService.isNormal()) {
            // Normal mode: bypass FinXScope orchestration and run the original agent path.
            return agentService.stream(request);
        }
        if (agui && !properties.getGateway().isAguiEnabled()) {
            throw new IllegalArgumentException("AG-UI protocol is disabled (ai.finxscope.gateway.agui-enabled=false)");
        }
        String threadId = AgentService.normaliseThreadId(request.threadId());
        TraceContext trace = TraceContextHolder.current();
        if (trace == null) {
            trace = new TraceContext(TraceContextHolder.newTraceId(), threadId, "demo-user", "direct");
        }
        else if (!threadId.equals(trace.sessionId())) {
            trace = new TraceContext(trace.traceId(), threadId, trace.userId(), trace.channel());
        }
        RunSession session = new RunSession(request, trace, threadId, agui);
        session.start();
        return session.emitter;
    }

    private final class RunSession {
        private final ChatRequest request;
        private final TraceContext trace;
        private final String threadId;
        private final String runId;
        private final boolean agui;
        private final SseEmitter emitter = new SseEmitter(0L);
        private final AgUiEventTranslator translator;
        private final AuditRecord audit;
        private final long startMillis = System.currentTimeMillis();
        private final AtomicBoolean terminal = new AtomicBoolean(false);
        private final StringBuilder assistantText = new StringBuilder();
        private final List<String> toolCalls = new ArrayList<>();
        private final Object sendLock = new Object();

        private String intentId = "";
        private String effectiveSkill = "";

        private RunSession(ChatRequest request, TraceContext trace, String threadId, boolean agui) {
            this.request = request;
            this.trace = trace;
            this.threadId = threadId;
            this.runId = "run-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            this.agui = agui;
            this.translator = agui ? new AgUiEventTranslator(threadId, runId) : null;
            this.audit = auditService.start(trace, threadId);
            emitter.onTimeout(emitter::complete);
            emitter.onError(error -> finishError("客户端连接中断：" + error.getMessage(), "ABORTED", false));
        }

        private synchronized void start() {
            metrics.increment("finxscope_requests_total");
            metrics.increment("finxscope_active_requests", 1);
            String message = request.message() == null ? "" : request.message().trim();
            audit.setInput(truncate(message, 4000));
            bizLogger.event("request_received", trace, fields(
                    "threadId", threadId,
                    "inputChars", message.length(),
                    "attachments", request.attachmentIds().size(),
                    "protocol", agui ? "ag-ui" : "legacy-sse"));

            try {
                if (message.length() > properties.getGateway().getMaxInputChars()) {
                    emitEvent(baseStart(null, null, null));
                    finishError("输入过长，超过 FinXScope 网关限制（"
                            + properties.getGateway().getMaxInputChars() + " 字符）", "REJECTED", true);
                    return;
                }

                // 1. Input security gate
                SecurityDecision security = securityGuard.check(message);
                audit.setSecurityAction(security.action());
                audit.setSecurityReasons(security.reasons());
                if (security.isBlocked()) {
                    Map<String, Object> start = baseStart(null, security.action(), security.reasons());
                    emitEvent(start);
                    metrics.increment("finxscope_security_blocked_total");
                    finishError("请求被 FinXScope 安全策略拦截：" + String.join("; ", security.reasons()),
                            "BLOCKED", true);
                    return;
                }

                // 2. Intent engine (NER -> rewrite -> classify -> skill mapping)
                String shortTermContext = memoryManager.shortTermContext(threadId);
                IntentResult intent = intentEngine.analyze(message, shortTermContext);
                this.intentId = intent.intentId();
                audit.setRewrittenInput(intent.rewrittenText());
                audit.setIntentId(intent.intentId());
                audit.setIntentName(intent.intentName());
                audit.setIntentPath(intent.intentPath());
                audit.setIntentConfidence(intent.confidence());
                audit.setEntities(new ArrayList<>(intent.entities()));
                metrics.increment("finxscope_intent_total");
                metrics.increment("finxscope_intent_" + metricKey(intent.intentId()) + "_total");

                // 3. Skill permission + routing
                List<String> warnings = new ArrayList<>();
                String resolvedSkill;
                try {
                    resolvedSkill = resolveSkill(intent, warnings);
                }
                catch (IllegalArgumentException e) {
                    emitEvent(baseStart(intent, security.action(), security.reasons()));
                    finishError(e.getMessage(), "REJECTED", true);
                    return;
                }
                if (warnings.stream().anyMatch(warning -> warning.startsWith("REJECTED:"))) {
                    String reason = warnings.stream()
                            .filter(warning -> warning.startsWith("REJECTED:"))
                            .findFirst().orElse("REJECTED: forbidden")
                            .substring("REJECTED:".length()).trim();
                    warnings.removeIf(warning -> warning.startsWith("REJECTED:"));
                    Map<String, Object> start = baseStart(intent, security.action(), security.reasons());
                    if (!warnings.isEmpty()) {
                        start.put("warnings", warnings);
                    }
                    emitEvent(start);
                    metrics.increment("finxscope_security_blocked_total");
                    finishError("技能权限校验失败：" + reason, "REJECTED", true);
                    return;
                }
                this.effectiveSkill = resolvedSkill == null ? "" : resolvedSkill;
                audit.setEffectiveSkill(this.effectiveSkill);

                List<String> allSkillNames = skillRegistry.list().stream().map(Skill::name).toList();
                List<String> allowedSkillNames = permissionService.allowedSkillNames(
                        trace.userId(), AGENT_NAME, allSkillNames);

                // 4. Three-layer memory context
                String queryForMemory = intent.rewrittenText().isBlank() ? message : intent.rewrittenText();
                MemoryContext memory = memoryManager.prepareContext(trace.userId(), threadId, queryForMemory);
                audit.setMemoryRecalled(memory.recalled().size());

                // 5. Build prompt context block
                String contextBlock = buildContextBlock(intent, allowedSkillNames, allSkillNames, memory);

                // 6. Emit start event (legacy or AG-UI RUN_STARTED)
                Map<String, Object> start = baseStart(intent, security.action(), security.reasons());
                if (resolvedSkill != null) {
                    start.put("skill", resolvedSkill);
                }
                if (security.isWarning()) {
                    start.put("securityWarning", security.reasons());
                }
                if (!warnings.isEmpty()) {
                    start.put("warnings", warnings);
                }
                emitEvent(start);

                // 7. Delegate to unified agent runtime
                String modelMessage = intent.rewrittenText() == null || intent.rewrittenText().isBlank()
                        ? message : intent.rewrittenText();
                AgentInvocation invocation = new AgentInvocation(
                        modelMessage,
                        threadId,
                        request.attachmentIds(),
                        resolvedSkill,
                        contextBlock,
                        allowedSkillNames.isEmpty() ? null : Set.copyOf(allowedSkillNames));
                agentService.runStream(invocation, this::handleEvent);
            }
            catch (Exception e) {
                log.error("FinXScope gateway failed", e);
                finishError("FinXScope 执行失败：" + e.getMessage(), "ERROR", true);
            }
        }

        private String resolveSkill(IntentResult intent, List<String> warnings) {
            String requestedSkill = request.skill() == null ? "" : request.skill().trim();
            if (!requestedSkill.isEmpty()) {
                if (skillRegistry.find(requestedSkill).isEmpty()) {
                    throw new IllegalArgumentException("Skill not found: " + requestedSkill + ". Available: "
                            + skillRegistry.list().stream().map(Skill::name).toList());
                }
                PermissionDecision decision = permissionService.check(trace.userId(), AGENT_NAME, requestedSkill);
                if (!decision.allowed()) {
                    if (permissionService.isRejectMode()) {
                        warnings.add("REJECTED: " + decision.reason());
                        return null;
                    }
                    warnings.add("skill '" + requestedSkill + "' filtered by permission: " + decision.reason());
                    return null;
                }
                return requestedSkill;
            }
            if (!properties.getIntent().isAutoRouteSkill() || intent.matchedSkills().isEmpty()) {
                return null;
            }
            for (String candidate : intent.matchedSkills()) {
                if (skillRegistry.find(candidate).isEmpty()) {
                    continue;
                }
                if (!permissionService.isSkillAllowed(trace.userId(), AGENT_NAME, candidate)) {
                    continue;
                }
                return candidate;
            }
            return null;
        }

        private String buildContextBlock(IntentResult intent,
                                         List<String> allowedSkillNames,
                                         List<String> allSkillNames,
                                         MemoryContext memory) {
            StringBuilder sb = new StringBuilder();
            sb.append("[FinXScope 会话上下文]\n");
            sb.append("threadId: ").append(threadId).append('\n');
            sb.append("userId: ").append(trace.userId()).append('\n');
            sb.append("intent: ").append(intent.intentId()).append(" (").append(intent.intentName()).append(")\n");
            if (!allowedSkillNames.isEmpty() && allowedSkillNames.size() < allSkillNames.size()) {
                sb.append("允许使用的 skills: ").append(String.join(", ", allowedSkillNames)).append('\n');
            }
            if (!memory.promptBlock().isBlank()) {
                sb.append('\n').append(memory.promptBlock()).append('\n');
            }
            return sb.toString().trim();
        }

        private Map<String, Object> baseStart(IntentResult intent,
                                              String securityAction,
                                              List<String> securityReasons) {
            Map<String, Object> start = new LinkedHashMap<>();
            start.put("type", "start");
            start.put("threadId", threadId);
            start.put("traceId", trace.traceId());
            start.put("runId", runId);
            start.put("userId", trace.userId());
            if (securityAction != null && !"PASS".equalsIgnoreCase(securityAction)) {
                start.put("securityAction", securityAction);
                start.put("securityReasons", securityReasons == null ? List.of() : securityReasons);
            }
            if (intent != null) {
                Map<String, Object> intentMeta = new LinkedHashMap<>();
                intentMeta.put("id", intent.intentId());
                intentMeta.put("name", intent.intentName());
                intentMeta.put("path", intent.intentPath());
                intentMeta.put("confidence", intent.confidence());
                intentMeta.put("rewritten", intent.rewrittenText());
                intentMeta.put("fallback", intent.fallback());
                intentMeta.put("entities", intent.entities());
                intentMeta.put("matchedSkills", intent.matchedSkills());
                start.put("intent", intentMeta);
            }
            return start;
        }

        private synchronized void handleEvent(Map<String, Object> event) {
            if (terminal.get()) {
                return;
            }
            String type = String.valueOf(event.get("type"));
            switch (type) {
                case "delta" -> {
                    assistantText.append(str(event.get("text")));
                    emitEvent(event);
                }
                case "tool_call" -> {
                    String name = str(event.get("name"));
                    toolCalls.add(name);
                    audit.setToolCalls(new ArrayList<>(toolCalls));
                    metrics.increment("finxscope_tool_calls_total");
                    metrics.increment("finxscope_tool_" + metricKey(name) + "_total");
                    bizLogger.event("tool_call", trace, fields(
                            "threadId", threadId,
                            "tool", name,
                            "arguments", truncate(str(event.get("arguments")), 300)));
                    emitEvent(event);
                }
                case "tool_result" -> emitEvent(event);
                case "error" -> finishError(str(event.get("message")), "ERROR", true);
                case "done" -> finishSuccess();
                default -> emitEvent(event);
            }
        }

        private synchronized void finishSuccess() {
            if (!terminal.compareAndSet(false, true)) {
                return;
            }
            String assistant = assistantText.toString();
            long duration = System.currentTimeMillis() - startMillis;
            try {
                memoryManager.recordTurn(trace.userId(), threadId,
                        request.message() == null ? "" : request.message(),
                        assistant, intentId, effectiveSkill, trace);
            }
            catch (Exception e) {
                log.warn("Memory write failed: {}", e.getMessage());
            }
            audit.setAssistantPreview(truncate(assistant, 500));
            audit.setToolCalls(new ArrayList<>(toolCalls));
            auditService.finish(audit, "SUCCESS", null);

            metrics.increment("finxscope_requests_success_total");
            metrics.increment("finxscope_active_requests", -1);
            metrics.recordTime("finxscope_request_duration_ms", duration);
            if (!assistant.isEmpty()) {
                metrics.increment("finxscope_assistant_chars_total", assistant.length());
            }
            bizLogger.event("request_finished", trace, fields(
                    "threadId", threadId,
                    "status", "SUCCESS",
                    "durationMs", duration,
                    "intent", intentId,
                    "skill", effectiveSkill,
                    "toolCalls", toolCalls.size(),
                    "assistantChars", assistant.length()));

            Map<String, Object> done = new LinkedHashMap<>();
            done.put("type", "done");
            done.put("threadId", threadId);
            done.put("traceId", trace.traceId());
            done.put("runId", runId);
            done.put("durationMs", duration);
            emitEvent(done);
            complete();
        }

        private synchronized void finishError(String message, String status, boolean emitErrorEvent) {
            if (!terminal.compareAndSet(false, true)) {
                return;
            }
            String safeMessage = message == null || message.isBlank() ? "Unknown error" : message;
            long duration = System.currentTimeMillis() - startMillis;
            audit.setAssistantPreview(truncate(assistantText.toString(), 500));
            audit.setToolCalls(new ArrayList<>(toolCalls));
            auditService.finish(audit, status, safeMessage);

            metrics.increment("finxscope_active_requests", -1);
            metrics.recordTime("finxscope_request_duration_ms", duration);
            if ("BLOCKED".equals(status) || "REJECTED".equals(status)) {
                metrics.increment("finxscope_rejected_total");
            }
            else if ("ERROR".equals(status)) {
                metrics.increment("finxscope_errors_total");
            }
            bizLogger.event("request_finished", trace, fields(
                    "threadId", threadId,
                    "status", status,
                    "durationMs", duration,
                    "error", safeMessage));

            if (emitErrorEvent) {
                Map<String, Object> error = new LinkedHashMap<>();
                error.put("type", "error");
                error.put("message", safeMessage);
                error.put("traceId", trace.traceId());
                error.put("runId", runId);
                emitEvent(error);
            }
            complete();
        }

        private void emitEvent(Map<String, Object> raw) {
            if (agui) {
                for (Map<String, Object> event : translator.translate(raw)) {
                    write(event);
                }
                return;
            }
            Map<String, Object> copy = new LinkedHashMap<>(raw);
            copy.putIfAbsent("traceId", trace.traceId());
            copy.putIfAbsent("runId", runId);
            write(copy);
        }

        private void write(Map<String, Object> event) {
            try {
                String json = objectMapper.writeValueAsString(event);
                synchronized (sendLock) {
                    emitter.send(SseEmitter.event()
                            .name("message")
                            .data(json, MediaType.APPLICATION_JSON));
                }
            }
            catch (Exception e) {
                log.debug("SSE send failed (client disconnected?): {}", e.getMessage());
            }
        }

        private void complete() {
            try {
                synchronized (sendLock) {
                    emitter.complete();
                }
            }
            catch (Exception ignored) {
                // already completed
            }
        }
    }

    private static Map<String, Object> fields(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            if (pairs[i] != null) {
                map.put(String.valueOf(pairs[i]), pairs[i + 1]);
            }
        }
        return map;
    }

    private static String metricKey(String value) {
        if (value == null || value.isBlank()) {
            return "unknown";
        }
        return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_");
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
