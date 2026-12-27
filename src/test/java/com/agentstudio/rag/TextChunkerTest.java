package com.agentstudio.rag;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextChunkerTest {

    @Test
    void shortTextReturnsSingleChunk() {
        List<String> chunks = TextChunker.split("很短的一段话", 600, 80);
        assertEquals(1, chunks.size());
    }

    @Test
    void longTextSplitsIntoOverlappingChunks() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            sb.append("第").append(i).append("段文字内容。");
        }
        List<String> chunks = TextChunker.split(sb.toString(), 200, 40);
        assertTrue(chunks.size() > 1);
        for (String chunk : chunks) {
            assertTrue(chunk.length() <= 200, "chunk longer than limit: " + chunk.length());
        }
    }

    @Test
    void prefersParagraphBreak() {
        String first = "甲".repeat(50);
        String second = "乙".repeat(50);
        List<String> chunks = TextChunker.split(first + "\n" + second, 64, 8);
        assertTrue(chunks.size() >= 2);
        // The first chunk must end at the paragraph boundary: it contains no 乙.
        assertTrue(chunks.get(0).endsWith("甲"));
        assertTrue(!chunks.get(0).contains("乙"));
    }

    @Test
    void blankTextReturnsEmpty() {
        assertTrue(TextChunker.split("", 200, 40).isEmpty());
        assertTrue(TextChunker.split(null, 200, 40).isEmpty());
    }
}
