package com.agentstudio.finxscope.memory;

import java.util.List;

/**
 * Long-term memory entry stored per user (vectorless, keyword/bigram recall for local mode).
 */
public record MemoryEntry(String id,
                          String userId,
                          String threadId,
                          String content,
                          double importance,
                          List<String> tags,
                          String createdAt) {

    public MemoryEntry {
        tags = tags == null ? List.of() : List.copyOf(tags);
    }
}
