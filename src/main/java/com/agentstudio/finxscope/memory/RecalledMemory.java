package com.agentstudio.finxscope.memory;

/**
 * A long-term memory entry with its recall score.
 */
public record RecalledMemory(MemoryEntry entry, double score) {
}
