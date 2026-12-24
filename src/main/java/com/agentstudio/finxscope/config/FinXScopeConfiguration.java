package com.agentstudio.finxscope.config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class FinXScopeConfiguration {

    /**
     * Dedicated daemon executor for asynchronous memory writes (LTM + user profile).
     * Keeps the chat response path free from memory persistence latency.
     */
    @Bean(name = "finXScopeMemoryExecutor", destroyMethod = "shutdown")
    public ExecutorService finXScopeMemoryExecutor() {
        AtomicInteger counter = new AtomicInteger();
        return Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "finxscope-memory-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }
}
