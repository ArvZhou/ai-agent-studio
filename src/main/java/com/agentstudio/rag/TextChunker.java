package com.agentstudio.rag;

import java.util.ArrayList;
import java.util.List;

/**
 * Character-based chunker with overlap. Prefers to break at paragraph boundaries when
 * one falls in the second half of the target window. Character-based rather than
 * token-based so CJK text is handled the same way as latin text.
 */
public final class TextChunker {

    private TextChunker() {
    }

    public static List<String> split(String text, int chunkSize, int overlap) {
        List<String> chunks = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return chunks;
        }
        int size = Math.max(64, chunkSize);
        int ov = Math.min(Math.max(0, overlap), size - 1);
        String t = text.replace("\r\n", "\n").replace('\r', '\n');
        int len = t.length();
        if (len <= size) {
            chunks.add(t.trim());
            return chunks;
        }
        int start = 0;
        while (start < len) {
            int end = Math.min(len, start + size);
            if (end < len) {
                int br = t.lastIndexOf('\n', end);
                if (br > start + size / 2) {
                    end = br;
                }
            }
            String chunk = t.substring(start, end).trim();
            if (!chunk.isEmpty()) {
                chunks.add(chunk);
            }
            if (end >= len) {
                break;
            }
            int next = end - ov;
            if (next <= start) {
                next = start + 1;
            }
            start = next;
        }
        return chunks;
    }
}
