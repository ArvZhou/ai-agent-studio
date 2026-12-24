package com.agentstudio.finxscope.memory;

import java.util.List;

/**
 * Snapshot of one short-term memory session, exposed by the diagnostics API.
 */
public record ShortTermSnapshot(String threadId,
                                List<MemoryTurn> turns,
                                String summary,
                                int totalChars) {

    public ShortTermSnapshot {
        turns = turns == null ? List.of() : List.copyOf(turns);
    }
}
