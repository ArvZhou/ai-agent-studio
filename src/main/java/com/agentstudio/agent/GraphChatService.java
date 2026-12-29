package com.agentstudio.agent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.annotation.PreDestroy;

import com.agentstudio.file.FileStorageService;
import com.agentstudio.finxscope.graph.AgentGraphDefinition;
import com.agentstudio.finxscope.graph.AgentGraphDefinition.AgentDef;
import com.agentstudio.finxscope.graph.AgentGraphDefinition.BranchDef;
import com.agentstudio.finxscope.graph.AgentGraphDefinition.EdgeDef;
import com.agentstudio.finxscope.graph.AgentGraphDefinition.NodeDef;
import com.agentstudio.finxscope.graph.MultiAgentGraphService;
import com.agentstudio.skill.Skill;
import com.agentstudio.skill.SkillRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Normal-mode "multi-node graph" chat flow.
 *
 * <p>Runs the XML-configured graph ({@code finxscope/agents.xml} → Spring AI Alibaba
 * StateGraph, each node wraps a ReactAgent) and streams node lifecycle events to the
 * page ({@code graph_start}, {@code graph_node_start}, {@code graph_node_end},
 * {@code graph_done}) followed by the final {@code delta} and {@code done}.</p>
 */
@Service
public class GraphChatService {

    private static final Logger log = LoggerFactory.getLogger(GraphChatService.class);
    private static final int MAX_SKILL_TEXT_CHARS = 8000;
    private static final long HEARTBEAT_SECONDS = 10L;

