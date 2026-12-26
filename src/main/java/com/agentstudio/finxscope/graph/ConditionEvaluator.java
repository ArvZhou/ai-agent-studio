package com.agentstudio.finxscope.graph;

/**
 * Branch condition syntax used by {@code <branch condition="...">}:
 * {@code contains:text}, {@code not-contains:text}, {@code equals:text}, {@code always}.
 */
public final class ConditionEvaluator {

    private static final String CONTAINS = "contains:";
    private static final String NOT_CONTAINS = "not-contains:";
    private static final String EQUALS = "equals:";

    private ConditionEvaluator() {
    }

    public static boolean matches(String condition, String value) {
        String text = value == null ? "" : value;
        String normalized = condition == null ? "" : condition.trim();
        if (normalized.startsWith(CONTAINS)) {
            return text.contains(normalized.substring(CONTAINS.length()).trim());
        }
        if (normalized.startsWith(NOT_CONTAINS)) {
            return !text.contains(normalized.substring(NOT_CONTAINS.length()).trim());
        }
        if (normalized.startsWith(EQUALS)) {
            return text.trim().equals(normalized.substring(EQUALS.length()).trim());
        }
        if ("always".equals(normalized)) {
            return true;
        }
        throw new IllegalArgumentException("Unsupported branch condition: " + condition
                + " (use contains: / not-contains: / equals: / always)");
    }

    public static void validate(String condition) {
        String normalized = condition == null ? "" : condition.trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("branch condition must not be blank");
        }
        if ("always".equals(normalized)) {
            return;
        }
        for (String prefix : new String[]{CONTAINS, NOT_CONTAINS, EQUALS}) {
            if (normalized.startsWith(prefix)) {
                if (normalized.length() == prefix.length()) {
                    throw new IllegalArgumentException("branch condition is missing a value: " + condition);
                }
                return;
            }
        }
        throw new IllegalArgumentException("Unsupported branch condition: " + condition
                + " (use contains: / not-contains: / equals: / always)");
    }
}
