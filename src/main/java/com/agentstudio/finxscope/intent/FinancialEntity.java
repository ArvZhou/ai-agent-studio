package com.agentstudio.finxscope.intent;

/**
 * A financial entity extracted from user input.
 */
public record FinancialEntity(String type, String text, String normalized, int start, int end) {
}
