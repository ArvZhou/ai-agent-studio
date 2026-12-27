package com.agentstudio.rag;

import java.util.Map;

/**
 * One retrieved knowledge chunk: its text, similarity score and stored metadata.
 */
public record RetrievedChunk(String id,
                             String text,
                             double score,
                             Map<String, Object> metadata) {
}
