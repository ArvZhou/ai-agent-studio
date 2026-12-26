package com.agentstudio.finxscope.graph;

import java.util.List;

/**
 * Parsed multi-agent graph definition. Agents describe roles and prompts,
 * nodes place agents on the graph, edges wire the flow and branches add a
 * condition on a node's output.
 */
public record AgentGraphDefinition(
        String id,
        String name,
        String description,
        List<AgentDef> agents,
        List<NodeDef> nodes,
        List<EdgeDef> edges,
        List<BranchDef> branches) {

    public record AgentDef(String id,
                           String name,
                           String description,
                           String systemPrompt,
                           List<String> tools,
                           int maxModelCalls) {
    }

    public record NodeDef(String id,
                          String agent,
                          List<String> inputs,
                          String outputKey) {
    }

    public record EdgeDef(String from, String to) {
    }

    public record BranchDef(String from, String condition, String to, String otherwise) {
    }
}
