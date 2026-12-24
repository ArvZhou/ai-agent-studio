package com.agentstudio.finxscope.workflow;

import java.util.List;
import java.util.Map;

public record WorkflowResult(String strategy,
                             String output,
                             List<String> transcript,
                             Map<String, Object> variables,
                             long durationMs) {

    public WorkflowResult {
        transcript = transcript == null ? List.of() : List.copyOf(transcript);
        variables = variables == null ? Map.of() : Map.copyOf(variables);
    }
}
