package com.agentstudio.mcp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Collects tools exposed by all configured MCP servers (stdio / SSE / streamable HTTP).
 * When no MCP server is configured the list is simply empty.
 */
@Service
public class McpToolService {

    private static final Logger log = LoggerFactory.getLogger(McpToolService.class);

    private final ObjectProvider<ToolCallbackProvider> providers;

    public McpToolService(ObjectProvider<ToolCallbackProvider> providers) {
        this.providers = providers;
    }

    public List<ToolCallback> toolCallbacks() {
        Map<String, ToolCallback> byName = new LinkedHashMap<>();
        providers.orderedStream().forEach(provider -> {
            try {
                for (ToolCallback callback : provider.getToolCallbacks()) {
                    byName.putIfAbsent(callback.getToolDefinition().name(), callback);
                }
            }
            catch (Exception e) {
                log.warn("Cannot read tools from an MCP server: {}", e.getMessage());
            }
        });
        return new ArrayList<>(byName.values());
    }

    public List<McpToolInfo> listTools() {
        return toolCallbacks().stream()
                .map(callback -> new McpToolInfo(
                        callback.getToolDefinition().name(),
                        callback.getToolDefinition().description()))
                .toList();
    }

    public record McpToolInfo(String name, String description) {
    }
}
