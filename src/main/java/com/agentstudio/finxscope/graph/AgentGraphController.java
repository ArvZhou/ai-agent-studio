package com.agentstudio.finxscope.graph;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.agentstudio.finxscope.graph.AgentGraphDefinition.AgentDef;
import com.agentstudio.finxscope.graph.AgentGraphDefinition.BranchDef;
import com.agentstudio.finxscope.graph.AgentGraphDefinition.EdgeDef;
import com.agentstudio.finxscope.graph.AgentGraphDefinition.NodeDef;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Manage and run the XML-configured multi-agent graph.
 */
@RestController
@RequestMapping("/api/finxscope/agents")
public class AgentGraphController {

    private final MultiAgentGraphService graphService;

    public AgentGraphController(MultiAgentGraphService graphService) {
        this.graphService = graphService;
    }

    @GetMapping("/graph")
    public Map<String, Object> graph() {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("loaded", graphService.isLoaded());
        if (graphService.loadError() != null) {
            response.put("error", graphService.loadError());
        }
        AgentGraphDefinition definition = graphService.definition();
        if (definition == null) {
            return response;
        }
        response.put("id", definition.id());
        response.put("name", definition.name());
        response.put("description", definition.description());
        response.put("agents", definition.agents().stream().map(AgentDef::id).toList());
        response.put("nodes", definition.nodes().stream().map(NodeDef::id).toList());
        List<Map<String, Object>> edges = new ArrayList<>();
        for (EdgeDef edge : definition.edges()) {
            edges.add(Map.of("from", edge.from(), "to", edge.to()));
        }
        for (BranchDef branch : definition.branches()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("from", branch.from());
            item.put("condition", branch.condition());
            item.put("to", branch.to());
            item.put("otherwise", branch.otherwise());
            item.put("branch", true);
            edges.add(item);
        }
        response.put("edges", edges);
        return response;
    }

    @PostMapping("/graph/reload")
    public Map<String, Object> reload() {
        int agents = graphService.reload();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("reloaded", true);
        response.put("agents", agents);
        response.put("loaded", graphService.isLoaded());
        if (graphService.loadError() != null) {
            response.put("error", graphService.loadError());
        }
        return response;
    }

    @PostMapping("/graph/run")
    public Map<String, Object> run(@RequestBody GraphRunRequest request) {
        return graphService.run(request == null ? null : request.input(),
                request == null ? null : request.threadId());
    }

    public record GraphRunRequest(String input, String threadId) {
    }
}
