package com.agentstudio.finxscope.intent;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

/**
 * Multi-stage query rewriting:
 * context resolution (pronouns) -> financial alias expansion -> term normalization.
 */
@Component
public class QueryRewriter {

    private static final Pattern PRONOUN_START = Pattern.compile("^(它|这只股票|这只|该股|该产品|这个产品|这个|那个)");

    private static final List<String> FINANCE_CUES = List.of(
            "股", "基金", "理财", "行情", "指数", "债", "汇率", "收益", "涨", "跌",
            "投资", "持仓", "仓位", "板块", "估值", "财报", "利率");

    private final EntityExtractor entityExtractor;
    private final Pattern aliasPattern;
    private final Map<String, String> aliasLookup;

    public QueryRewriter(EntityExtractor entityExtractor) {
        this.entityExtractor = entityExtractor;
        Map<String, String> aliases = FinancialDictionary.companyAliases();
        this.aliasLookup = aliases;
        String alternation = FinancialDictionary.aliasEntriesLongestFirst().stream()
                .map(Map.Entry::getKey)
                .map(Pattern::quote)
                .collect(Collectors.joining("|"));
        this.aliasPattern = Pattern.compile(alternation, Pattern.CASE_INSENSITIVE);
    }

    public RewriteResult rewrite(String original, String context) {
        String text = original == null ? "" : original.trim();
        if (text.isEmpty()) {
            return new RewriteResult("", List.of(), List.of());
        }
        List<String> changes = new ArrayList<>();

        // 1. Context resolution: "它怎么样" after talking about 茅台
        String canonicalFromContext = entityExtractor.findFirstCanonical(context);
        if (canonicalFromContext != null) {
            Matcher pronoun = PRONOUN_START.matcher(text);
            if (pronoun.find()) {
                String prefix = pronoun.group(1);
                text = canonicalFromContext + text.substring(pronoun.end());
                changes.add(prefix + " -> " + canonicalFromContext);
            }
        }

        // 2. Alias expansion (single-pass alternation avoids double annotations)
        StringBuilder expanded = new StringBuilder();
        Matcher matcher = aliasPattern.matcher(text);
        boolean changedAlias = false;
        while (matcher.find()) {
            String matched = matcher.group();
            String replacement = lookupReplacement(matched);
            int end = matcher.end();
            boolean alreadyAnnotated = end < text.length()
                    && (text.charAt(end) == '(' || text.charAt(end) == '（');
            if (replacement == null || alreadyAnnotated || replacement.equals(matched)) {
                matcher.appendReplacement(expanded, Matcher.quoteReplacement(matched));
            }
            else {
                matcher.appendReplacement(expanded, Matcher.quoteReplacement(replacement));
                changes.add(matched + " -> " + replacement);
                changedAlias = true;
            }
        }
        matcher.appendTail(expanded);
        if (changedAlias) {
            text = expanded.toString();
        }

        // 3. Term normalization (only when the query is finance-related)
        boolean financeContext = isFinanceContext(original, text);
        if (financeContext) {
            for (Map.Entry<String, String> entry : FinancialDictionary.termNormalization().entrySet()) {
                if (text.contains(entry.getKey())) {
                    text = text.replace(entry.getKey(), entry.getValue());
                    changes.add(entry.getKey() + " -> " + entry.getValue());
                }
            }
            for (String colloquial : List.of("咋样", "怎么样")) {
                if (text.contains(colloquial)) {
                    text = text.replace(colloquial, "走势");
                    changes.add(colloquial + " -> 走势");
                }
            }
        }

        List<FinancialEntity> entities = entityExtractor.extract(text);
        List<String> uniqueChanges = new ArrayList<>(new LinkedHashSet<>(changes));
        return new RewriteResult(text, entities, List.copyOf(uniqueChanges));
    }

    private String lookupReplacement(String matched) {
        String direct = aliasLookup.get(matched);
        if (direct != null) {
            return direct;
        }
        String lower = matched.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> entry : aliasLookup.entrySet()) {
            if (entry.getKey().toLowerCase(Locale.ROOT).equals(lower)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static boolean isFinanceContext(String original, String rewritten) {
        if (rewritten.contains("(") && (rewritten.contains("600") || rewritten.contains("300")
                || rewritten.contains("000") || rewritten.contains("688") || rewritten.contains("HK"))) {
            return true;
        }
        String lower = (original == null ? "" : original).toLowerCase(Locale.ROOT);
        for (String cue : FINANCE_CUES) {
            if (lower.contains(cue)) {
                return true;
            }
        }
        return false;
    }

    public record RewriteResult(String rewrittenText, List<FinancialEntity> entities, List<String> changes) {
    }
}
