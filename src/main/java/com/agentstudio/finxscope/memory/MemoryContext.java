package com.agentstudio.finxscope.memory;

import java.util.List;

/**
 * Assembled three-layer memory context injected into the prompt.
 */
public record MemoryContext(String threadId,
                            String shortTermSummary,
                            List<MemoryTurn> recentTurns,
                            List<RecalledMemory> recalled,
                            UserProfile profile,
                            String promptBlock) {

    public MemoryContext {
        recentTurns = recentTurns == null ? List.of() : List.copyOf(recentTurns);
        recalled = recalled == null ? List.of() : List.copyOf(recalled);
    }

    public static MemoryContext empty(String threadId) {
        return new MemoryContext(threadId, "", List.of(), List.of(), null, "");
    }
}
