package com.agentstudio.finxscope.security;

import java.util.List;

/**
 * Result of input security inspection: action is PASS / WARN / BLOCK.
 */
public record SecurityDecision(String action, double riskScore, List<String> reasons, String sanitizedText) {

    public SecurityDecision {
        reasons = reasons == null ? List.of() : List.copyOf(reasons);
    }

    public static SecurityDecision pass(String text) {
        return new SecurityDecision("PASS", 0, List.of(), text);
    }

    public boolean isBlocked() {
        return "BLOCK".equalsIgnoreCase(action);
    }

    public boolean isWarning() {
        return "WARN".equalsIgnoreCase(action);
    }
}
