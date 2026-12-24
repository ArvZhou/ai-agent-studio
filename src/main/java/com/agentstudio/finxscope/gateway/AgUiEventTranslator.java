package com.agentstudio.finxscope.gateway;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Translates the internal chat events into the AG-UI protocol event stream
 * (RUN_STARTED / TEXT_MESSAGE_* / TOOL_CALL_* / RUN_FINISHED / RUN_ERROR).
 */
public class AgUiEventTranslator {

    private final String threadId;
    private final String runId;
    private final String messageId;
    private final Map<String, Deque<String>> toolCallIds = new LinkedHashMap<>();

    private boolean reasoningStarted;
    private boolean textStarted;

    public AgUiEventTranslator(String threadId, String runId) {
        this.threadId = threadId;
        this.runId = runId;
        this.messageId = "msg-" + runId;
    }

    public List<Map<String, Object>> translate(Map<String, Object> event) {
        String type = String.valueOf(event.get("type"));
        List<Map<String, Object>> out = new ArrayList<>();
        switch (type) {
            case "start" -> {
                Map<String, Object> started = event("RUN_STARTED");
                started.put("threadId", threadId);
                started.put("runId", runId);
                Map<String, Object> metadata = new LinkedHashMap<>();
                copyIfPresent(event, metadata, "traceId");
                copyIfPresent(event, metadata, "userId");
                copyIfPresent(event, metadata, "skill");
                copyIfPresent(event, metadata, "intent");
                copyIfPresent(event, metadata, "matchedSkills");
                copyIfPresent(event, metadata, "securityWarning");
                copyIfPresent(event, metadata, "warnings");
                if (!metadata.isEmpty()) {
                    started.put("metadata", metadata);
                }
                out.add(started);
            }
            case "reasoning" -> {
                if (!reasoningStarted) {
                    reasoningStarted = true;
                    Map<String, Object> start = event("REASONING_START");
                    start.put("messageId", messageId);
                    out.add(start);
                }
                Map<String, Object> content = event("REASONING_MESSAGE_CONTENT");
                content.put("messageId", messageId);
                content.put("delta", str(event.get("text")));
                out.add(content);
            }
            case "delta" -> {
                closeReasoning(out);
                if (!textStarted) {
                    textStarted = true;
                    Map<String, Object> start = event("TEXT_MESSAGE_START");
                    start.put("messageId", messageId);
                    start.put("role", "assistant");
                    out.add(start);
                }
                Map<String, Object> content = event("TEXT_MESSAGE_CONTENT");
                content.put("messageId", messageId);
                content.put("delta", str(event.get("text")));
                out.add(content);
            }
            case "tool_call" -> {
                String id = str(event.get("id"));
                if (id.isBlank()) {
                    id = "call-" + (toolCallIds.size() + 1);
                }
                String name = str(event.get("name"));
                toolCallIds.computeIfAbsent(name, key -> new ArrayDeque<>()).addLast(id);
                Map<String, Object> start = event("TOOL_CALL_START");
                start.put("toolCallId", id);
                start.put("toolCallName", name);
                out.add(start);
                Map<String, Object> args = event("TOOL_CALL_ARGS");
                args.put("toolCallId", id);
                args.put("delta", str(event.get("arguments")));
                out.add(args);
            }
            case "tool_result" -> {
                String name = str(event.get("name"));
                Deque<String> ids = toolCallIds.get(name);
                String id = ids != null && !ids.isEmpty() ? ids.pollFirst() : "call-" + name;
                Map<String, Object> end = event("TOOL_CALL_END");
                end.put("toolCallId", id);
                out.add(end);
                Map<String, Object> result = event("TOOL_CALL_RESULT");
                result.put("toolCallId", id);
                result.put("name", name);
                result.put("content", str(event.get("preview")));
                result.put("role", "tool");
                out.add(result);
            }
            case "done" -> {
                closeReasoning(out);
                closeText(out);
                Map<String, Object> finished = event("RUN_FINISHED");
                finished.put("threadId", threadId);
                finished.put("runId", runId);
                finished.put("outcome", "success");
                copyIfPresent(event, finished, "traceId");
                copyIfPresent(event, finished, "durationMs");
                out.add(finished);
            }
            case "error" -> {
                closeReasoning(out);
                closeText(out);
                Map<String, Object> error = event("RUN_ERROR");
                error.put("threadId", threadId);
                error.put("runId", runId);
                error.put("message", str(event.get("message")));
                copyIfPresent(event, error, "traceId");
                out.add(error);
            }
            default -> out.add(event);
        }
        return out;
    }

    private void closeReasoning(List<Map<String, Object>> out) {
        if (!reasoningStarted) {
            return;
        }
        reasoningStarted = false;
        Map<String, Object> end = event("REASONING_END");
        end.put("messageId", messageId);
        out.add(end);
    }

    private void closeText(List<Map<String, Object>> out) {
        if (!textStarted) {
            return;
        }
        textStarted = false;
        Map<String, Object> end = event("TEXT_MESSAGE_END");
        end.put("messageId", messageId);
        out.add(end);
    }

    private static Map<String, Object> event(String type) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", type);
        return event;
    }

    private static void copyIfPresent(Map<String, Object> source, Map<String, Object> target, String key) {
        Object value = source.get(key);
        if (value != null) {
            target.put(key, value);
        }
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
