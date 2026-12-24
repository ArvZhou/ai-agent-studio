package com.agentstudio.finxscope.memory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;

import com.agentstudio.finxscope.config.FinXScopeProperties;
import com.agentstudio.finxscope.core.TraceContext;
import com.agentstudio.finxscope.observability.BizLogger;
import com.agentstudio.finxscope.observability.MetricsRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * Three-layer memory facade: STM (conversation window) + LTM (cross-session recall)
 * + UserProfile (structured financial attributes). Writes are asynchronous and do
 * not block the chat response path.
 */
@Component
public class MemoryManager {

    private static final Logger log = LoggerFactory.getLogger(MemoryManager.class);
    private static final int MAX_RECENT_PROMPT_TURNS = 4;
    private static final int MAX_TURN_CHARS = 260;

    private static final List<String> IMPORTANCE_KEYWORDS = List.of(
            "我", "偏好", "喜欢", "风险", "关注", "预算", "资产", "目标", "持有", "买入",
            "卖出", "记住", "不要", "计划", "每月", "投资", "基金", "股票", "配置");

    private final FinXScopeProperties properties;
    private final ShortTermMemory shortTermMemory;
    private final LongTermMemory longTermMemory;
    private final UserProfileService profileService;
    private final MetricsRegistry metrics;
    private final BizLogger bizLogger;
    private final ExecutorService executor;

    public MemoryManager(FinXScopeProperties properties,
                         ShortTermMemory shortTermMemory,
                         LongTermMemory longTermMemory,
                         UserProfileService profileService,
                         MetricsRegistry metrics,
                         BizLogger bizLogger,
                         @Qualifier("finXScopeMemoryExecutor") ExecutorService executor) {
        this.properties = properties;
        this.shortTermMemory = shortTermMemory;
        this.longTermMemory = longTermMemory;
        this.profileService = profileService;
        this.metrics = metrics;
        this.bizLogger = bizLogger;
        this.executor = executor;
    }

    public MemoryContext prepareContext(String userId, String threadId, String query) {
        if (!properties.getMemory().isEnabled()) {
            return MemoryContext.empty(threadId);
        }
        String summary = shortTermMemory.summary(threadId);
        List<MemoryTurn> recent = shortTermMemory.recent(threadId, MAX_RECENT_PROMPT_TURNS);
        List<RecalledMemory> recalled = longTermMemory.recall(userId, query,
                properties.getMemory().getLtmTopK(), properties.getMemory().getLtmMinScore());
        UserProfile profile = profileService.profile(userId);
        String block = buildPromptBlock(userId, summary, recent, recalled, profile,
                properties.getMemory().getMaxPromptChars());
        return new MemoryContext(threadId, summary, recent, recalled, profile, block);
    }

    public String shortTermContext(String threadId) {
        if (!properties.getMemory().isEnabled()) {
            return "";
        }
        return shortTermMemory.contextText(threadId, 1200);
    }

    public void recordTurn(String userId,
                           String threadId,
                           String userMessage,
                           String assistantMessage,
                           String intentId,
                           String skill,
                           TraceContext trace) {
        if (!properties.getMemory().isEnabled()) {
            return;
        }
        shortTermMemory.append(threadId, "user", userMessage);
        shortTermMemory.append(threadId, "assistant", assistantMessage);
        metrics.increment("memory_turns_total", 2);

        Runnable task = () -> {
            try {
                boolean profileChanged = profileService.updateFromText(userId, userMessage);
                if (profileChanged) {
                    metrics.increment("memory_profile_updates_total");
                }
                double importance = importance(userMessage, assistantMessage);
                boolean stored = false;
                if (importance >= 0.5) {
                    String memoryText = buildMemoryText(userMessage, assistantMessage);
                    longTermMemory.remember(userId, threadId, memoryText, importance,
                            List.of("intent=" + safe(intentId), "skill=" + safe(skill)));
                    metrics.increment("memory_ltm_writes_total");
                    stored = true;
                }
                Map<String, Object> fields = new LinkedHashMap<>();
                fields.put("threadId", threadId);
                fields.put("intent", intentId);
                fields.put("skill", skill);
                fields.put("importance", Math.round(importance * 100.0) / 100.0);
                fields.put("ltmStored", stored);
                fields.put("profileUpdated", profileChanged);
                bizLogger.event("memory_write", trace, fields);
            }
            catch (Exception e) {
                log.warn("Async memory write failed: {}", e.getMessage());
            }
        };

        if (properties.getMemory().isAsyncWrite()) {
            executor.execute(task);
        }
        else {
            task.run();
        }
    }

