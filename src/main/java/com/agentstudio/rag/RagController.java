package com.agentstudio.rag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Manage and query the local knowledge base (RAG).
 */
@RestController
@RequestMapping("/api/rag")
public class RagController {

    private final RagService ragService;
    private final RagProperties properties;

    public RagController(RagService ragService, RagProperties properties) {
        this.ragService = ragService;
        this.properties = properties;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("enabled", ragService.isEnabled());
        payload.put("chunks", ragService.totalChunks());
        payload.put("dataFile", properties.getDataFile());
        payload.put("chunkSize", properties.getChunkSize());
        payload.put("chunkOverlap", properties.getChunkOverlap());
        payload.put("topK", properties.getTopK());
        payload.put("minScore", properties.getMinScore());
        payload.put("embedding", "hash-ngram (" + properties.getEmbeddingDimensions() + "d)");
        return payload;
    }

    @PostMapping("/index")
    public Map<String, Object> index(@RequestBody IndexRequest request) {
        RagService.IndexResult result = ragService.index(
                request.source(),
                request.text(),
                request.metadata() == null ? Map.of() : request.metadata());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("chunks", result.chunks());
        payload.put("persisted", result.persisted());
        return payload;
    }

    @PostMapping("/search")
    public List<Map<String, Object>> search(@RequestBody SearchBody body) {
        List<Map<String, Object>> results = new ArrayList<>();
        for (RetrievedChunk chunk : ragService.search(body.query(), body.topK())) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", chunk.id());
            item.put("score", chunk.score());
            item.put("metadata", chunk.metadata());
            item.put("text", chunk.text());
            results.add(item);
        }
        return results;
    }

    @PostMapping("/clear")
    public Map<String, Object> clear() {
        ragService.clear();
        return Map.of("cleared", true);
    }

    @PostMapping("/reload")
    public Map<String, Object> reload() {
        ragService.reload();
        return Map.of("reloaded", true, "chunks", ragService.totalChunks());
    }

    public record IndexRequest(String source, String text, Map<String, Object> metadata) {
    }

    public record SearchBody(String query, Integer topK) {
    }
}
