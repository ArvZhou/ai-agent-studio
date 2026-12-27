package com.agentstudio.config;

import com.agentstudio.agent.model.FinXScopeChatModel;
import com.agentstudio.finxscope.observability.MetricsRegistry;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Wraps the auto-configured OpenAI-compatible ChatModel with the FinXScope
 * decorator. The delegate bean keeps the provider-specific behavior; this
 * configuration only adds tracing headers and metrics around it.
 */
@Configuration
public class ChatModelConfig {

    @Bean
    @Primary
    public ChatModel finXScopeChatModel(@Qualifier("openAiChatModel") ChatModel openAiChatModel,
                                        MetricsRegistry metrics) {
        return new FinXScopeChatModel(openAiChatModel, metrics);
    }
}
