package com.agentstudio.agent;

import java.util.List;
import java.util.Set;

/**
 * Prepared invocation passed to the ReAct runtime by the FinXScope gateway.
 */
public record AgentInvocation(String message,
                              String threadId,
                              List<String> attachmentIds,
                              String skill,
                              String contextBlock,
                              Set<String> allowedSkills) {

    public AgentInvocation {
        attachmentIds = attachmentIds == null ? List.of() : List.copyOf(attachmentIds);
        contextBlock = contextBlock == null ? "" : contextBlock;
        allowedSkills = allowedSkills == null ? null : Set.copyOf(allowedSkills);
    }
}
