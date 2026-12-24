package com.agentstudio.finxscope.web;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.agentstudio.agent.ChatRequest;
import com.agentstudio.config.AgentProperties;
import com.agentstudio.finxscope.audit.AuditService;
import com.agentstudio.finxscope.config.FinXScopeModeService;
import com.agentstudio.finxscope.config.FinXScopeProperties;
import com.agentstudio.finxscope.core.TraceContextHolder;
import com.agentstudio.finxscope.gateway.FinXScopeGateway;
import com.agentstudio.finxscope.intent.IntentEngine;
import com.agentstudio.finxscope.intent.IntentResult;
import com.agentstudio.finxscope.intent.IntentTreeDefinition;
import com.agentstudio.finxscope.intent.IntentTreeSnapshot;
import com.agentstudio.finxscope.intent.IntentTreeStore;
import com.agentstudio.finxscope.memory.MemoryManager;
import com.agentstudio.finxscope.memory.RecalledMemory;
import com.agentstudio.finxscope.observability.BizLogger;
import com.agentstudio.finxscope.observability.MetricsRegistry;
import com.agentstudio.finxscope.security.InputSecurityGuard;
import com.agentstudio.finxscope.security.PermissionService;
import com.agentstudio.finxscope.security.SecurityDecision;
import com.agentstudio.finxscope.skill.DeclarativeSkillRegistry;
import com.agentstudio.finxscope.todo.TodoList;
import com.agentstudio.finxscope.todo.TodoListService;
import com.agentstudio.finxscope.workflow.WorkflowEngine;
import com.agentstudio.skill.Skill;
import com.agentstudio.skill.SkillRegistry;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/finxscope")
public class FinXScopeController {

    private final FinXScopeProperties properties;
    private final FinXScopeModeService modeService;
    private final IntentEngine intentEngine;
    private final IntentTreeStore intentTreeStore;
    private final MemoryManager memoryManager;
    private final AuditService auditService;
    private final MetricsRegistry metrics;
    private final BizLogger bizLogger;
    private final TodoListService todoListService;
    private final InputSecurityGuard securityGuard;
    private final PermissionService permissionService;
    private final FinXScopeGateway gateway;
    private final SkillRegistry skillRegistry;
    private final DeclarativeSkillRegistry declarativeSkillRegistry;
    private final AgentProperties agentProperties;
    private final WorkflowEngine workflowEngine;

    public FinXScopeController(FinXScopeProperties properties,
                               FinXScopeModeService modeService,
                               IntentEngine intentEngine,
                               IntentTreeStore intentTreeStore,
                               MemoryManager memoryManager,
                               AuditService auditService,
                               MetricsRegistry metrics,
                               BizLogger bizLogger,
                               TodoListService todoListService,
                               InputSecurityGuard securityGuard,
                               PermissionService permissionService,
                               FinXScopeGateway gateway,
                               SkillRegistry skillRegistry,
                               DeclarativeSkillRegistry declarativeSkillRegistry,
                               AgentProperties agentProperties,
                               WorkflowEngine workflowEngine) {
        this.properties = properties;
        this.modeService = modeService;
        this.intentEngine = intentEngine;
        this.intentTreeStore = intentTreeStore;
        this.memoryManager = memoryManager;
        this.auditService = auditService;
        this.metrics = metrics;
        this.bizLogger = bizLogger;
        this.todoListService = todoListService;
        this.securityGuard = securityGuard;
        this.permissionService = permissionService;
        this.gateway = gateway;
        this.skillRegistry = skillRegistry;
        this.declarativeSkillRegistry = declarativeSkillRegistry;
        this.agentProperties = agentProperties;
        this.workflowEngine = workflowEngine;
    }

    @GetMapping("/mode")
    public Map<String, Object> currentMode() {
        return modePayload(modeService.current());
    }

    @PostMapping("/mode")
    public Map<String, Object> switchMode(@RequestBody ModeRequest request) {
        return modePayload(modeService.set(request.getMode()));
    }

    @PostMapping("/mode/toggle")
    public Map<String, Object> toggleMode() {
        return modePayload(modeService.toggle());
    }

    private static Map<String, Object> modePayload(FinXScopeModeService.Mode mode) {
        boolean finxscope = mode == FinXScopeModeService.Mode.FINXSCOPE;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("mode", mode.wireValue());
        out.put("finxscope", finxscope);
        out.put("label", finxscope ? "FinXScope 模式" : "普通模式");
        return out;
    }

