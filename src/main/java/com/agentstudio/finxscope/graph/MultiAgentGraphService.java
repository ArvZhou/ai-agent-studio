package com.agentstudio.finxscope.graph;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import com.agentstudio.finxscope.graph.AgentGraphDefinition.AgentDef;
import com.agentstudio.finxscope.graph.AgentGraphDefinition.BranchDef;
import com.agentstudio.finxscope.graph.AgentGraphDefinition.EdgeDef;
import com.agentstudio.finxscope.graph.AgentGraphDefinition.NodeDef;
import com.agentstudio.finxscope.observability.MetricsRegistry;
import com.agentstudio.finxscope.todo.TodoTools;
import com.agentstudio.mcp.McpToolService;
import com.agentstudio.skill.SkillTools;
import com.alibaba.cloud.ai.graph.CompileConfig;
import com.alibaba.cloud.ai.graph.CompiledGraph;
import com.alibaba.cloud.ai.graph.KeyStrategy;
import com.alibaba.cloud.ai.graph.KeyStrategyFactory;
import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.StateGraph;
import com.alibaba.cloud.ai.graph.action.AsyncEdgeAction;
import com.alibaba.cloud.ai.graph.action.AsyncNodeAction;
import com.alibaba.cloud.ai.graph.agent.Builder;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.agent.hook.modelcalllimit.ModelCallLimitHook;
import com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Service;

/**
 * Loads agents and graph topology from {@code finxscope/agents.xml} and builds a
 * Spring AI Alibaba StateGraph where every node wraps a ReactAgent. Shared state
 * carries the original input plus each node's declared output key.
 */
@Service
public class MultiAgentGraphService {

    private static final Logger log = LoggerFactory.getLogger(MultiAgentGraphService.class);
    private static final String INPUT_KEY = "input";

    private final ChatModel chatModel;
    private final SkillTools skillTools;
    private final TodoTools todoTools;
    private final McpToolService mcpToolService;
    private final MultiAgentProperties properties;
    private final MetricsRegistry metrics;

    private volatile AgentGraphDefinition definition;
    private volatile Map<String, ReactAgent> agentPool = Map.of();
    private volatile String loadError;

    public MultiAgentGraphService(ChatModel chatModel,
                                  SkillTools skillTools,
                                  TodoTools todoTools,
                                  McpToolService mcpToolService,
                                  MultiAgentProperties properties,
                                  MetricsRegistry metrics) {
        this.chatModel = chatModel;
        this.skillTools = skillTools;
        this.todoTools = todoTools;
        this.mcpToolService = mcpToolService;
        this.properties = properties;
        this.metrics = metrics;
    }

    @PostConstruct
    public void init() {
        reload();
    }

    /**
     * Re-parses the XML file and rebuilds the agent pool.
     *
     * @return number of configured agents, or 0 when disabled / missing
     */
    public synchronized int reload() {
        definition = null;
        agentPool = Map.of();
        loadError = null;
        if (!properties.isEnabled()) {
            log.info("Multi-agent graph is disabled (ai.finxscope.multi-agent.enabled=false)");
            return 0;
        }
        Path file = Path.of(properties.getFile()).toAbsolutePath().normalize();
        if (!Files.isRegularFile(file)) {
            loadError = "Multi-agent graph file not found: " + file;
            log.warn(loadError);
            return 0;
        }
        try {
            AgentGraphDefinition parsed = AgentGraphParser.parse(file);
            Map<String, ReactAgent> built = new LinkedHashMap<>();
            for (AgentDef agent : parsed.agents()) {
                built.put(agent.id(), buildAgent(agent));
            }
            this.definition = parsed;
            this.agentPool = Map.copyOf(built);
            log.info("Loaded multi-agent graph '{}' with {} agent(s) and {} node(s) from {}",
                    parsed.id(), parsed.agents().size(), parsed.nodes().size(), file);
            return parsed.agents().size();
        }
        catch (RuntimeException e) {
            loadError = e.getMessage();
            log.warn("Failed to load multi-agent graph from {}: {}", file, e.getMessage());
            return 0;
        }
    }

    public boolean isLoaded() {
        return definition != null;
    }

    public String loadError() {
        return loadError;
    }

    public AgentGraphDefinition definition() {
        return definition;
    }

    /**
     * Runs the configured graph once and returns per-node outputs in execution order.
     */
    public Map<String, Object> run(String input, String threadId) {
        return execute(input, threadId, null);
    }

    /**
     * Runs the configured graph and emits node lifecycle events
     * ({@code graph_node_start} / {@code graph_node_end}) to the sink as they happen.
     */
    public Map<String, Object> runStreaming(String input, String threadId,
                                            Consumer<Map<String, Object>> eventSink) {
        return execute(input, threadId, eventSink);
    }

