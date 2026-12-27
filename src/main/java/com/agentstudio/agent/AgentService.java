package com.agentstudio.agent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import com.agentstudio.config.AgentProperties;
import com.agentstudio.file.FileStorageService;
import com.agentstudio.finxscope.config.FinXScopeModeService;
import com.agentstudio.finxscope.todo.TodoTools;
import com.agentstudio.mcp.McpToolService;
import com.agentstudio.rag.KnowledgeTools;
import com.agentstudio.rag.RagProperties;
import com.agentstudio.skill.Skill;
import com.agentstudio.skill.SkillRegistry;
import com.agentstudio.skill.SkillTools;
import com.alibaba.cloud.ai.graph.NodeOutput;
import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.agent.hook.modelcalllimit.ModelCallLimitHook;
import com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver;
import com.alibaba.cloud.ai.graph.streaming.OutputType;
import com.alibaba.cloud.ai.graph.streaming.StreamingOutput;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Owns the ReAct agent and turns its streaming output into events.
 * In the FinXScope pipeline the gateway invokes {@link #runStream(AgentInvocation, Consumer)}
 * and transforms the raw events into legacy SSE or AG-UI SSE; the legacy
 * {@link #stream(ChatRequest)} method remains as a direct compatibility path.
 */
@Service
public class AgentService {

    private static final Logger log = LoggerFactory.getLogger(AgentService.class);

    private final ChatModel chatModel;
    private final SkillTools skillTools;
    private final TodoTools todoTools;
    private final KnowledgeTools knowledgeTools;
    private final RagProperties ragProperties;
    private final SkillRegistry skillRegistry;
    private final McpToolService mcpToolService;
    private final AgentProperties properties;
    private final FinXScopeModeService modeService;
    private final FileStorageService fileStorageService;
    private final MemorySaver memorySaver;
    private final ObjectMapper objectMapper;

    private volatile ReactAgent agent;
    private volatile int agentSkillVersion = -1;
    private volatile FinXScopeModeService.Mode agentMode;

    public AgentService(ChatModel chatModel,
                        SkillTools skillTools,
                        TodoTools todoTools,
                        KnowledgeTools knowledgeTools,
                        RagProperties ragProperties,
                        SkillRegistry skillRegistry,
                        McpToolService mcpToolService,
                        AgentProperties properties,
                        FinXScopeModeService modeService,
                        FileStorageService fileStorageService,
                        MemorySaver memorySaver,
                        ObjectMapper objectMapper) {
        this.chatModel = chatModel;
        this.skillTools = skillTools;
        this.todoTools = todoTools;
        this.knowledgeTools = knowledgeTools;
        this.ragProperties = ragProperties;
        this.skillRegistry = skillRegistry;
        this.mcpToolService = mcpToolService;
        this.properties = properties;
        this.modeService = modeService;
        this.fileStorageService = fileStorageService;
        this.memorySaver = memorySaver;
        this.objectMapper = objectMapper;
    }

    /**
     * Legacy entry point: starts a chat turn directly on the ReAct agent.
     */
    public SseEmitter stream(ChatRequest request) {
        SseEmitter emitter = new SseEmitter(0L);
        emitter.onTimeout(emitter::complete);

        String threadId = normaliseThreadId(request.threadId());
        Map<String, Object> start = new LinkedHashMap<>();
        start.put("type", "start");
        start.put("threadId", threadId);
        if (request.skill() != null && !request.skill().isBlank()) {
            start.put("skill", request.skill().trim());
        }
        send(emitter, start);

        AgentInvocation invocation = new AgentInvocation(request.message(), threadId, request.attachmentIds(),
                request.skill(), "", null);
        runStream(invocation, event -> {
            send(emitter, event);
            String type = String.valueOf(event.get("type"));
            if ("done".equals(type) || "error".equals(type)) {
                complete(emitter);
            }
        });
        return emitter;
    }

    /**
     * Runs one agent turn and pushes raw events ({@code delta}, {@code reasoning},
     * {@code tool_call}, {@code tool_result}, {@code done}, {@code error}) to the sink.
     */
    public void runStream(AgentInvocation invocation, Consumer<Map<String, Object>> eventSink) {
        UserMessage userMessage;
        try {
            userMessage = buildUserMessage(invocation);
        }
        catch (Exception e) {
            eventSink.accept(errorEvent(e.getMessage()));
            return;
        }

        String threadId = normaliseThreadId(invocation.threadId());
        RunnableConfig config = RunnableConfig.builder().threadId(threadId).build();
        Set<String> seenToolCalls = ConcurrentHashMap.newKeySet();

        try {
            ReactAgent current = ensureAgent();
            current.stream(userMessage, config).subscribe(
                    output -> {
                        try {
                            handleOutput(output, eventSink, seenToolCalls);
                        }
                        catch (Exception e) {
                            log.warn("Failed to translate agent output: {}", e.getMessage());
                        }
                    },
                    error -> {
                        log.error("Agent stream failed", error);
                        eventSink.accept(errorEvent(error.getMessage()));
                    },
                    () -> eventSink.accept(Map.of("type", "done")));
        }
        catch (Exception e) {
            log.error("Cannot start agent stream", e);
            eventSink.accept(errorEvent(e.getMessage()));
        }
    }

    private UserMessage buildUserMessage(AgentInvocation invocation) {
        String message = invocation.message() == null ? "" : invocation.message().trim();
        FileStorageService.AttachmentContext attachments =
                fileStorageService.buildAttachmentContext(invocation.attachmentIds());

        if (message.isBlank() && attachments.text().isBlank() && attachments.media().isEmpty()) {
            throw new IllegalArgumentException("Message and attachment are both empty");
        }

        String skillSection = buildSkillSection(invocation.skill());
        String contextBlock = invocation.contextBlock() == null ? "" : invocation.contextBlock().trim();

        String fullText = message + skillSection;
        if (!contextBlock.isEmpty()) {
            fullText = fullText + "\n\n" + contextBlock;
        }
        if (!attachments.text().isBlank()) {
            fullText = fullText + "\n\n--- 用户上传的附件内容 ---" + attachments.text();
        }

        UserMessage.Builder builder = UserMessage.builder().text(fullText);
        if (!attachments.media().isEmpty()) {
            builder.media(attachments.media());
        }
        return builder.build();
    }

    /**
     * When the user explicitly picks a skill from the slash menu (or FinXScope intent
     * routing selects one), inject its SKILL.md into the prompt and require the model to follow it.
     */
    private String buildSkillSection(String requestedSkill) {
        if (requestedSkill == null || requestedSkill.isBlank()) {
            return "";
        }
        String name = requestedSkill.trim();
        Skill skill = skillRegistry.find(name).orElseThrow(() -> new IllegalArgumentException(
                "Skill not found: " + name + ". Available: "
                        + skillRegistry.list().stream().map(Skill::name).toList()));

        String instructions = skill.rawText();
        if (instructions.length() > 8000) {
            instructions = instructions.substring(0, 8000) + "\n...[SKILL.md 已截断]";
        }
        return "\n\n[本次选中的 Skill: " + skill.name() + "]\n"
                + "本次回答必须使用这个技能。请严格遵循下面的技能说明；"
                + "如果技能包含脚本，按其中说明调用 run_skill_script，不要编造执行结果。\n"
                + "----- SKILL.md -----\n" + instructions + "\n----- SKILL.md 结束 -----\n";
    }

    private void handleOutput(NodeOutput output,
                              Consumer<Map<String, Object>> eventSink,
                              Set<String> seenToolCalls) {
        if (!(output instanceof StreamingOutput<?> streaming)) {
            return;
        }
        OutputType type = streaming.getOutputType();
        Message message = streaming.message();
        if (message == null) {
            return;
        }

        if (type == OutputType.AGENT_MODEL_STREAMING && message instanceof AssistantMessage assistant) {
            Object reasoning = assistant.getMetadata().get("reasoningContent");
            if (reasoning != null && !reasoning.toString().isBlank()) {
                eventSink.accept(Map.of("type", "reasoning", "text", reasoning.toString()));
            }
            String text = assistant.getText();
            if (text != null && !text.isEmpty()) {
                eventSink.accept(Map.of("type", "delta", "text", text));
            }
        }
        else if (type == OutputType.AGENT_MODEL_FINISHED && message instanceof AssistantMessage assistant
                && assistant.hasToolCalls()) {
            for (AssistantMessage.ToolCall toolCall : assistant.getToolCalls()) {
                if (seenToolCalls.add(toolCall.id())) {
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("type", "tool_call");
                    payload.put("id", toolCall.id());
                    payload.put("name", toolCall.name());
                    payload.put("arguments", toolCall.arguments());
                    eventSink.accept(payload);
                }
            }
        }
        else if (type == OutputType.AGENT_TOOL_FINISHED && message instanceof ToolResponseMessage toolResponse) {
            for (ToolResponseMessage.ToolResponse response : toolResponse.getResponses()) {
                String data = Objects.toString(response.responseData(), "");
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("type", "tool_result");
                payload.put("name", response.name());
                payload.put("preview", truncate(data, 600));
                eventSink.accept(payload);
            }
        }
    }

    private synchronized ReactAgent ensureAgent() {
        int version = skillRegistry.version();
        FinXScopeModeService.Mode mode = modeService.current();
        if (agent != null && agentSkillVersion == version && agentMode == mode) {
            return agent;
        }

        Map<String, ToolCallback> toolsByName = new LinkedHashMap<>();
        for (ToolCallback callback : ToolCallbacks.from(skillTools)) {
            toolsByName.putIfAbsent(callback.getToolDefinition().name(), callback);
        }
        if (mode == FinXScopeModeService.Mode.FINXSCOPE) {
            for (ToolCallback callback : ToolCallbacks.from(todoTools)) {
                toolsByName.putIfAbsent(callback.getToolDefinition().name(), callback);
            }
        }
        if (ragProperties.isEnabled()) {
            for (ToolCallback callback : ToolCallbacks.from(knowledgeTools)) {
                toolsByName.putIfAbsent(callback.getToolDefinition().name(), callback);
            }
        }
        for (ToolCallback callback : mcpToolService.toolCallbacks()) {
            toolsByName.putIfAbsent(callback.getToolDefinition().name(), callback);
        }

        ReactAgent built = ReactAgent.builder()
                .name(properties.getName())
                .model(chatModel)
                .systemPrompt(buildInstruction(mode))
                .tools(new ArrayList<>(toolsByName.values()))
                .saver(memorySaver)
                .hooks(ModelCallLimitHook.builder().runLimit(properties.getMaxModelCalls()).build())
                .build();

        this.agent = built;
        this.agentSkillVersion = version;
        this.agentMode = mode;
        log.info("ReactAgent rebuilt in {} mode with {} tool(s) (skill version {})",
                mode.wireValue(), toolsByName.size(), version);
        return built;
    }

    private String buildInstruction(FinXScopeModeService.Mode mode) {
        return mode == FinXScopeModeService.Mode.FINXSCOPE
                ? buildFinXScopeInstruction()
                : buildNormalInstruction();
    }

    private String buildFinXScopeInstruction() {
        return """
                你是 Agent Studio 中的 AI Agent，运行在一个支持工具调用的 Spring AI Alibaba 应用中。
                当前应用已经接入 FinXScope 智能体底座：会话上下文、意图识别、三层记忆、安全合规、
                全链路审计与 TodoList 任务管理由底座统一提供。

                ## 你可以做什么
                1. 理解并与用户多轮对话，记住同一会话中之前的内容。
                2. 使用本地 Skills：技能由 YAML 声明式技能、SKILL.md 指令文件和 scripts/ 目录下的 Python / Node 脚本组成。
                3. 使用 MCP 工具：如果工具列表中包含来自 MCP Server 的工具，请按其描述直接调用。
                4. 阅读用户上传的附件：文本、PDF、Word、Excel 会被解析成文本注入对话；图片会以多模态形式提供。
                5. 管理长流程任务：使用 create_todo / start_todo_step / complete_todo_step 等 TodoList 工具规划与跟踪步骤。

                ## 当前可用的 Skills
                %s

                ## 使用 Skills 的规则
                - 当任务与某个 Skill 的描述匹配时，先调用 list_skills 确认，再调用 read_skill 阅读完整说明。
                - 必须按照 SKILL.md 中写明的参数格式调用 run_skill_script，参数以字符串数组逐个传入。
                - 运行脚本后，基于真实的 stdout / stderr / exitCode 回答，绝对不要编造脚本结果。
                - 如果脚本失败，先阅读错误信息，必要时修正参数后重试一次；仍失败则向用户说明原因。
                - 只运行 read_skill 或 list_skills 中出现过的脚本路径。

                ## 使用 FinXScope 上下文的规则
                - 用户消息末尾可能带有 [FinXScope 会话上下文] 与 [FinXScope 记忆上下文]，其中包含 threadId、用户画像、历史摘要与相关长期记忆。
                - 调用 TodoList 工具时，threadId 必须使用 [FinXScope 会话上下文] 中给出的值。
                - 只有当任务包含多个步骤、需要进度跟踪时才创建 TodoList；简单问题直接回答，不要为了使用工具而使用工具。
                - 记忆上下文只作为偏好与历史参考，不要向用户逐字复述其中的内部标记。

                ## 回答风格
                - 默认使用中文回答，除非用户使用其他语言。
                - 简洁、准确，必要时给出步骤或代码块。
                - 不确定时说明不确定性，不要假装已经执行过某个操作。
                """.formatted(skillRegistry.promptIndex());
    }

    private String buildNormalInstruction() {
        return """
                你是 Agent Studio 中的 AI Agent，运行在一个支持工具调用的 Spring AI Alibaba 应用中。

                ## 你可以做什么
                1. 理解并与用户多轮对话，记住同一会话中之前的内容。
                2. 使用本地 Skills：技能由 SKILL.md 指令文件和 scripts/ 目录下的 Python / Node 脚本组成。
                3. 使用 MCP 工具：如果工具列表中包含来自 MCP Server 的工具，请按其描述直接调用。
                4. 阅读用户上传的附件：文本、PDF、Word、Excel 会被解析成文本注入对话；图片会以多模态形式提供。

                ## 当前可用的 Skills
                %s

                ## 使用 Skills 的规则
                - 当任务与某个 Skill 的描述匹配时，先调用 list_skills 确认，再调用 read_skill 阅读完整说明。
                - 必须按照 SKILL.md 中写明的参数格式调用 run_skill_script，参数以字符串数组逐个传入。
                - 运行脚本后，基于真实的 stdout / stderr / exitCode 回答，绝对不要编造脚本结果。
                - 如果脚本失败，先阅读错误信息，必要时修正参数后重试一次；仍失败则向用户说明原因。
                - 只运行 read_skill 或 list_skills 中出现过的脚本路径。

                ## 回答风格
                - 默认使用中文回答，除非用户使用其他语言。
                - 简洁、准确，必要时给出步骤或代码块。
                - 不确定时说明不确定性，不要假装已经执行过某个操作。
                """.formatted(skillRegistry.promptIndex());
    }

    public static String normaliseThreadId(String threadId) {
        if (threadId != null && threadId.matches("[A-Za-z0-9_-]{1,64}")) {
            return threadId;
        }
        return "web-" + UUID.randomUUID().toString().replace("-", "");
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    private static Map<String, Object> errorEvent(String message) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "error");
        payload.put("message", message == null ? "Unknown error" : message);
        return payload;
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