    @GetMapping("/overview")
    public Map<String, Object> overview() {
        boolean active = modeService.isFinXScope();
        List<Skill> skills = skillRegistry.list();
        int scriptSkills = (int) skills.stream().filter(skill -> !skill.scripts().isEmpty()).count();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("name", "FinXScope");
        out.put("mode", "local-foundation");
        out.put("runtimeMode", modeService.current().wireValue());
        out.put("enabled", active);
        out.put("version", "2.0-local");
        out.put("traceId", TraceContextHolder.current() == null ? "" : TraceContextHolder.current().traceId());

        List<Map<String, Object>> layers = new ArrayList<>();
        layers.add(layer("gateway", "接入网关引擎", active,
                mapOf("protocols", List.of("legacy-sse", "ag-ui"),
                        "maxInputChars", properties.getGateway().getMaxInputChars())));
        layers.add(layer("intent", "意图引擎", active && properties.getIntent().isEnabled(),
                mapOf("treeVersion", intentTreeStore.current().getVersion(),
                        "roots", intentTreeStore.current().getRoots().size(),
                        "autoRouteSkill", properties.getIntent().isAutoRouteSkill())));
        layers.add(layer("runtime", "统一执行引擎", active,
                mapOf("agent", agentProperties.getName(),
                        "maxModelCalls", agentProperties.getMaxModelCalls(),
                        "strategies", workflowEngine.strategies())));
        layers.add(layer("memory", "三层记忆系统", active && properties.getMemory().isEnabled(),
                mapOf("sessions", memoryManager.shortTermMemory().sessionCount(),
                        "turns", memoryManager.shortTermMemory().totalTurns(),
                        "ltmEntries", memoryManager.longTermMemory().size(),
                        "profiles", memoryManager.profileService().count(),
                        "asyncWrite", properties.getMemory().isAsyncWrite())));
        layers.add(layer("skill", "三层技能体系", active,
                mapOf("total", skills.size(),
                        "scriptSkills", scriptSkills,
                        "declarativeSkills", active ? declarativeSkillRegistry.size() : 0,
                        "declarativeVersion", declarativeSkillRegistry.version())));
        layers.add(layer("security", "安全合规", active && properties.getSecurity().isEnabled(),
                mapOf("permissionMode", permissionService.mode(),
                        "blockPromptInjection", properties.getSecurity().isBlockPromptInjection(),
                        "sensitiveWords", properties.getSecurity().getSensitiveWords().size())));
        layers.add(layer("observability", "可观测性", active,
                mapOf("auditEntries", auditService.size(),
                        "events", bizLogger.size(),
                        "metricsEnabled", properties.isMetricsEnabled())));
        layers.add(layer("todo", "TodoList 任务管理", active && properties.getTodo().isEnabled(),
                mapOf("lists", todoListService.count(),
                        "maxSteps", properties.getTodo().getMaxSteps())));
        out.put("layers", layers);
        out.put("metrics", metrics.snapshot());
        return out;
    }

    @PostMapping("/intent/analyze")
    public Map<String, Object> analyze(@RequestBody TextRequest request) {
        String text = request.resolveText();
        IntentResult result = intentEngine.analyze(text, request.getContext());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("treeVersion", intentTreeStore.current().getVersion());
        out.put("result", result);
        return out;
    }

    @GetMapping("/intent/tree")
    public IntentTreeSnapshot intentTree() {
        return intentTreeStore.current();
    }

    @PutMapping("/intent/tree")
    public IntentTreeSnapshot updateIntentTree(@RequestBody IntentTreeDefinition definition) {
        return intentTreeStore.update(definition.getRoots());
    }

    @PostMapping("/intent/reload")
    public IntentTreeSnapshot reloadIntentTree() {
        return intentTreeStore.reload();
    }

    @GetMapping("/intent/versions")
    public List<Map<String, Object>> intentVersions() {
        return intentTreeStore.versions();
    }

    @PostMapping("/intent/rollback/{version}")
    public IntentTreeSnapshot rollbackIntentTree(@PathVariable int version) {
        return intentTreeStore.rollback(version);
    }