    private final MultiAgentGraphService graphService;
    private final FileStorageService fileStorageService;
    private final SkillRegistry skillRegistry;
    private final ObjectMapper objectMapper;
    private final ExecutorService graphExecutor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "graph-chat");
        thread.setDaemon(true);
        return thread;
    });
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "graph-chat-timer");
        thread.setDaemon(true);
        return thread;
    });

    @Value("${ai.agent.graph.timeout-seconds:180}")
    private long timeoutSeconds = 180L;

    public GraphChatService(MultiAgentGraphService graphService,
                            FileStorageService fileStorageService,
                            SkillRegistry skillRegistry,
                            ObjectMapper objectMapper) {
        this.graphService = graphService;
        this.fileStorageService = fileStorageService;
        this.skillRegistry = skillRegistry;
        this.objectMapper = objectMapper;
    }

    public boolean isAvailable() {
        return graphService.isLoaded();
    }

    @PreDestroy
    public void shutdown() {
        graphExecutor.shutdownNow();
        scheduler.shutdownNow();
    }

    public SseEmitter stream(ChatRequest request) {
        long timeout = Math.max(10L, timeoutSeconds);
        long timeoutMs = timeout * 1000L;
        SseEmitter emitter = new SseEmitter(0L);
        AtomicBoolean finished = new AtomicBoolean(false);
        ScheduledFuture<?> heartbeat = scheduler.scheduleAtFixedRate(() -> {
            if (finished.get()) {
                return;
            }
            try {
                synchronized (emitter) {
                    emitter.send(SseEmitter.event().comment("keep-alive"));
                }
            }
            catch (Exception ignored) {
                // client disconnected; the graph task will stop reporting to this emitter
            }
        }, HEARTBEAT_SECONDS, HEARTBEAT_SECONDS, TimeUnit.SECONDS);
        ScheduledFuture<?> watchdog = scheduler.schedule(() -> {
            if (finished.compareAndSet(false, true)) {
                log.warn("Graph chat timed out after {}s threadId={}",
                        timeout, AgentService.normaliseThreadId(request.threadId()));
                sendError(emitter, "多节点 Graph 执行超时（" + timeout + " 秒），请检查模型服务或稍后重试");
                complete(emitter);
            }
        }, timeoutMs, TimeUnit.MILLISECONDS);
        Runnable cleanup = () -> {
            heartbeat.cancel(false);
            watchdog.cancel(false);
        };
        emitter.onCompletion(() -> {
            finished.set(true);
            cleanup.run();
        });
        emitter.onError(error -> {
            finished.set(true);
            cleanup.run();
        });
        emitter.onTimeout(() -> {
            if (finished.compareAndSet(false, true)) {
                cleanup.run();
                sendError(emitter, "多节点 Graph 执行超时（" + timeout + " 秒），请检查模型服务或稍后重试");
                complete(emitter);
            }
        });

        String threadId = AgentService.normaliseThreadId(request.threadId());
        Map<String, Object> start = new LinkedHashMap<>();
        start.put("type", "start");
        start.put("threadId", threadId);
        start.put("engine", "graph");
        start.put("agentForm", "graph");
        AgentGraphDefinition def = graphService.definition();
        if (def != null) {
            start.put("graphId", def.id());
            start.put("graphName", def.name());
        }
        if (request.skill() != null && !request.skill().isBlank()) {
            start.put("skill", request.skill().trim());
        }
        send(emitter, start);

        if (!graphService.isLoaded() || def == null) {
            finished.set(true);
            cleanup.run();
            sendError(emitter, graphService.loadError() != null
                    ? graphService.loadError()
                    : "Multi-agent graph is not loaded");
            return emitter;
        }

        String input;
        try {
            input = buildInput(request);
        }
        catch (Exception e) {
            finished.set(true);
            cleanup.run();
            sendError(emitter, e.getMessage());
            return emitter;
        }

        send(emitter, graphStartEvent(def));
        log.info("Graph chat started threadId={} graph={} timeout={}s", threadId, def.id(), timeout);

        // Run the synchronous graph on a dedicated worker so node events flush as they finish.
        graphExecutor.execute(() -> {
            try {
                Map<String, Object> result = graphService.runStreaming(input, threadId, event -> {
                    if (finished.get()) {
                        return;
                    }
                    send(emitter, event);
                });
                if (finished.get()) {
                    return;
                }

                Map<String, Object> graphDone = new LinkedHashMap<>();
                graphDone.put("type", "graph_done");
                graphDone.put("graphId", def.id());
                graphDone.put("visited", result.get("visited"));
                graphDone.put("durationMs", result.get("durationMs"));
                send(emitter, graphDone);

                String finalOutput = String.valueOf(result.getOrDefault("finalOutput", ""));
                if (!finalOutput.isBlank()) {
                    Map<String, Object> delta = new LinkedHashMap<>();
                    delta.put("type", "delta");
                    delta.put("text", finalOutput);
                    send(emitter, delta);
                }
                send(emitter, Map.of("type", "done"));
                log.info("Graph chat finished threadId={} visited={} durationMs={}",
                        threadId, result.get("visited"), result.get("durationMs"));
                finished.set(true);
                cleanup.run();
                complete(emitter);
            }
            catch (Throwable e) {
                log.error("Multi-agent graph execution failed threadId={}", threadId, e);
                if (finished.compareAndSet(false, true)) {
                    cleanup.run();
                    sendError(emitter, e.getMessage() == null
                            ? "多节点 Graph 执行失败" : "多节点 Graph 执行失败：" + e.getMessage());
                }
            }
        });
        return emitter;
    }

    private String buildInput(ChatRequest request) {
        String message = request.message() == null ? "" : request.message().trim();
        FileStorageService.AttachmentContext attachments =
                fileStorageService.buildAttachmentContext(request.attachmentIds());

        if (message.isBlank() && attachments.text().isBlank() && attachments.media().isEmpty()) {
            throw new IllegalArgumentException("Message and attachment are both empty");
        }

        String text = message + buildSkillSection(request.skill());
        if (!attachments.text().isBlank()) {
            text = text + "\n\n--- 用户上传的附件内容 ---" + attachments.text();
        }
        if (!attachments.media().isEmpty()) {
            text = text + "\n\n[提示] 本次上传了 " + attachments.media().size()
                    + " 张图片；多节点 Graph 模式当前仅支持文本输入，图片内容未传入。";
        }
        return text;
    }

    private String buildSkillSection(String requestedSkill) {
        if (requestedSkill == null || requestedSkill.isBlank()) {
            return "";
        }
        String name = requestedSkill.trim();
        Skill skill = skillRegistry.find(name).orElseThrow(() -> new IllegalArgumentException(
                "Skill not found: " + name + ". Available: "
                        + skillRegistry.list().stream().map(Skill::name).toList()));
        String instructions = skill.rawText();
        if (instructions.length() > MAX_SKILL_TEXT_CHARS) {
            instructions = instructions.substring(0, MAX_SKILL_TEXT_CHARS) + "\n...[SKILL.md 已截断]";
        }
        return "\n\n[本次选中的 Skill: " + skill.name() + "]\n"
                + "请参考下面的 SKILL.md 说明完成任务：\n"
                + "----- SKILL.md -----\n" + instructions + "\n----- SKILL.md 结束 -----\n";
    }

    private Map<String, Object> graphStartEvent(AgentGraphDefinition def) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "graph_start");
        event.put("graphId", def.id());
        event.put("graphName", def.name());
        event.put("description", def.description());

        Map<String, String> labels = new LinkedHashMap<>();
        for (AgentDef agent : def.agents()) {
            labels.put(agent.id(),
                    agent.name() == null || agent.name().isBlank() ? agent.id() : agent.name());
        }
        List<Map<String, Object>> nodes = new ArrayList<>();
        for (NodeDef node : def.nodes()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", node.id());
            item.put("agent", node.agent());
            item.put("label", labels.getOrDefault(node.agent(), node.agent()));
            item.put("inputs", node.inputs());
            item.put("output", node.outputKey());
            nodes.add(item);
        }
        event.put("nodes", nodes);

        List<Map<String, Object>> edges = new ArrayList<>();
        for (EdgeDef edge : def.edges()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("from", edge.from());
            item.put("to", edge.to());
            edges.add(item);
        }
        for (BranchDef branch : def.branches()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("from", branch.from());
            item.put("condition", branch.condition());
            item.put("to", branch.to());
            item.put("otherwise", branch.otherwise());
            item.put("branch", true);
            edges.add(item);
        }
        event.put("edges", edges);
        return event;
    }

    private void sendError(SseEmitter emitter, String message) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "error");
        payload.put("message", message == null ? "Unknown error" : message);
        send(emitter, payload);
        complete(emitter);
    }

    private void send(SseEmitter emitter, Map<String, Object> payload) {
        try {
            String json = objectMapper.writeValueAsString(payload);
            synchronized (emitter) {
                emitter.send(SseEmitter.event()
                        .name("message")
                        .data(json, MediaType.APPLICATION_JSON));
            }
        }
        catch (Exception e) {
            log.debug("SSE send failed (client disconnected?): {}", e.getMessage());
        }
    }

    private void complete(SseEmitter emitter) {
        try {
            synchronized (emitter) {
                emitter.complete();
            }
        }
        catch (Exception ignored) {
            // already completed
        }
    }
}
