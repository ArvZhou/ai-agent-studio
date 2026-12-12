package com.agentstudio.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ai.agent")
public class AgentProperties {

    /** Agent name, also used as the graph node name. */
    private String name = "studio-agent";

    /** Hard limit on LLM calls inside a single user request (ReAct loop guard). */
    private int maxModelCalls = 20;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public int getMaxModelCalls() {
        return maxModelCalls;
    }

    public void setMaxModelCalls(int maxModelCalls) {
        this.maxModelCalls = maxModelCalls;
    }
}