    @GetMapping("/memory/{threadId}")
    public Map<String, Object> memory(@PathVariable String threadId,
                                      @RequestParam(required = false) String userId,
                                      @RequestParam(required = false) String q) {
        String effectiveUser = userId == null || userId.isBlank()
                ? TraceContextHolder.currentUserId() : userId;
        Map<String, Object> snapshot = memoryManager.snapshot(threadId, effectiveUser);
        if (q != null && !q.isBlank()) {
            List<RecalledMemory> recalled = memoryManager.longTermMemory()
                    .recall(effectiveUser, q, 5, 0.0);
            snapshot.put("recalled", recalled);
        }
        snapshot.put("threadId", threadId);
        snapshot.put("userId", effectiveUser);
        return snapshot;
    }

    @PostMapping("/memory/{threadId}/clear")
    public Map<String, Object> clearMemory(@PathVariable String threadId) {
        memoryManager.shortTermMemory().clear(threadId);
        return Map.of("threadId", threadId, "cleared", true);
    }

    @GetMapping("/audit")
    public List<?> audit(@RequestParam(defaultValue = "50") int limit) {
        return auditService.recent(limit);
    }

    @GetMapping("/metrics")
    public Map<String, Object> metrics() {
        return metrics.snapshot();
    }

    @GetMapping("/events")
    public List<Map<String, Object>> events(@RequestParam(defaultValue = "50") int limit) {
        return bizLogger.recent(limit);
    }

    @GetMapping("/todos/{threadId}")
    public Map<String, Object> todo(@PathVariable String threadId) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("threadId", threadId);
        out.put("todo", todoListService.find(threadId).orElse(null));
        return out;
    }

    @PostMapping("/todos")
    public TodoList createTodo(@RequestBody CreateTodoRequest request) {
        return todoListService.create(request.getThreadId(), request.getTitle(), request.getSteps());
    }

    @DeleteMapping("/todos/{threadId}")
    public Map<String, Object> deleteTodo(@PathVariable String threadId) {
        return Map.of("threadId", threadId, "deleted", todoListService.delete(threadId));
    }

    @PostMapping("/security/check")
    public SecurityDecision checkSecurity(@RequestBody TextRequest request) {
        return securityGuard.check(request.resolveText());
    }

    @GetMapping("/workflows/strategies")
    public Map<String, Object> workflowStrategies() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("strategies", workflowEngine.strategies());
        out.put("engine", "shared-workflow-engine");
        return out;
    }

    @PostMapping("/skills/reload")
    public Map<String, Object> reloadSkills() {
        int declarative = declarativeSkillRegistry.reload();
        int directory = skillRegistry.reload();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("declarative", declarative);
        out.put("directory", directory);
        out.put("total", skillRegistry.list().size());
        out.put("version", skillRegistry.version());
        return out;
    }

    /**
     * AG-UI protocol chat stream (SSE events: RUN_STARTED, TEXT_MESSAGE_*, TOOL_CALL_*, RUN_FINISHED).
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamAgUi(@RequestBody ChatRequest request) {
        return gateway.stream(request, true);
    }

    private static Map<String, Object> layer(String id, String name, boolean enabled, Map<String, Object> stats) {
        Map<String, Object> layer = new LinkedHashMap<>();
        layer.put("id", id);
        layer.put("name", name);
        layer.put("enabled", enabled);
        layer.put("status", enabled ? "READY" : "DISABLED");
        layer.put("stats", stats);
        return layer;
    }

    private static Map<String, Object> mapOf(Object... pairs) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            out.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return out;
    }

    public static class ModeRequest {
        private String mode;

        public String getMode() {
            return mode;
        }

        public void setMode(String mode) {
            this.mode = mode;
        }
    }

    public static class TextRequest {
        private String text;
        private String message;
        private String context;

        public String getText() {
            return text;
        }

        public void setText(String text) {
            this.text = text;
        }

        public String getMessage() {
            return message;
        }

        public void setMessage(String message) {
            this.message = message;
        }

        public String getContext() {
            return context;
        }

        public void setContext(String context) {
            this.context = context;
        }

        String resolveText() {
            if (text != null && !text.isBlank()) {
                return text;
            }
            return message == null ? "" : message;
        }
    }

    public static class CreateTodoRequest {
        private String threadId;
        private String title;
        private List<String> steps;

        public String getThreadId() {
            return threadId;
        }

        public void setThreadId(String threadId) {
            this.threadId = threadId;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public List<String> getSteps() {
            return steps;
        }

        public void setSteps(List<String> steps) {
            this.steps = steps;
        }
    }
}
