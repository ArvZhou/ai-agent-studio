package com.agentstudio.finxscope.memory;

/**
 * One message in short-term (conversation) memory.
 */
public record MemoryTurn(String role, String content, String timestamp) {
}
