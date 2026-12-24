package com.agentstudio.finxscope.memory;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import com.agentstudio.finxscope.config.FinXScopeProperties;
import org.springframework.stereotype.Component;

/**
 * Short-term memory (STM): sliding window per conversation thread with automatic
 * compression of evicted turns into a deterministic summary (rule-based fallback
 * of the FinXScope memory pipeline; can be swapped for an LLM summarizer).
 */
@Component
public class ShortTermMemory {

    private static final int MAX_SUMMARY_CHARS = 1400;

    private final FinXScopeProperties properties;
    private final ConcurrentHashMap<String, ThreadMemory> threads = new ConcurrentHashMap<>();

    public ShortTermMemory(FinXScopeProperties properties) {
        this.properties = properties;
    }

    public void append(String threadId, String role, String content) {
        if (threadId == null || threadId.isBlank()) {
            return;
        }
        ThreadMemory memory = threads.computeIfAbsent(threadId, key -> new ThreadMemory());
        memory.append(role, content,
                Math.max(1, properties.getMemory().getStmMaxTurns()),
                Math.max(500, properties.getMemory().getStmMaxChars()));
    }

    public String summary(String threadId) {
        ThreadMemory memory = threads.get(threadId);
        return memory == null ? "" : memory.summaryText();
    }

    public List<MemoryTurn> recent(String threadId, int limit) {
        ThreadMemory memory = threads.get(threadId);
        return memory == null ? List.of() : memory.recent(limit);
    }

    public ShortTermSnapshot snapshot(String threadId) {
        ThreadMemory memory = threads.get(threadId);
        if (memory == null) {
            return new ShortTermSnapshot(threadId, List.of(), "", 0);
        }
        return memory.snapshot(threadId);
    }

    public void clear(String threadId) {
        if (threadId != null) {
            threads.remove(threadId);
        }
    }

    public int sessionCount() {
        return threads.size();
    }

    public int totalTurns() {
        int total = 0;
        for (ThreadMemory memory : threads.values()) {
            total += memory.turnCount();
        }
        return total;
    }

    public String contextText(String threadId, int maxChars) {
        StringBuilder sb = new StringBuilder();
        String summary = summary(threadId);
        if (!summary.isBlank()) {
            sb.append(summary).append('\n');
        }
        for (MemoryTurn turn : recent(threadId, 6)) {
            sb.append(turn.role()).append(": ").append(truncate(turn.content(), 300)).append('\n');
        }
        String text = sb.toString().trim();
        return text.length() <= maxChars ? text : text.substring(text.length() - maxChars);
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    private static final class ThreadMemory {
        private final LinkedList<MemoryTurn> turns = new LinkedList<>();
        private final Deque<String> compressedLines = new ArrayDeque<>();
        private int totalChars;

        synchronized void append(String role, String content, int maxTurns, int maxChars) {
            String safeRole = role == null || role.isBlank() ? "user" : role;
            String safeContent = content == null ? "" : content.trim();
            if (safeContent.isEmpty()) {
                return;
            }
            if (safeContent.length() > Math.max(1000, maxChars)) {
                safeContent = safeContent.substring(0, Math.max(1000, maxChars)) + "…";
            }
            MemoryTurn turn = new MemoryTurn(safeRole, safeContent, Instant.now().toString());
            turns.addLast(turn);
            totalChars += safeContent.length();

            while (turns.size() > maxTurns || (totalChars > maxChars && turns.size() > 1)) {
                MemoryTurn evicted = turns.removeFirst();
                totalChars -= evicted.content().length();
                compressedLines.addLast(condense(evicted));
                while (compressedLines.size() > 30 || summaryLength() > MAX_SUMMARY_CHARS) {
                    if (compressedLines.size() <= 1) {
                        break;
                    }
                    compressedLines.removeFirst();
                }
            }
        }

        synchronized String summaryText() {
            if (compressedLines.isEmpty()) {
                return "";
            }
            return String.join("\n", compressedLines);
        }

        synchronized List<MemoryTurn> recent(int limit) {
            int safeLimit = Math.max(0, limit);
            List<MemoryTurn> result = new ArrayList<>();
            int start = Math.max(0, turns.size() - safeLimit);
            for (int i = start; i < turns.size(); i++) {
                result.add(turns.get(i));
            }
            return List.copyOf(result);
        }

        synchronized ShortTermSnapshot snapshot(String threadId) {
            return new ShortTermSnapshot(threadId, List.copyOf(turns), summaryText(), totalChars);
        }

        synchronized int turnCount() {
            return turns.size();
        }

        private int summaryLength() {
            int length = 0;
            for (String line : compressedLines) {
                length += line.length() + 1;
            }
            return length;
        }

        private static String condense(MemoryTurn turn) {
            String content = turn.content().replaceAll("\\s+", " ").trim();
            if (content.length() > 140) {
                content = content.substring(0, 140) + "…";
            }
            return "- [" + ("assistant".equals(turn.role()) ? "助手" : "用户") + "] " + content;
        }
    }
}
