package com.agentstudio.rag;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.stereotype.Service;

/**
 * Local RAG pipeline on Spring AI's standard interfaces: split text into chunks,
 * embed them, store them in a {@link SimpleVectorStore}, and retrieve the most
 * similar chunks for a query. The vector store persists to a local JSON file; in
 * production it can be swapped for pgvector / Redis / Milvus without changing the
 * retrieval interface.
 */
@Service
public class RagService {

    private static final Logger log = LoggerFactory.getLogger(RagService.class);

    private final RagProperties properties;
    private final HashEmbeddingModel embeddingModel;
    private volatile SimpleVectorStore store;
    private volatile int indexedChunks = -1;

    public RagService(RagProperties properties, HashEmbeddingModel embeddingModel) {
        this.properties = properties;
        this.embeddingModel = embeddingModel;
        this.store = buildStore();
    }

    @PostConstruct
    public void init() {
        if (!properties.isEnabled()) {
            return;
        }
        Path file = dataFile();
        if (Files.isRegularFile(file)) {
            try {
                store.load(file.toFile());
                indexedChunks = -1; // count is unknown after loading persisted data
                log.info("Loaded RAG vector store from {}", file);
            }
            catch (Exception e) {
                log.warn("Cannot load RAG vector store from {}: {}", file, e.getMessage());
            }
        }
        else {
            indexedChunks = 0;
        }
    }

    public boolean isEnabled() {
        return properties.isEnabled();
    }

    public boolean isAutoIndexUploads() {
        return properties.isAutoIndexUploads();
    }

    public int totalChunks() {
        return indexedChunks;
    }

    /**
     * Splits the given text and indexes the chunks under the given source name.
     *
     * @return the number of indexed chunks
     */
    public IndexResult index(String source, String text) {
        return index(source, text, Map.of());
    }

    public synchronized IndexResult index(String source, String text, Map<String, Object> metadata) {
        if (!isEnabled()) {
            return new IndexResult(0, false);
        }
        if (text == null || text.isBlank()) {
            return new IndexResult(0, false);
        }
        String safeSource = source == null || source.isBlank() ? "unknown" : source;
        List<String> chunks = TextChunker.split(text, properties.getChunkSize(), properties.getChunkOverlap());
        if (chunks.isEmpty()) {
            return new IndexResult(0, false);
        }
        List<Document> documents = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            Map<String, Object> meta = new LinkedHashMap<>(metadata);
            meta.put("source", safeSource);
            meta.put("chunk", i);
            documents.add(Document.builder()
                    .id(safeSource + "#" + i)
                    .text(chunks.get(i))
                    .metadata(meta)
                    .build());
        }
        store.add(documents);
        indexedChunks = indexedChunks < 0 ? documents.size() : indexedChunks + documents.size();
        persist();
        return new IndexResult(documents.size(), true);
    }

    public List<RetrievedChunk> search(String query, int topK) {
        if (!isEnabled() || query == null || query.isBlank()) {
            return List.of();
        }
        int k = topK > 0 ? topK : properties.getTopK();
        List<Document> results = store.similaritySearch(SearchRequest.builder()
                .query(query)
                .topK(Math.max(1, k))
                .similarityThreshold(properties.getMinScore())
                .build());
        List<RetrievedChunk> chunks = new ArrayList<>();
        for (Document doc : results) {
            double score = doc.getScore() == null ? 0.0 : doc.getScore();
            chunks.add(new RetrievedChunk(doc.getId(), doc.getText(), score,
                    doc.getMetadata() == null ? Map.of() : doc.getMetadata()));
        }
        return chunks;
    }

    /**
     * Formats the top retrieved chunks into a prompt-ready context block.
     */
    public String retrieveContext(String query) {
        List<RetrievedChunk> chunks = search(query, properties.getTopK());
        if (chunks.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder("[知识库检索结果]\n");
        for (int i = 0; i < chunks.size(); i++) {
            RetrievedChunk chunk = chunks.get(i);
            String source = String.valueOf(chunk.metadata().getOrDefault("source", ""));
            sb.append("片段").append(i + 1)
                    .append("（来源：").append(source)
                    .append("，相似度 ").append(String.format("%.3f", chunk.score())).append("）\n")
                    .append(chunk.text()).append('\n');
        }
        return sb.toString();
    }

    public synchronized void clear() {
        this.store = buildStore();
        this.indexedChunks = 0;
        try {
            Files.deleteIfExists(dataFile());
        }
        catch (Exception e) {
            log.warn("Cannot delete RAG vector store file: {}", e.getMessage());
        }
    }

    public synchronized int reload() {
        SimpleVectorStore fresh = buildStore();
        Path file = dataFile();
        if (Files.isRegularFile(file)) {
            try {
                fresh.load(file.toFile());
                this.store = fresh;
                this.indexedChunks = -1;
                log.info("Reloaded RAG vector store from {}", file);
                return 0;
            }
            catch (Exception e) {
                log.warn("Cannot reload RAG vector store from {}: {}", file, e.getMessage());
            }
        }
        this.store = fresh;
        this.indexedChunks = 0;
        return 0;
    }

    private SimpleVectorStore buildStore() {
        return SimpleVectorStore.builder(embeddingModel).build();
    }

    private Path dataFile() {
        return Path.of(properties.getDataFile()).toAbsolutePath().normalize();
    }

    private void persist() {
        if (!properties.isPersist()) {
            return;
        }
        Path file = dataFile();
        try {
            Files.createDirectories(file.getParent());
            store.save(file.toFile());
        }
        catch (Exception e) {
            log.warn("Cannot persist RAG vector store to {}: {}", file, e.getMessage());
        }
    }

    public record IndexResult(int chunks, boolean persisted) {
    }
}
