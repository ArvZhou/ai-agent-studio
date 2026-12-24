package com.agentstudio.finxscope.workflow;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared state passed across workflow steps.
 */
public class WorkflowContext {

    private final String input;
    private final Map<String, Object> variables = new LinkedHashMap<>();
    private final List<String> transcript = new ArrayList<>();
    private String output = "";

    public WorkflowContext(String input) {
        this.input = input == null ? "" : input;
    }

    public String input() {
        return input;
    }

    public synchronized String output() {
        return output;
    }

    public synchronized void setOutput(String output) {
        this.output = output == null ? "" : output;
    }

    public synchronized Object get(String key) {
        return variables.get(key);
    }

    public synchronized void put(String key, Object value) {
        if (value == null) {
            variables.remove(key);
        }
        else {
            variables.put(key, value);
        }
    }

    public synchronized void record(String speaker, String text) {
        transcript.add((speaker == null ? "step" : speaker) + ": " + (text == null ? "" : text));
    }

    public synchronized List<String> transcript() {
        return List.copyOf(transcript);
    }

    public synchronized Map<String, Object> variables() {
        return new LinkedHashMap<>(variables);
    }
}
