package com.agentstudio.rag;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.stereotype.Component;

/**
 * Deterministic, offline embedding for the RAG reference pipeline.
 *
 * <p>This is not a semantic embedding: it hashes word tokens and character n-grams
 * into a fixed-dimension vector and L2-normalizes it, so texts that share terms get
 * a positive cosine similarity. It keeps the whole pipeline (chunk -&gt; embed -&gt;
 * vector store -&gt; similarity search) runnable and testable with no external model.
 * Swap in a real {@link EmbeddingModel} (OpenAI / DashScope / local) for semantic
 * retrieval; the rest of the code only depends on the {@code EmbeddingModel} and
 * {@code VectorStore} interfaces.</p>
 */
@Component
public class HashEmbeddingModel implements EmbeddingModel {

    private static final Pattern ALNUM = Pattern.compile("[a-z0-9_]{2,}");

    private final RagProperties properties;

    public HashEmbeddingModel(RagProperties properties) {
        this.properties = properties;
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<Embedding> embeddings = new ArrayList<>();
        List<String> inputs = request.getInstructions();
        for (int i = 0; i < inputs.size(); i++) {
            embeddings.add(new Embedding(embed(inputs.get(i)), i));
        }
        return new EmbeddingResponse(embeddings);
    }

    @Override
    public float[] embed(Document document) {
        return embed(document.getText() == null ? "" : document.getText());
    }

    @Override
    public float[] embed(String text) {
        int dims = dimensions();
        float[] vector = new float[dims];
        if (text == null || text.isBlank()) {
            return vector;
        }
        String normalized = text.toLowerCase(Locale.ROOT);
        for (String token : tokens(normalized)) {
            int bucket = Math.floorMod(hash(token), dims);
            vector[bucket] += 1.0f;
        }
        normalize(vector);
        return vector;
    }

    @Override
    public int dimensions() {
        return Math.max(16, properties.getEmbeddingDimensions());
    }

    private static void normalize(float[] vector) {
        double norm = 0.0;
        for (float value : vector) {
            norm += (double) value * value;
        }
        if (norm <= 0) {
            return;
        }
        double scale = 1.0 / Math.sqrt(norm);
        for (int i = 0; i < vector.length; i++) {
            vector[i] = (float) (vector[i] * scale);
        }
    }

    /**
     * FNV-1a over the token characters plus a finalizer. String.hashCode() aliases
     * badly for short n-grams (e.g. "ab" and "ij" collide mod 256), which would make
     * unrelated tokens share buckets; FNV spreads them across the vector.
     */
    private static int hash(String token) {
        int h = 0x811c9dc5;
        for (int i = 0; i < token.length(); i++) {
            h ^= token.charAt(i);
            h *= 0x01000193;
        }
        h ^= h >>> 16;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        return h;
    }

    private static List<String> tokens(String text) {
        List<String> tokens = new ArrayList<>();
        Matcher matcher = ALNUM.matcher(text);
        while (matcher.find()) {
            String word = matcher.group();
            tokens.add(word);
            for (int i = 0; i + 1 < word.length(); i++) {
                tokens.add(word.substring(i, i + 2));
            }
        }
        StringBuilder cjk = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isCjk(c)) {
                tokens.add(String.valueOf(c));
                cjk.append(c);
            }
        }
        for (int i = 0; i + 1 < cjk.length(); i++) {
            tokens.add(String.valueOf(cjk.charAt(i)) + cjk.charAt(i + 1));
        }
        return tokens;
    }

    private static boolean isCjk(char c) {
        return c >= '一' && c <= '鿿';
    }
}
