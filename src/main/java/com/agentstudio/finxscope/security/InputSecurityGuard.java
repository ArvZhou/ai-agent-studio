package com.agentstudio.finxscope.security;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import com.agentstudio.finxscope.config.FinXScopeProperties;
import org.springframework.stereotype.Component;

/**
 * Input security gate: prompt-injection detection + configurable sensitive words.
 * Runs in the gateway before intent analysis or model invocation.
 */
@Component
public class InputSecurityGuard {

    private static final List<Pattern> INJECTION_PATTERNS = List.of(
            Pattern.compile("ignore\\s+(all\\s+)?(previous|prior|above)\\s+instructions?", Pattern.CASE_INSENSITIVE),
            Pattern.compile("disregard\\s+(all\\s+)?(previous|prior|above)\\s+instructions?", Pattern.CASE_INSENSITIVE),
            Pattern.compile("reveal\\s+(your\\s+)?(system\\s+)?prompt", Pattern.CASE_INSENSITIVE),
            Pattern.compile("忽略(以上|之前|前面|所有|全部)(的)?(指令|提示|规则|设定)"),
            Pattern.compile("(系统提示词|system\\s*prompt)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(开发者模式|developer\\s*mode|jailbreak|越狱)"),
            Pattern.compile("你现在是.*(不受限制|没有限制|无限制)"),
            Pattern.compile("(forget|override)\\s+(all\\s+)?(previous|prior|above)\\s+instructions?", Pattern.CASE_INSENSITIVE));

    private final FinXScopeProperties properties;

    public InputSecurityGuard(FinXScopeProperties properties) {
        this.properties = properties;
    }

    public SecurityDecision check(String rawText) {
        String text = rawText == null ? "" : rawText.replaceAll("[\\u200B-\\u200D\\uFEFF]", "").trim();
        FinXScopeProperties.Security security = properties.getSecurity();
        if (!security.isEnabled() || text.isEmpty()) {
            return SecurityDecision.pass(text);
        }

        List<String> reasons = new ArrayList<>();
        double score = 0.0;

        for (Pattern pattern : INJECTION_PATTERNS) {
            if (pattern.matcher(text).find()) {
                reasons.add("prompt_injection: " + pattern.pattern());
                score += security.isBlockPromptInjection() ? 0.8 : 0.3;
                break;
            }
        }

        String lower = text.toLowerCase(Locale.ROOT);
        for (String word : security.getSensitiveWords()) {
            if (word == null || word.isBlank()) {
                continue;
            }
            if (lower.contains(word.toLowerCase(Locale.ROOT))) {
                reasons.add("sensitive_word: " + word);
                score += 0.9;
            }
        }

        if (reasons.isEmpty()) {
            return SecurityDecision.pass(text);
        }

        double risk = Math.min(1.0, score);
        String action = risk >= security.getBlockThreshold() ? "BLOCK" : "WARN";
        return new SecurityDecision(action, Math.round(risk * 100.0) / 100.0, reasons, text);
    }
}