    public Map<String, Object> snapshot(String threadId, String userId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("shortTerm", shortTermMemory.snapshot(threadId));
        payload.put("longTerm", longTermMemory.entriesFor(userId));
        payload.put("profile", profileService.profile(userId));
        return payload;
    }

    public ShortTermMemory shortTermMemory() {
        return shortTermMemory;
    }

    public LongTermMemory longTermMemory() {
        return longTermMemory;
    }

    public UserProfileService profileService() {
        return profileService;
    }

    private String buildPromptBlock(String userId,
                                    String summary,
                                    List<MemoryTurn> recent,
                                    List<RecalledMemory> recalled,
                                    UserProfile profile,
                                    int maxChars) {
        StringBuilder sb = new StringBuilder();
        String profileSummary = profileService.summary(userId);
        if (!profileSummary.isBlank()) {
            sb.append("用户画像：").append(profileSummary).append('\n');
        }
        if (!summary.isBlank()) {
            sb.append("历史对话摘要：\n").append(summary).append('\n');
        }
        if (!recalled.isEmpty()) {
            sb.append("相关长期记忆：\n");
            for (RecalledMemory memory : recalled) {
                sb.append("- ").append(truncate(memory.entry().content(), 240)).append('\n');
            }
        }
        if (!recent.isEmpty()) {
            sb.append("最近对话：\n");
            for (MemoryTurn turn : recent) {
                sb.append("assistant".equals(turn.role()) ? "助手: " : "用户: ")
                        .append(truncate(turn.content(), MAX_TURN_CHARS)).append('\n');
            }
        }
        String body = sb.toString().trim();
        if (body.isEmpty()) {
            return "";
        }
        String block = "[FinXScope 记忆上下文]\n" + body;
        if (block.length() > maxChars) {
            block = block.substring(0, Math.max(200, maxChars)) + "\n...[记忆上下文已截断]";
        }
        return block;
    }

    private static double importance(String userMessage, String assistantMessage) {
        double score = 0.2;
        String user = userMessage == null ? "" : userMessage;
        if (user.length() >= 12) {
            score += 0.1;
        }
        int hits = 0;
        for (String keyword : IMPORTANCE_KEYWORDS) {
            if (user.contains(keyword)) {
                hits++;
            }
        }
        score += Math.min(0.6, hits * 0.15);
        String assistant = assistantMessage == null ? "" : assistantMessage;
        if (assistant.contains("建议") || assistant.contains("结论") || assistant.contains("风险")) {
            score += 0.1;
        }
        return Math.min(1.0, score);
    }

    private static String buildMemoryText(String userMessage, String assistantMessage) {
        String user = userMessage == null ? "" : userMessage.trim();
        String assistant = assistantMessage == null ? "" : assistantMessage.replaceAll("\\s+", " ").trim();
        if (assistant.length() > 200) {
            assistant = assistant.substring(0, 200) + "…";
        }
        if (assistant.isEmpty()) {
            return "用户需求：" + user;
        }
        return "用户需求：" + user + " | 助手回复：" + assistant;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        String singleLine = text.replaceAll("\\s+", " ").trim();
        return singleLine.length() <= max ? singleLine : singleLine.substring(0, max) + "…";
    }
}
