package com.agentstudio.agent;

import java.util.List;

public record ChatRequest(String message, String threadId, List<String> attachmentIds, String skill) {

    public ChatRequest {
        attachmentIds = attachmentIds == null ? List.of() : List.copyOf(attachmentIds);
    }
}
