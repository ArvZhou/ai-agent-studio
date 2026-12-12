package com.agentstudio.config;

import com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AgentConfig {

    /**
     * Shared in-memory conversation store. A single instance survives agent rebuilds
     * (for example after a skill reload), so conversations keep their history.
     */
    @Bean
    public MemorySaver conversationMemorySaver() {
        return new MemorySaver();
    }
}
