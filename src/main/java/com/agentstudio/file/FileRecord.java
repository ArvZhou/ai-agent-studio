package com.agentstudio.file;

/**
 * Persisted metadata of an uploaded file. The extracted text is stored next to the
 * upload as {@code <id>.parsed.txt}; the raw bytes stay untouched.
 */
public record FileRecord(String id,
                         String originalName,
                         String storedName,
                         String contentType,
                         long size,
                         FileKind kind,
                         String createdAt,
                         Integer width,
                         Integer height,
                         String parseSummary,
                         boolean parsed,
                         String parseError) {
}
