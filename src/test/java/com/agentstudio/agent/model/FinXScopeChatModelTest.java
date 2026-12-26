package com.agentstudio.agent.model;

import java.util.List;

import com.agentstudio.finxscope.config.FinXScopeProperties;
import com.agentstudio.finxscope.core.TraceContextHolder;
import com.agentstudio.finxscope.observability.MetricsRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import reactor.core.publisher.Flux;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class FinXScopeChatModelTest {

    @Test
    void callInjectsTraceAndUserHeadersFromContext() {
        FakeDelegate delegate = new FakeDelegate();
        MetricsRegistry metrics = new MetricsRegistry(new FinXScopeProperties());
        FinXScopeChatModel model = new FinXScopeChatModel(delegate, metrics);

        TraceContextHolder.bind("trace-123", "session-1", "user-42", "test");
        try {
            ChatResponse response = model.call(new Prompt("hello"));

            assertNotNull(response);
            assertNotNull(delegate.lastPrompt);
            OpenAiChatOptions options = (OpenAiChatOptions) delegate.lastPrompt.getOptions();
            assertEquals("trace-123", options.getHttpHeaders().get(FinXScopeChatModel.HEADER_TRACE_ID));
            assertEquals("user-42", options.getHttpHeaders().get(FinXScopeChatModel.HEADER_USER_ID));
            assertEquals(1, metrics.counter("finxscope_model_calls_total"));
        }
        finally {
            TraceContextHolder.clear();
        }
    }

    @Test
    void streamAlsoDecoratesOptionsEagerly() {
        FakeDelegate delegate = new FakeDelegate();
        MetricsRegistry metrics = new MetricsRegistry(new FinXScopeProperties());
        FinXScopeChatModel model = new FinXScopeChatModel(delegate, metrics);

        TraceContextHolder.bind("trace-stream", "session-2", "user-7", "test");
        Flux<ChatResponse> flux = model.stream(new Prompt("hello"));
        TraceContextHolder.clear();

        List<ChatResponse> responses = flux.collectList().block();
        assertNotNull(responses);
        assertEquals(1, responses.size());
        OpenAiChatOptions options = (OpenAiChatOptions) delegate.lastPrompt.getOptions();
        assertEquals("trace-stream", options.getHttpHeaders().get(FinXScopeChatModel.HEADER_TRACE_ID));
        assertEquals("user-7", options.getHttpHeaders().get(FinXScopeChatModel.HEADER_USER_ID));
    }

    private static final class FakeDelegate implements ChatModel {

        private Prompt lastPrompt;

        @Override
        public ChatResponse call(Prompt prompt) {
            this.lastPrompt = prompt;
            return response();
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            this.lastPrompt = prompt;
            return Flux.just(response());
        }

        @Override
        public ChatOptions getDefaultOptions() {
            return OpenAiChatOptions.builder().build();
        }

        private static ChatResponse response() {
            return new ChatResponse(List.of(new Generation(new AssistantMessage("ok"))));
        }
    }
}
