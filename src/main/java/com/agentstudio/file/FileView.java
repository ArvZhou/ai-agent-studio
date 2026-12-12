package com.agentstudio.file;

/**
 * API friendly view of an uploaded file.
 */
public record FileView(String id,
                       String name,
                       String contentType,
                       long size,
                       FileKind kind,
                       String createdAt,
                       Integer width,
                       Integer height,
                       boolean parsed,
                       String summary,
                       String url) {
}