    private Map<String, Object> execute(String input, String threadId,
                                        Consumer<Map<String, Object>> eventSink) {
        AgentGraphDefinition def = definition;
        if (def == null) {
            throw new IllegalStateException(loadError != null
                    ? loadError
                    : "Multi-agent graph is not loaded (ai.finxscope.multi-agent.enabled=false)");
        }
        String userInput = input == null ? "" : input.trim();
        if (userInput.isEmpty()) {
            throw new IllegalArgumentException("input must not be blank");
        }
        String safeThreadId = threadId != null && threadId.matches("[A-Za-z0-9_-]{1,64}")
                ? threadId
                : "graph-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String runId = "mg-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long start = System.currentTimeMillis();
        List<String> visited = Collections.synchronizedList(new ArrayList<>());

        Map<String, String> outputKeyByNode = new LinkedHashMap<>();
        for (NodeDef node : def.nodes()) {
            outputKeyByNode.put(node.id(), node.outputKey());
        }
        Map<String, String> agentLabels = new LinkedHashMap<>();
        for (AgentDef agent : def.agents()) {
            agentLabels.put(agent.id(),
                    agent.name() == null || agent.name().isBlank() ? agent.id() : agent.name());
        }

        KeyStrategyFactory strategyFactory = () -> {
            Map<String, KeyStrategy> strategies = new LinkedHashMap<>();
            strategies.put(INPUT_KEY, KeyStrategy.REPLACE);
            for (NodeDef node : def.nodes()) {
                strategies.put(node.outputKey(), KeyStrategy.REPLACE);
            }
            return strategies;
        };

        try {
            StateGraph stateGraph = new StateGraph(strategyFactory);
            for (NodeDef node : def.nodes()) {
                ReactAgent agent = agentPool.get(node.agent());
                if (agent == null) {
                    throw new IllegalStateException("Agent not initialized: " + node.agent());
                }
                String nodeThreadId = runId + ":" + node.id();
                stateGraph.addNode(node.id(), AsyncNodeAction.node_async(
                        state -> executeNode(node, agent, state, nodeThreadId, visited,
                                agentLabels, eventSink)));
            }
            for (EdgeDef edge : def.edges()) {
                stateGraph.addEdge(graphRef(edge.from()), graphRef(edge.to()));
            }
            for (BranchDef branch : def.branches()) {
                String sourceOutputKey = outputKeyByNode.get(branch.from());
                Map<String, String> mapping = new LinkedHashMap<>();
                mapping.put(branch.to(), graphRef(branch.to()));
                mapping.put(branch.otherwise(), graphRef(branch.otherwise()));
                stateGraph.addConditionalEdges(graphRef(branch.from()), AsyncEdgeAction.edge_async(state -> {
                    String value = state.value(sourceOutputKey).map(String::valueOf).orElse("");
                    return ConditionEvaluator.matches(branch.condition(), value)
                            ? branch.to()
                            : branch.otherwise();
                }), mapping);
            }
            CompiledGraph compiled = stateGraph.compile(CompileConfig.builder()
                    .recursionLimit(Math.max(8, def.nodes().size() * 3))
                    .build());
            Optional<OverAllState> result = compiled.invoke(
                    Map.of(INPUT_KEY, userInput),
                    RunnableConfig.builder().threadId(safeThreadId + ":" + runId).build());
            Map<String, Object> state = result.map(OverAllState::data).orElse(Map.of());

            Map<String, Object> outputs = new LinkedHashMap<>();
            for (NodeDef node : def.nodes()) {
                Object value = state.get(node.outputKey());
                if (value != null) {
                    outputs.put(node.outputKey(), String.valueOf(value));
                }
            }
            String finalOutput = "";
            if (!visited.isEmpty()) {
                String lastNode = visited.get(visited.size() - 1);
                String lastKey = outputKeyByNode.get(lastNode);
                if (lastKey != null && outputs.get(lastKey) != null) {
                    finalOutput = String.valueOf(outputs.get(lastKey));
                }
            }
            long duration = System.currentTimeMillis() - start;
            metrics.increment("finxscope_multi_agent_runs_total");
            metrics.recordTime("finxscope_multi_agent_run_duration_ms", duration);

            Map<String, Object> response = new LinkedHashMap<>();
            response.put("graphId", def.id());
            response.put("threadId", safeThreadId);
            response.put("runId", runId);
            response.put("visited", List.copyOf(visited));
            response.put("outputs", outputs);
            response.put("finalOutput", finalOutput);
            response.put("durationMs", duration);
            return response;
        }
        catch (IllegalArgumentException e) {
            throw e;
        }
        catch (Exception e) {
            metrics.increment("finxscope_multi_agent_errors_total");
            throw new IllegalStateException("Multi-agent graph execution failed: " + e.getMessage(), e);
        }
    }

