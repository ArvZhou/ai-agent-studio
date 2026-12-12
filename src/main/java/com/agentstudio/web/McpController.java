package com.agentstudio.web;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.agentstudio.mcp.McpToolService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/mcp")
public class McpController {

    private final McpToolService mcpToolService;
    private final boolean enabled;

    public McpController(McpToolService mcpToolService,
                         @Value("${spring.ai.mcp.client.enabled:false}") boolean enabled) {
        this.mcpToolService = mcpToolService;
        this.enabled = enabled;
    }

    @GetMapping("/tools")
    public Map<String, Object> tools() {
        List<McpToolService.McpToolInfo> tools = mcpToolService.listTools();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("enabled", enabled);
        payload.put("tools", tools);
        if (!enabled) {
            payload.put("hint", "MCP client is disabled. Set MCP_ENABLED=true or use the mcp-demo profile.");
        }
        else if (tools.isEmpty()) {
            payload.put("hint", "MCP client is enabled but no tool is available. Check your MCP server configuration.");
        }
        return payload;
    }
}
