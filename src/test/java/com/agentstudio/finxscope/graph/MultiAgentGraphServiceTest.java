package com.agentstudio.finxscope.graph;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.agentstudio.finxscope.config.FinXScopeProperties;
import com.agentstudio.finxscope.observability.MetricsRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import reactor.core.publisher.Flux;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MultiAgentGraphServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void sampleXmlParsesAndValidates() {
        AgentGraphDefinition definition = AgentGraphParser.parse(Path.of("finxscope/agents.xml"));
        assertEquals("research-review", definition.id());
        assertEquals(4, definition.agents().size());
        assertEquals(4, definition.nodes().size());
        assertEquals(1, definition.branches().size());
        assertEquals("compliance", definition.branches().get(0).to());
    }

    @Test
    void rejectsUnknownAgentReference() {
        String xml = xml().replace("agent=\"researcher\"", "agent=\"ghost\"");
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> AgentGraphParser.parse(xml));
        assertTrue(error.getMessage().contains("unknown agent"));
    }

    @Test
    void rejectsUnsupportedCondition() {
        String xml = xml().replace("condition=\"contains:风险\"", "condition=\"regex:.*\"");
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> AgentGraphParser.parse(xml));
        assertTrue(error.getMessage().contains("Unsupported branch condition"));
    }

    @Test
    void branchGoesThroughComplianceWhenAnalysisContainsRisk() throws Exception {
        MultiAgentGraphService service = service(true);
        try {
            Map<String, Object> result = service.run("分析一下新能源板块", "thread-risk");

            assertEquals(List.of("research", "analysis", "compliance", "summary"), result.get("visited"));
            assertEquals("最终答复", result.get("finalOutput"));
            @SuppressWarnings("unchecked")
            Map<String, Object> outputs = (Map<String, Object>) result.get("outputs");
            assertTrue(outputs.get("analysis").toString().contains("风险"));
            assertTrue(outputs.containsKey("compliance"));
        }
        finally {
            service.reload(); // close resources if any
        }
    }

    @Test
    void branchSkipsComplianceWhenAnalysisHasNoRisk() throws Exception {
        MultiAgentGraphService service = service(false);
        Map<String, Object> result = service.run("简单介绍一下基金定投", "thread-safe");

        assertEquals(List.of("research", "analysis", "summary"), result.get("visited"));
        @SuppressWarnings("unchecked")
        Map<String, Object> outputs = (Map<String, Object>) result.get("outputs");
        assertFalse(outputs.containsKey("compliance"));
        assertEquals("最终答复", result.get("finalOutput"));
    }

    private MultiAgentGraphService service(boolean analysisContainsRisk) throws Exception {
        Path file = tempDir.resolve("agents-" + analysisContainsRisk + ".xml");
        Files.writeString(file, xml());
        MultiAgentProperties properties = new MultiAgentProperties();
        properties.setEnabled(true);
        properties.setFile(file.toString());
        MultiAgentGraphService service = new MultiAgentGraphService(
                new FakeChatModel(analysisContainsRisk), null, null, null,
                properties, new MetricsRegistry(new FinXScopeProperties()));
        assertEquals(4, service.reload());
        assertTrue(service.isLoaded());
        return service;
    }

    private static String xml() {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <agent-graph id="test-graph" name="测试图">
                  <agents>
                    <agent id="researcher" name="调研助手">
                      <system-prompt>你是调研助手。</system-prompt>
                    </agent>
                    <agent id="analyst" name="分析助手">
                      <system-prompt>你是分析助手。</system-prompt>
                    </agent>
                    <agent id="compliance" name="合规审核助手">
                      <system-prompt>你是合规审核助手。</system-prompt>
                    </agent>
                    <agent id="writer" name="汇总助手">
                      <system-prompt>你是汇总助手。</system-prompt>
                    </agent>
                  </agents>
                  <graph>
                    <node id="research" agent="researcher" output="research" input="input"/>
                    <node id="analysis" agent="analyst" output="analysis" input="input,research"/>
                    <node id="compliance" agent="compliance" output="compliance" input="analysis"/>
                    <node id="summary" agent="writer" output="summary" input="input,research,analysis,compliance"/>
                    <edge from="START" to="research"/>
                    <edge from="research" to="analysis"/>
                    <branch from="analysis" condition="contains:风险" to="compliance" otherwise="summary"/>
                    <edge from="compliance" to="summary"/>
                    <edge from="summary" to="END"/>
                  </graph>
                </agent-graph>
                """;
    }

    private static final class FakeChatModel implements ChatModel {

        private final boolean analysisContainsRisk;

        private FakeChatModel(boolean analysisContainsRisk) {
            this.analysisContainsRisk = analysisContainsRisk;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            String instructions = prompt.getInstructions().toString();
            String reply;
            if (instructions.contains("你是调研助手")) {
                reply = "调研要点：关注板块近期波动。";
            }
            else if (instructions.contains("你是分析助手")) {
                reply = analysisContainsRisk
                        ? "分析结论：存在风险，需要关注波动。"
                        : "分析结论：信息完整，暂无明显异常。";
            }
            else if (instructions.contains("你是合规审核助手")) {
                reply = "合规审核：需修改，补充风险提示。";
            }
            else if (instructions.contains("你是汇总助手")) {
                reply = "最终答复";
            }
            else {
                reply = "unknown";
            }
            return new ChatResponse(List.of(new Generation(new AssistantMessage(reply))));
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.just(call(prompt));
        }

        @Override
        public ChatOptions getDefaultOptions() {
            return OpenAiChatOptions.builder().build();
        }
    }
}
