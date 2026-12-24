package com.agentstudio.finxscope.memory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.agentstudio.finxscope.config.FinXScopeProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Long-term memory (LTM): user-scoped structured knowledge with weighted semantic-like
 * recall. This local mode uses CJK bigram / token overlap + time decay; it can be
 * replaced by PostgreSQL + pgvector without changing the MemoryManager interface.
 */
@Component
public class LongTermMemory {

    private static final Logger log = LoggerFactory.getLogger(LongTermMemory.class);
    private static final int MAX_ENTRIES = 1000;
    private static final Pattern ALNUM = Pattern.compile("[a-z0-9]{2,}");
    private static final Pattern CJK = Pattern.compile("[\\u4e00-\\u9fff]+");

    private final FinXScopeProperties properties;
    private final ObjectMapper objectMapper;
    private final CopyOnWriteArrayList<MemoryEntry> entries = new CopyOnWriteArrayList<>();

    public LongTermMemory(FinXScopeProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void load() {
        if (!properties.getMemory().isPersist()) {
            return;
        }
        Path file = storeFile();
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            List<MemoryEntry> loaded = objectMapper.readValue(Files.readString(file, StandardCharsets.UTF_8),
                    new TypeReference<>() {
                    });
            entries.clear();
            entries.addAll(loaded);
            log.info("Loaded {} long-term memory entr{}", entries.size(), entries.size() == 1 ? "y" : "ies");
        }
        catch (Exception e) {
            log.warn("Cannot load long-term memory from {}: {}", file, e.getMessage());
        }
    }

    public synchronized MemoryEntry remember(String userId, String threadId, String content, double importance,
                                             List<String> tags) {
        if (content == null || content.isBlank()) {
            return null;
        }
        String safeUser = userId == null || userId.isBlank() ? "demo-user" : userId;
        String safeContent = content.trim();
        if (safeContent.length() > 1200) {
            safeContent = safeContent.substring(0, 1200);
        }
        double safeImportance = Math.max(0, Math.min(1, importance));
        String normalized = normalize(safeContent);
        entries.removeIf(entry -> safeUser.equals(entry.userId()) && normalize(entry.content()).equals(normalized));
        MemoryEntry entry = new MemoryEntry(
                UUID.randomUUID().toString().replace("-", ""),
                safeUser,
                threadId == null ? "" : threadId,
                safeContent,
                Math.round(safeImportance * 100.0) / 100.0,
                tags == null ? List.of() : tags,
                Instant.now().toString());
        entries.add(entry);
        while (entries.size() > MAX_ENTRIES) {
            entries.remove(0);
        }
        persist();
        return entry;
    }

    public List<RecalledMemory> recall(String userId, String query, int topK, double minScore) {
        if (query == null || query.isBlank() || topK <= 0) {
            return List.of();
        }
        Set<String> queryTokens = tokens(query);
        if (queryTokens.isEmpty()) {
            return List.of();
        }
        Instant now = Instant.now();
        List<RecalledMemory> scored = new ArrayList<>();
        for (MemoryEntry entry : entries) {
            if (userId != null && !userId.isBlank() && !userId.equals(entry.userId())) {
                continue;
            }
            Set<String> entryTokens = tokens(entry.content());
            if (entryTokens.isEmpty()) {
                continue;
            }
            int overlap = 0;
            for (String token : queryTokens) {
                if (entryTokens.contains(token)) {
                    overlap++;
                }
            }
            if (overlap == 0) {
                continue;
            }
            double coverage = overlap / (double) queryTokens.size();
            double density = overlap / Math.sqrt(entryTokens.size());
            double base = 0.7 * coverage + 0.3 * density;
            double decay = timeDecay(entry.createdAt(), now);
            double score = base * decay * (0.7 + 0.3 * entry.importance());
            if (score >= minScore) {
                scored.add(new RecalledMemory(entry, Math.round(score * 10000.0) / 10000.0));
            }
        }
        scored.sort(Comparator.comparingDouble(RecalledMemory::score).reversed());
        return scored.size() <= topK ? List.copyOf(scored) : List.copyOf(scored.subList(0, topK));
    }

    public List<MemoryEntry> entriesFor(String userId) {
        List<MemoryEntry> result = new ArrayList<>();
        for (MemoryEntry entry : entries) {
            if (userId == null || userId.isBlank() || userId.equals(entry.userId())) {
                result.add(entry);
            }
        }
        result.sort(Comparator.comparing(MemoryEntry::createdAt).reversed());
        return result;
    }

    public synchronized void clear(String userId) {
        if (userId == null || userId.isBlank()) {
            entries.clear();
        }
        else {
            entries.removeIf(entry -> userId.equals(entry.userId()));
        }
        persist();
    }

    public int size() {
        return entries.size();
    }

    private void persist() {
        if (!properties.getMemory().isPersist()) {
            return;
        }
        try {
            Path file = storeFile();
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), entries);
        }
        catch (IOException e) {
            log.warn("Cannot persist long-term memory: {}", e.getMessage());
        }
    }

    private Path storeFile() {
        return Path.of(properties.getDataDir()).toAbsolutePath().normalize().resolve("ltm.json");
    }

    private static double timeDecay(String createdAt, Instant now) {
        try {
            Duration age = Duration.between(Instant.parse(createdAt), now);
            double days = Math.max(0, age.toHours() / 24.0);
            return 0.5 + 0.5 * Math.exp(-days / 30.0);
        }
        catch (Exception e) {
            return 1.0;
        }
    }

    static Set<String> tokens(String text) {
        Set<String> tokens = new HashSet<>();
        if (text == null) {
            return tokens;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        Matcher alnum = ALNUM.matcher(lower);
        while (alnum.find()) {
            tokens.add(alnum.group());
        }
        Matcher cjk = CJK.matcher(lower);
        while (cjk.find()) {
            String chunk = cjk.group();
            if (chunk.length() == 1) {
                tokens.add(chunk);
            }
            else {
                for (int i = 0; i < chunk.length() - 1; i++) {
                    tokens.add(chunk.substring(i, i + 2));
                }
            }
        }
        return tokens;
    }

    private static String normalize(String text) {
        return text == null ? "" : text.replaceAll("\\s+", " ").trim();
    }
}
