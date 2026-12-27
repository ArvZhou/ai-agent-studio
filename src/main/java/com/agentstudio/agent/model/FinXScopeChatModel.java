package com.agentstudio.agent.model;

import java.util.LinkedHashMap;
import java.util.Map;

import com.agentstudio.finxscope.core.TraceContext;
import com.agentstudio.finxscope.core.TraceContextHolder;
import com.agentstudio.finxscope.observability.MetricsRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import reactor.core.publisher.Flux;

/**
 * Thin ChatModel decorator around the auto-configured OpenAI-compatible model.
 *
 * <p>Protocol details (SSE parsing, tool-call chunk merging, multi-modal media,
 * reasoningContent passthrough) stay in the delegate. This layer only adds
 * request-scoped context headers and basic call / token metrics, so replacing
 * the underlying provider does not require touching the agent code.</p>
 */
public class FinXScopeChatModel implements ChatModel {

    private static final Logger log = LoggerFactory.getLogger(FinXScopeChatModel.class);
    static final String HEADER_TRACE_ID = "X-Trace-Id";
    static final String HEADER_USER_ID = "X-User-Id";

    private final ChatModel delegate;
    private final MetricsRegistry metrics;

    public FinXScopeChatModel(ChatModel delegate, MetricsRegistry metrics) {
        this.delegate = delegate;
        this.metrics = metrics;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        Prompt decorated = withRequestHeaders(prompt);
        metrics.increment("finxscope_model_calls_total");
        long start = System.currentTimeMillis();
        try {
            ChatResponse response = delegate.call(decorated);
            recordUsage(response);
            return response;
        }
        catch (RuntimeException e) {
            metrics.increment("finxscope_model_errors_total");
            log.warn("Model call failed: {}", e.getMessage());
            throw e;
        }
        finally {
            metrics.recordTime("finxscope_model_duration_ms", System.currentTimeMillis() - start);
        }
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        // Resolve thread-local context eagerly: after subscription the call may run on another thread.
        Prompt decorated = withRequestHeaders(prompt);
        metrics.increment("finxscope_model_calls_total");
        long start = System.currentTimeMillis();
        return delegate.stream(decorated)
                .doOnNext(this::recordUsage)
                .doOnError(error -> metrics.increment("finxscope_model_errors_total"))
                .doFinally(signal -> metrics.recordTime("finxscope_model_duration_ms", System.currentTimeMillis() - start));
    }

    @Override
    public ChatOptions getDefaultOptions() {
        return delegate.getDefaultOptions();
    }

    /**
     * Copies the request options and attaches trace / user headers. Only the
     * OpenAI-compatible options carry HTTP headers; other option types are
     * passed through unchanged.
     */
    private Prompt withRequestHeaders(Prompt prompt) {
        ChatOptions existing = prompt.getOptions();
        ChatOptions base = existing != null ? existing : delegate.getDefaultOptions();
        if (!(base instanceof OpenAiChatOptions options)) {
            return prompt;
        }
        OpenAiChatOptions copy = options.copy();
        Map<String, String> headers = new LinkedHashMap<>();
        if (copy.getHttpHeaders() != null) {
            headers.putAll(copy.getHttpHeaders());
        }
        TraceContext context = TraceContextHolder.current();
        headers.put(HEADER_TRACE_ID, context == null ? TraceContextHolder.newTraceId() : context.traceId());
        // 以服务端上下文为准，避免调用方伪造身份头。
        headers.put(HEADER_USER_ID, context == null ? "demo-user" : context.userId());
        copy.setHttpHeaders(headers);
        return new Prompt(prompt.getInstructions(), copy);
    }

    private void recordUsage(ChatResponse response) {
        if (response == null || response.getMetadata() == null) {
            return;
        }
        Usage usage = response.getMetadata().getUsage();
        if (usage == null) {
            return;
        }
        Integer promptTokens = usage.getPromptTokens();
        Integer completionTokens = usage.getCompletionTokens();
        if (promptTokens != null && promptTokens > 0) {
            metrics.increment("finxscope_model_prompt_tokens_total", promptTokens);
        }
        if (completionTokens != null && completionTokens > 0) {
            metrics.increment("finxscope_model_completion_tokens_total", completionTokens);
        }
    }
}
