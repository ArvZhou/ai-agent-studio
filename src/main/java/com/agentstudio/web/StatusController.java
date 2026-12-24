package com.agentstudio.web;

import java.util.LinkedHashMap;
import java.util.Map;

import com.agentstudio.file.FileStorageService;
import com.agentstudio.finxscope.config.FinXScopeModeService;
import com.agentstudio.mcp.McpToolService;
import com.agentstudio.skill.SkillRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class StatusController {

    private final SkillRegistry skillRegistry;
    private final McpToolService mcpToolService;
    private final FileStorageService fileStorageService;
    private final String model;
    private final String baseUrl;
    private final String apiKey;
    private final boolean mcpEnabled;
    private final FinXScopeModeService finXScopeModeService;

    public StatusController(SkillRegistry skillRegistry,
                            McpToolService mcpToolService,
                            FileStorageService fileStorageService,
                            FinXScopeModeService finXScopeModeService,
                            @Value("${spring.ai.openai.chat.options.model:unknown}") String model,
                            @Value("${spring.ai.openai.base-url:}") String baseUrl,
                            @Value("${spring.ai.openai.api-key:}") String apiKey,
                            @Value("${spring.ai.mcp.client.enabled:false}") boolean mcpEnabled) {
        this.skillRegistry = skillRegistry;
        this.mcpToolService = mcpToolService;
        this.fileStorageService = fileStorageService;
        this.finXScopeModeService = finXScopeModeService;
        this.model = model;
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.mcpEnabled = mcpEnabled;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", model);
        payload.put("baseUrl", baseUrl);
        payload.put("apiKey", mask(apiKey));
        payload.put("apiKeyLength", apiKey == null ? 0 : apiKey.trim().length());
        payload.put("apiKeyLooksPlaceholder", looksLikePlaceholder(apiKey));
        payload.put("skills", skillRegistry.list().size());
        payload.put("mcpEnabled", mcpEnabled);
        payload.put("mcpTools", mcpToolService.listTools().size());
        payload.put("files", fileStorageService.list().size());
        payload.put("mode", finXScopeModeService.current().wireValue());
        payload.put("finxscope", finXScopeModeService.isFinXScope() ? "local-foundation" : "disabled");
        return payload;
    }

    private static boolean looksLikePlaceholder(String key) {
        if (key == null || key.isBlank()) {
            return true;
        }
        String value = key.trim();
        return value.equals("sk-local-demo")
                || value.contains("replace-with")
                || value.contains("your-key")
                || value.length() < 20;
    }

    private static String mask(String key) {
        if (key == null || key.isBlank()) {
            return "(empty)";
        }
        String value = key.trim();
        if (value.length() <= 8) {
            return "**** (too short)";
        }
        String tail = value.substring(value.length() - 4);
        return value.substring(0, Math.min(4, value.length())) + "****" + tail;
    }
}
