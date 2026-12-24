package com.agentstudio.finxscope.gateway;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgUiEventTranslatorTest {

    @Test
    void translatesInternalEventsToAgUiProtocol() {
        AgUiEventTranslator translator = new AgUiEventTranslator("thread-1", "run-1");

        assertThat(translator.translate(Map.of("type", "start", "threadId", "thread-1")).get(0).get("type"))
                .isEqualTo("RUN_STARTED");

        List<Map<String, Object>> deltaEvents = translator.translate(Map.of("type", "delta", "text", "你好"));
        assertThat(deltaEvents).extracting(event -> event.get("type"))
                .containsExactly("TEXT_MESSAGE_START", "TEXT_MESSAGE_CONTENT");
        assertThat(deltaEvents.get(1).get("delta")).isEqualTo("你好");

        List<Map<String, Object>> toolCallEvents = translator.translate(
                Map.of("type", "tool_call", "id", "call-1", "name", "calculator", "arguments", "{}"));
        assertThat(toolCallEvents).extracting(event -> event.get("type"))
                .containsExactly("TOOL_CALL_START", "TOOL_CALL_ARGS");
        assertThat(toolCallEvents.get(0).get("toolCallId")).isEqualTo("call-1");

        List<Map<String, Object>> toolResultEvents = translator.translate(
                Map.of("type", "tool_result", "name", "calculator", "preview", "exitCode: 0"));
        assertThat(toolResultEvents).extracting(event -> event.get("type"))
                .containsExactly("TOOL_CALL_END", "TOOL_CALL_RESULT");
        assertThat(toolResultEvents.get(1).get("toolCallId")).isEqualTo("call-1");

        List<Map<String, Object>> doneEvents = translator.translate(Map.of("type", "done", "durationMs", 12L));
        assertThat(doneEvents).extracting(event -> event.get("type"))
                .containsExactly("TEXT_MESSAGE_END", "RUN_FINISHED");
        assertThat(doneEvents.get(1).get("outcome")).isEqualTo("success");
    }
}
