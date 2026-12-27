package com.agentstudio.rag;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration for the local RAG pipeline (chunk -> embed -> vector store -> search).
 */
@Component
@ConfigurationProperties(prefix = "ai.rag")
public class RagProperties {

    private boolean enabled = true;
    private boolean autoIndexUploads = true;
    private boolean persist = true;
    private String dataFile = "./data/rag/vectorstore.json";
    private int chunkSize = 600;
    private int chunkOverlap = 80;
    private int topK = 4;
    private double minScore = 0.0;
    private int embeddingDimensions = 256;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isAutoIndexUploads() {
        return autoIndexUploads;
    }

    public void setAutoIndexUploads(boolean autoIndexUploads) {
        this.autoIndexUploads = autoIndexUploads;
    }

    public boolean isPersist() {
        return persist;
    }

    public void setPersist(boolean persist) {
        this.persist = persist;
    }

    public String getDataFile() {
        return dataFile;
    }

    public void setDataFile(String dataFile) {
        this.dataFile = dataFile;
    }

    public int getChunkSize() {
        return chunkSize;
    }

    public void setChunkSize(int chunkSize) {
        this.chunkSize = chunkSize;
    }

    public int getChunkOverlap() {
        return chunkOverlap;
    }

    public void setChunkOverlap(int chunkOverlap) {
        this.chunkOverlap = chunkOverlap;
    }

    public int getTopK() {
        return topK;
    }

    public void setTopK(int topK) {
        this.topK = topK;
    }

    public double getMinScore() {
        return minScore;
    }

    public void setMinScore(double minScore) {
        this.minScore = minScore;
    }

    public int getEmbeddingDimensions() {
        return embeddingDimensions;
    }

    public void setEmbeddingDimensions(int embeddingDimensions) {
        this.embeddingDimensions = embeddingDimensions;
    }
}
