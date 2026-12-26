package com.agentstudio.finxscope.graph;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration for the XML-defined multi-agent graph.
 */
@Component
@ConfigurationProperties(prefix = "ai.finxscope.multi-agent")
public class MultiAgentProperties {

    private boolean enabled = true;
    private String file = "./finxscope/agents.xml";

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getFile() {
        return file;
    }

    public void setFile(String file) {
        this.file = file;
    }
}
