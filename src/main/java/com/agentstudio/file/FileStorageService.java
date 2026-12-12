package com.agentstudio.file;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import com.agentstudio.file.parser.DocumentParserRegistry;
import com.agentstudio.file.parser.ParseResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.content.Media;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeType;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * Stores uploads on disk and keeps their metadata in a JSON sidecar file.
 * No database is required.
 */
@Service
public class FileStorageService {

    private static final Logger log = LoggerFactory.getLogger(FileStorageService.class);

    private final FileProperties properties;
    private final DocumentParserRegistry parserRegistry;
    private final ObjectMapper objectMapper;

    private final Map<String, FileRecord> records = new LinkedHashMap<>();

    public FileStorageService(FileProperties properties,
                              DocumentParserRegistry parserRegistry,
                              ObjectMapper objectMapper) {
        this.properties = properties;
        this.parserRegistry = parserRegistry;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void init() throws IOException {
        Path dir = root();
        Files.createDirectories(dir);
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(path -> path.getFileName().toString().endsWith(".meta.json"))
                    .forEach(path -> {
                        try {
                            FileRecord record = objectMapper.readValue(path.toFile(), FileRecord.class);
                            synchronized (records) {
                                records.put(record.id(), record);
                            }
                        }
                        catch (Exception e) {
                            log.warn("Ignore corrupted metadata file {}: {}", path, e.getMessage());
                        }
                    });
        }
        log.info("File storage ready at {} ({} file(s))", dir, records.size());
    }

    public FileView store(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded file is empty");
        }
        String originalName = cleanName(file.getOriginalFilename());
        String extension = extensionOf(originalName);
        FileKind kind = detectKind(extension);
        String id = UUID.randomUUID().toString().replace("-", "");
        String storedName = id + extension;
        Path target = root().resolve(storedName).normalize();
        if (!target.startsWith(root())) {
            throw new IllegalArgumentException("Invalid file name");
        }

        try {
            Files.createDirectories(root());
            try (var in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        catch (IOException e) {
            throw new IllegalStateException("Cannot store uploaded file", e);
        }

        String contentType = resolveContentType(extension, kind, file.getContentType(), target);
        ParseResult parsed = parserRegistry.parse(kind, target, properties);

        String parseError = parsed.summary() != null && parsed.summary().startsWith("解析失败")
                ? parsed.summary() : null;
        boolean parsedOk = kind == FileKind.IMAGE
                || !parsed.text().isBlank()
                || parsed.width() != null;

        if (!parsed.text().isBlank()) {
            try {
                Files.writeString(parsedTextPath(id), parsed.text(), StandardCharsets.UTF_8);
            }
            catch (IOException e) {
                log.warn("Cannot persist parsed text for {}: {}", id, e.getMessage());
            }
        }

        FileRecord record = new FileRecord(id, originalName, storedName, contentType, file.getSize(),
                kind, Instant.now().toString(), parsed.width(), parsed.height(),
                parsed.summary(), parsedOk, parseError);

        synchronized (records) {
            records.put(id, record);
        }
        writeMetadata(record);
        return view(record);
    }

    public Optional<FileRecord> find(String id) {
        synchronized (records) {
            return Optional.ofNullable(records.get(id));
        }
    }

    public List<FileView> list() {
        synchronized (records) {
            return records.values().stream()
                    .sorted(Comparator.comparing(FileRecord::createdAt).reversed())
                    .map(this::view)
                    .toList();
        }
    }

    public FileView view(FileRecord record) {
        return new FileView(record.id(), record.originalName(), record.contentType(), record.size(),
                record.kind(), record.createdAt(), record.width(), record.height(), record.parsed(),
                record.parseSummary(), "/api/files/" + record.id() + "/raw");
    }

    public String parsedText(String id) {
        Path path = parsedTextPath(id);
        if (!Files.isRegularFile(path)) {
            return "";
        }
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        }
        catch (IOException e) {
            return "";
        }
    }

    public Path rawPath(FileRecord record) {
        Path path = root().resolve(record.storedName()).normalize();
        if (!path.startsWith(root())) {
            throw new IllegalArgumentException("Invalid stored file path");
        }
        return path;
    }

    /**
     * Builds the extra text and multimodal media for a chat request.
     */
    public AttachmentContext buildAttachmentContext(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return new AttachmentContext("", List.of());
        }
        StringBuilder text = new StringBuilder();
        List<Media> media = new ArrayList<>();
        int usedChars = 0;

