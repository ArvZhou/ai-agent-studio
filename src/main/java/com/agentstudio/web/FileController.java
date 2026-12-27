package com.agentstudio.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.agentstudio.file.FileKind;
import com.agentstudio.file.FileRecord;
import com.agentstudio.file.FileStorageService;
import com.agentstudio.file.FileView;
import com.agentstudio.rag.RagService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/files")
public class FileController {

    private static final Logger log = LoggerFactory.getLogger(FileController.class);

    private final FileStorageService storage;
    private final RagService ragService;

    public FileController(FileStorageService storage, RagService ragService) {
        this.storage = storage;
        this.ragService = ragService;
    }

    @PostMapping
    public List<FileView> upload(@RequestParam("files") MultipartFile[] files) {
        if (files == null || files.length == 0) {
            throw new IllegalArgumentException("No files uploaded");
        }
        List<FileView> result = new ArrayList<>();
        for (MultipartFile file : files) {
            FileView view = storage.store(file);
            result.add(view);
            indexForRag(view);
        }
        return result;
    }

    private void indexForRag(FileView view) {
        if (!ragService.isEnabled() || !ragService.isAutoIndexUploads()) {
            return;
        }
        if (view.kind() == FileKind.IMAGE) {
            return;
        }
        try {
            String text = storage.parsedText(view.id());
            if (text == null || text.isBlank()) {
                return;
            }
            ragService.index(view.name(), text, Map.of("fileId", view.id()));
        }
        catch (Exception e) {
            log.warn("Failed to index uploaded file for RAG ({}): {}", view.name(), e.getMessage());
        }
    }

    @GetMapping
    public List<FileView> list() {
        return storage.list();
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable String id) {
        FileRecord record = storage.find(id)
                .orElseThrow(() -> new IllegalArgumentException("File not found: " + id));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("file", storage.view(record));
        payload.put("text", storage.parsedText(id));
        return payload;
    }

    @GetMapping("/{id}/raw")
    public ResponseEntity<Resource> raw(@PathVariable String id) throws IOException {
        FileRecord record = storage.find(id)
                .orElseThrow(() -> new IllegalArgumentException("File not found: " + id));
        Path path = storage.rawPath(record);
        if (!Files.isRegularFile(path)) {
            throw new IllegalArgumentException("File is no longer available on disk");
        }
        MediaType mediaType;
        try {
            mediaType = MediaType.parseMediaType(record.contentType());
        }
        catch (Exception e) {
            mediaType = MediaType.APPLICATION_OCTET_STREAM;
        }
        String fileName = record.storedName().replace("\"", "");
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + fileName + "\"")
                .body(new FileSystemResource(path));
    }
}
