package com.agentstudio.finxscope.intent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/**
 * Financial NER: stock codes, company aliases, money, percentages and dates.
 * Deterministic and millisecond-level, as the first stage of the intent engine.
 */
@Component
public class EntityExtractor {

    private static final Pattern STOCK_CODE = Pattern.compile(
            "(?i)(?<![0-9A-Za-z])((?:SH|SZ|BJ)?\\d{6})(?![0-9A-Za-z])");

    private static final Pattern MONEY = Pattern.compile(
            "(?:(?:人民币|RMB|CNY|US\\$|\\$|¥|￥)\\s*)?(\\d+(?:,\\d{3})*(?:\\.\\d+)?)\\s*(亿元|万元|万美元|美元|元|块|万|亿)");

    private static final Pattern PERCENTAGE = Pattern.compile(
            "(\\d+(?:\\.\\d+)?\\s*%|百分之[零〇一二两三四五六七八九十百千万点\\d]+)");

    private static final Pattern DATE = Pattern.compile(
            "(今天|昨天|前天|明天|最近|近期|本周|上周|本月|上月|今年|去年|"
                    + "近\\s*\\d+\\s*(?:天|日|周|个月|月|年)|"
                    + "\\d{4}[-/年]\\d{1,2}(?:[-/月]\\d{1,2}日?)?" + ")");

    public List<FinancialEntity> extract(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        boolean[] occupied = new boolean[text.length()];
        List<FinancialEntity> entities = new ArrayList<>();

        // 1. Company aliases (longest match first to avoid overlapping short aliases)
        for (var entry : FinancialDictionary.aliasEntriesLongestFirst()) {
            String alias = entry.getKey();
            int from = 0;
            while (from < text.length()) {
                int index = text.indexOf(alias, from);
                if (index < 0) {
                    break;
                }
                int end = index + alias.length();
                if (!isOccupied(occupied, index, end)) {
                    mark(occupied, index, end);
                    entities.add(new FinancialEntity("COMPANY", alias, entry.getValue(), index, end));
                }
                from = index + Math.max(1, alias.length());
            }
        }

        // 2. Stock codes
        Matcher stockMatcher = STOCK_CODE.matcher(text);
        while (stockMatcher.find()) {
            int start = stockMatcher.start(1);
            int end = stockMatcher.end(1);
            if (!isOccupied(occupied, start, end)) {
                mark(occupied, start, end);
                String normalized = stockMatcher.group(1).toUpperCase();
                entities.add(new FinancialEntity("STOCK_CODE", stockMatcher.group(1), normalized, start, end));
            }
        }

        // 3. Money / percentage / date
        addMatches(entities, occupied, text, MONEY, "MONEY");
        addMatches(entities, occupied, text, PERCENTAGE, "PERCENTAGE");
        addMatches(entities, occupied, text, DATE, "DATE");

        entities.sort(Comparator.comparingInt(FinancialEntity::start));
        return List.copyOf(entities);
    }

    /**
     * Returns the canonical company expression for the first alias found in the context.
     */
    public String findFirstCanonical(String context) {
        if (context == null || context.isBlank()) {
            return null;
        }
        for (var entry : FinancialDictionary.aliasEntriesLongestFirst()) {
            if (context.contains(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static void addMatches(List<FinancialEntity> entities,
                                   boolean[] occupied,
                                   String text,
                                   Pattern pattern,
                                   String type) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            int start = matcher.start();
            int end = matcher.end();
            if (isOccupied(occupied, start, end)) {
                continue;
            }
            mark(occupied, start, end);
            String raw = matcher.group();
            String normalized = raw.replaceAll("\\s+", "");
            if ("MONEY".equals(type)) {
                normalized = normalized.replace(",", "");
            }
            entities.add(new FinancialEntity(type, raw, normalized, start, end));
        }
    }

    private static boolean isOccupied(boolean[] occupied, int start, int end) {
        for (int i = start; i < end && i < occupied.length; i++) {
            if (occupied[i]) {
                return true;
            }
        }
        return false;
    }

    private static void mark(boolean[] occupied, int start, int end) {
        for (int i = start; i < end && i < occupied.length; i++) {
            occupied[i] = true;
        }
    }
}