        for (String id : ids) {
            Optional<FileRecord> maybe = find(id);
            if (maybe.isEmpty()) {
                continue;
            }
            FileRecord record = maybe.get();
            Path raw = rawPath(record);
            if (!Files.isRegularFile(raw)) {
                continue;
            }

            if (record.kind() == FileKind.IMAGE) {
                try {
                    byte[] bytes = Files.readAllBytes(raw);
                    String mime = normaliseMime(record.contentType(), "image/png");
                    media.add(Media.builder()
                            .mimeType(MimeType.valueOf(mime))
                            .data(bytes)
                            .name(safeMediaName(record.originalName()))
                            .build());
                    text.append("\n[图片附件] ").append(record.originalName())
                            .append(" (").append(mime);
                    if (record.width() != null) {
                        text.append(", ").append(record.width()).append('x').append(record.height());
                    }
                    text.append(") — 图片已作为多模态输入随消息提供，请直接理解图片内容。\n");
                }
                catch (Exception e) {
                    text.append("\n[图片附件] ").append(record.originalName())
                            .append(" 读取失败：").append(e.getMessage()).append('\n');
                }
                continue;
            }

            String parsed = parsedText(id);
            if (parsed.isBlank()) {
                text.append("\n[附件] ").append(record.originalName())
                        .append(" 未能提取文本（").append(record.parseSummary()).append("）\n");
                continue;
            }

            int remaining = properties.getMaxInlineCharsTotal() - usedChars;
            if (remaining <= 0) {
                text.append("\n[附件] ").append(record.originalName())
                        .append(" 因上下文长度限制已省略\n");
                continue;
            }
            int limit = Math.min(properties.getMaxInlineCharsPerFile(), remaining);
            boolean truncated = parsed.length() > limit;
            String snippet = truncated ? parsed.substring(0, limit) + "\n...[附件内容已截断]" : parsed;

            text.append("\n\n[附件: ").append(record.originalName())
                    .append(" | ").append(record.contentType())
                    .append(" | ").append(record.parseSummary()).append("]\n")
                    .append(snippet).append('\n');
            usedChars += snippet.length();
        }
        return new AttachmentContext(text.toString(), List.copyOf(media));
    }

    private void writeMetadata(FileRecord record) {
        try {
            Path path = root().resolve(record.id() + ".meta.json");
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(path.toFile(), record);
        }
        catch (IOException e) {
            log.warn("Cannot persist metadata for {}: {}", record.id(), e.getMessage());
        }
    }

    private Path parsedTextPath(String id) {
        return root().resolve(id + ".parsed.txt");
    }

    private Path root() {
        return properties.getDir().toAbsolutePath().normalize();
    }

    private static String cleanName(String name) {
        String original = StringUtils.cleanPath(name == null ? "upload" : name);
        original = original.replace('\\', '/');
        int slash = original.lastIndexOf('/');
        if (slash >= 0) {
            original = original.substring(slash + 1);
        }
        original = original.replaceAll("[\\r\\n\\t]", "_").trim();
        if (original.isBlank() || ".".equals(original) || "..".equals(original)) {
            return "upload";
        }
        return original.length() > 200 ? original.substring(0, 200) : original;
    }

    private static String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "";
        }
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return ext.isBlank() || ext.length() > 12 ? "" : "." + ext;
    }

    private static FileKind detectKind(String extension) {
        return switch (extension) {
            case ".pdf" -> FileKind.PDF;
            case ".docx" -> FileKind.DOCX;
            case ".xlsx", ".xls", ".xlsm" -> FileKind.XLSX;
            case ".png", ".jpg", ".jpeg", ".gif", ".webp", ".bmp", ".tif", ".tiff" -> FileKind.IMAGE;
            case ".txt", ".md", ".markdown", ".csv", ".tsv", ".json", ".yaml", ".yml", ".xml",
                 ".html", ".htm", ".log", ".java", ".js", ".mjs", ".ts", ".tsx", ".jsx", ".py",
                 ".sql", ".sh", ".properties", ".ini", ".toml", ".conf" -> FileKind.TEXT;
            default -> FileKind.OTHER;
        };
    }

    private static String resolveContentType(String extension, FileKind kind, String provided, Path path) {
        String mapped = switch (extension) {
            case ".pdf" -> "application/pdf";
            case ".docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case ".xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case ".xls" -> "application/vnd.ms-excel";
            case ".png" -> "image/png";
            case ".jpg", ".jpeg" -> "image/jpeg";
            case ".gif" -> "image/gif";
            case ".webp" -> "image/webp";
            case ".bmp" -> "image/bmp";
            case ".tif", ".tiff" -> "image/tiff";
            case ".csv" -> "text/csv";
            case ".md" -> "text/markdown";
            case ".json" -> "application/json";
            case ".html", ".htm" -> "text/html";
            default -> null;
        };
        if (mapped != null) {
            return mapped;
        }
        if (kind == FileKind.TEXT) {
            return StringUtils.hasText(provided) ? provided : "text/plain";
        }
        if (StringUtils.hasText(provided) && !"application/octet-stream".equals(provided)) {
            return provided;
        }
        try {
            String probe = Files.probeContentType(path);
            if (StringUtils.hasText(probe)) {
                return probe;
            }
        }
        catch (IOException ignored) {
            // fall through
        }
        return "application/octet-stream";
    }

    private static String normaliseMime(String contentType, String fallback) {
        if (!StringUtils.hasText(contentType) || !contentType.contains("/")) {
            return fallback;
        }
        try {
            MimeType.valueOf(contentType);
            return contentType;
        }
        catch (Exception e) {
            return fallback;
        }
    }

    private static String safeMediaName(String name) {
        String safe = name == null ? "image" : name.replaceAll("[^A-Za-z0-9 ._()\\[\\]-]", "_").trim();
        if (safe.length() > 60) {
            safe = safe.substring(0, 60);
        }
        return safe.isBlank() ? "image" : safe;
    }

    /**
     * Extra context to merge into the user message.
     */
    public record AttachmentContext(String text, List<Media> media) {
    }
}
