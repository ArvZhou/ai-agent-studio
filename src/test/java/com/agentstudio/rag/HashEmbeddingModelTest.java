package com.agentstudio.rag;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HashEmbeddingModelTest {

    private static double cosine(float[] a, float[] b) {
        double dot = 0.0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
        }
        return dot;
    }

    private static HashEmbeddingModel model(int dims) {
        RagProperties properties = new RagProperties();
        properties.setEmbeddingDimensions(dims);
        return new HashEmbeddingModel(properties);
    }

    @Test
    void sameTextHasSameNormalizedVector() {
        HashEmbeddingModel model = model(256);
        float[] a = model.embed("基金风险控制");
        float[] b = model.embed("基金风险控制");
        assertEquals(256, a.length);
        assertEquals(1.0, cosine(a, b), 1e-6);
    }

    @Test
    void overlappingTermsHavePositiveSimilarity() {
        HashEmbeddingModel model = model(256);
        float[] a = model.embed("基金风险控制");
        float[] b = model.embed("基金 风险 控制");
        assertTrue(cosine(a, b) > 0.5, "overlapping CJK text should be similar");
    }

    @Test
    void disjointTextIsDistant() {
        HashEmbeddingModel model = model(256);
        float[] a = model.embed("abcdefghij");
        float[] b = model.embed("qqrrss");
        assertTrue(cosine(a, b) < 0.3, "disjoint latin tokens should be far apart");
    }

    @Test
    void dimensionsFollowConfig() {
        assertEquals(128, model(128).dimensions());
        assertEquals(128, model(128).embed("任意文本").length);
    }
}
