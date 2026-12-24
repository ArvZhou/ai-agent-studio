package com.agentstudio.finxscope.security;

/**
 * Result of User-Agent-Skill permission evaluation.
 */
public record PermissionDecision(boolean allowed, String mode, String reason) {

    public static PermissionDecision allow(String mode) {
        return new PermissionDecision(true, mode, "");
    }

    public static PermissionDecision deny(String mode, String reason) {
        return new PermissionDecision(false, mode, reason);
    }
}