    private Map<String, Object> executeNode(NodeDef node,
                                            ReactAgent agent,
                                            OverAllState state,
                                            String agentThreadId,
                                            List<String> visited,
                                            Map<String, String> agentLabels,
                                            Consumer<Map<String, Object>> eventSink) throws Exception {
        String label = agentLabels.getOrDefault(node.agent(), node.agent());
        log.info("Graph node '{}' ({}) started thread={}", node.id(), label, agentThreadId);
        emit(eventSink, nodeEvent("graph_node_start", node, label, null, 0));

        String prompt = buildNodePrompt(node, state);
        long start = System.currentTimeMillis();
        RunnableConfig config = RunnableConfig.builder().threadId(agentThreadId).build();
        AssistantMessage answer = agent.call(prompt, config);
        String text = answer == null || answer.getText() == null ? "" : answer.getText();
        long duration = System.currentTimeMillis() - start;
        visited.add(node.id());
        metrics.increment("finxscope_multi_agent_node_calls_total");
        metrics.recordTime("finxscope_multi_agent_node_duration_ms", duration);
        log.info("Graph node '{}' finished in {} ms ({} chars)", node.id(), duration, text.length());
        emit(eventSink, nodeEvent("graph_node_end", node, label, text, duration));
        return Map.of(node.outputKey(), text);
    }

    private static Map<String, Object> nodeEvent(String type, NodeDef node, String label,
                                                 String text, long durationMs) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", type);
        event.put("node", node.id());
        event.put("agent", node.agent());
        event.put("label", label);
        if (text != null) {
            event.put("preview", text.length() <= 1200 ? text : text.substring(0, 1200) + "…");
        }
        if (durationMs > 0) {
            event.put("durationMs", durationMs);
        }
        return event;
    }

    private static void emit(Consumer<Map<String, Object>> eventSink, Map<String, Object> event) {
        if (eventSink == null) {
            return;
        }
        try {
            eventSink.accept(event);
        }
        catch (Exception e) {
            log.debug("Graph event sink failed: {}", e.getMessage());
        }
    }

    private String buildNodePrompt(NodeDef node, OverAllState state) {
        StringBuilder prompt = new StringBuilder();
        for (String key : node.inputs()) {
            String value = state.value(key).map(String::valueOf).orElse("");
            if (value.isBlank()) {
                continue;
            }
            String label = INPUT_KEY.equals(key) ? "用户问题" : "上游结果（" + key + "）";
            prompt.append("【").append(label).append("】\n").append(value.trim()).append("\n\n");
        }
        prompt.append("请基于以上信息完成你的任务，直接给出结果。");
        return prompt.toString();
    }

    private ReactAgent buildAgent(AgentDef def) {
        Builder builder = ReactAgent.builder()
                .name(def.id())
                .model(chatModel)
                .systemPrompt(def.systemPrompt())
                .saver(new MemorySaver())
                .hooks(ModelCallLimitHook.builder().runLimit(def.maxModelCalls()).build())
                .parallelToolExecution(true)
                .maxParallelTools(4)
                .toolExecutionTimeout(Duration.ofSeconds(30));
        if (def.description() != null && !def.description().isBlank()) {
            builder.description(def.description());
        }
        List<ToolCallback> tools = resolveTools(def.tools());
        if (!tools.isEmpty()) {
            builder.tools(tools);
        }
        return builder.build();
    }

    private List<ToolCallback> resolveTools(List<String> names) {
        if (names == null || names.isEmpty()) {
            return List.of();
        }
        Map<String, ToolCallback> catalog = toolCatalog();
        List<ToolCallback> resolved = new ArrayList<>();
        for (String name : names) {
            ToolCallback callback = catalog.get(name);
            if (callback == null) {
                log.warn("Tool '{}' is not registered in this runtime, skipped for multi-agent node", name);
                continue;
            }
            resolved.add(callback);
        }
        return resolved;
    }

    private Map<String, ToolCallback> toolCatalog() {
        Map<String, ToolCallback> catalog = new LinkedHashMap<>();
        if (skillTools != null) {
            for (ToolCallback callback : ToolCallbacks.from(skillTools)) {
                catalog.putIfAbsent(callback.getToolDefinition().name(), callback);
            }
        }
        if (todoTools != null) {
            for (ToolCallback callback : ToolCallbacks.from(todoTools)) {
                catalog.putIfAbsent(callback.getToolDefinition().name(), callback);
            }
        }
        if (mcpToolService != null) {
            for (ToolCallback callback : mcpToolService.toolCallbacks()) {
                catalog.putIfAbsent(callback.getToolDefinition().name(), callback);
            }
        }
        return catalog;
    }

    private static String graphRef(String ref) {
        if ("START".equals(ref)) {
            return StateGraph.START;
        }
        if ("END".equals(ref)) {
            return StateGraph.END;
        }
        return ref;
    }
}
