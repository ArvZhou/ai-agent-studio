package com.agentstudio.finxscope.intent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.agentstudio.finxscope.config.FinXScopeProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Loads, versions and hot-reloads the intent tree.
 * The file at ai.finxscope.intent.tree-file wins; otherwise the packaged default is used.
 */
@Component
public class IntentTreeStore {

    private static final Logger log = LoggerFactory.getLogger(IntentTreeStore.class);
    private static final String CLASSPATH_DEFAULT = "finxscope/intent-tree.yml";

    private final FinXScopeProperties properties;
    private final ObjectMapper objectMapper;
    private final Yaml yaml = new Yaml(new SafeConstructor(new LoaderOptions()));

    private final Object lock = new Object();
    private final Map<Integer, IntentTreeSnapshot> history = new LinkedHashMap<>();
    private volatile IntentTreeSnapshot current;

    public IntentTreeStore(FinXScopeProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void init() {
        synchronized (lock) {
            IntentTreeDefinition definition = readTreeDefinition();
            List<IntentNode> roots = definition == null ? null : definition.getRoots();
            if (roots == null || roots.isEmpty()) {
                roots = defaultRoots();
            }
            int version = definition != null && definition.getVersion() != null && definition.getVersion() > 0
                    ? definition.getVersion() : 1;
            IntentTreeSnapshot snapshot = new IntentTreeSnapshot(version, Instant.now().toString(),
                    copyAndNormalize(roots));
            this.current = snapshot;
            history.put(version, snapshot);
        }
        log.info("FinXScope intent tree ready (version {}, roots {})",
                current.getVersion(), current.getRoots().size());
    }

    public IntentTreeSnapshot current() {
        return current;
    }

    public List<IntentTreeSnapshot> history() {
        synchronized (lock) {
            return new ArrayList<>(history.values());
        }
    }

    public List<Map<String, Object>> versions() {
        synchronized (lock) {
            List<Map<String, Object>> result = new ArrayList<>();
            for (IntentTreeSnapshot snapshot : history.values()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("version", snapshot.getVersion());
                item.put("updatedAt", snapshot.getUpdatedAt());
                item.put("roots", snapshot.getRoots().size());
                result.add(item);
            }
            return result;
        }
    }

    public IntentTreeSnapshot reload() {
        IntentTreeDefinition definition = readTreeDefinition();
        if (definition == null || definition.getRoots().isEmpty()) {
            throw new IllegalArgumentException("No valid intent tree found in " + treeFile());
        }
        return publish(definition.getRoots());
    }

    public IntentTreeSnapshot update(List<IntentNode> roots) {
        if (roots == null || roots.isEmpty()) {
            throw new IllegalArgumentException("Intent tree must contain at least one root node");
        }
        return publish(roots);
    }

    public IntentTreeSnapshot rollback(int targetVersion) {
        IntentTreeSnapshot target;
        synchronized (lock) {
            target = history.get(targetVersion);
        }
        if (target == null) {
            throw new IllegalArgumentException("Intent tree version not found: " + targetVersion);
        }
        return publish(target.getRoots());
    }

    private IntentTreeSnapshot publish(List<IntentNode> roots) {
        List<IntentNode> normalized = copyAndNormalize(roots);
        validate(normalized);
        IntentTreeSnapshot snapshot;
        synchronized (lock) {
            int nextVersion = current.getVersion() + 1;
            snapshot = new IntentTreeSnapshot(nextVersion, Instant.now().toString(), normalized);
            current = snapshot;
            history.put(nextVersion, snapshot);
        }
        persist(normalized, snapshot.getVersion());
        log.info("FinXScope intent tree updated to version {}", snapshot.getVersion());
        return snapshot;
    }

    private IntentTreeDefinition readTreeDefinition() {
        Path file = treeFile();
        if (Files.isRegularFile(file)) {
            try {
                IntentTreeDefinition definition = parseYaml(Files.readString(file, StandardCharsets.UTF_8));
                if (definition != null && !definition.getRoots().isEmpty()) {
                    return definition;
                }
            }
            catch (Exception e) {
                log.warn("Failed to read intent tree file {}: {}", file, e.getMessage());
            }
        }
        try {
            ClassPathResource resource = new ClassPathResource(CLASSPATH_DEFAULT);
            if (resource.exists()) {
                try (var in = resource.getInputStream()) {
                    return parseYaml(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
        }
        catch (Exception e) {
            log.warn("Failed to read default intent tree: {}", e.getMessage());
        }
        return null;
    }

    private IntentTreeDefinition parseYaml(String content) {
        Object loaded = yaml.load(content);
        if (loaded instanceof Map<?, ?> map) {
            IntentTreeDefinition definition = objectMapper.convertValue(map, IntentTreeDefinition.class);
            if (definition != null && definition.getRoots() != null && !definition.getRoots().isEmpty()) {
                return definition;
            }
        }
        return null;
    }

    private void persist(List<IntentNode> roots, int version) {
        Path file = treeFile();
        try {
            IntentTreeDefinition definition = new IntentTreeDefinition();
            definition.setVersion(version);
            definition.setRoots(roots);
            Map<String, Object> map = objectMapper.convertValue(definition, new TypeReference<>() {
            });
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            String content = "# FinXScope intent tree (hot editable)\n" + yaml.dump(map);
            Files.writeString(file, content, StandardCharsets.UTF_8);
        }
        catch (IOException e) {
            log.warn("Cannot persist intent tree to {}: {}", file, e.getMessage());
        }
    }

    private Path treeFile() {
        return Path.of(properties.getIntent().getTreeFile()).toAbsolutePath().normalize();
    }

    private List<IntentNode> copyAndNormalize(List<IntentNode> roots) {
        List<IntentNode> result = new ArrayList<>();
        for (IntentNode root : roots) {
            if (root != null) {
                result.add(copyNode(root));
            }
        }
        return result;
    }

    private IntentNode copyNode(IntentNode source) {
        IntentNode node = new IntentNode();
        node.setId(source.getId() == null ? "" : source.getId().trim());
        node.setName(source.getName() == null ? "" : source.getName().trim());
        node.setDescription(source.getDescription() == null ? "" : source.getDescription());
        node.setKeywords(new ArrayList<>(source.getKeywords()));
        node.setSkills(new ArrayList<>(source.getSkills()));
        node.setPriority(source.getPriority());
        node.setEnabled(source.isEnabled());
        List<IntentNode> children = new ArrayList<>();
        for (IntentNode child : source.getChildren()) {
            if (child != null) {
                children.add(copyNode(child));
            }
        }
        node.setChildren(children);
        return node;
    }

    private void validate(List<IntentNode> roots) {
        Set<String> ids = new HashSet<>();
        for (IntentNode root : roots) {
            validateNode(root, ids, 0);
        }
    }

    private void validateNode(IntentNode node, Set<String> ids, int depth) {
        if (depth > 6) {
            throw new IllegalArgumentException("Intent tree is too deep (max 6 levels)");
        }
        if (node.getId() == null || node.getId().isBlank()) {
            throw new IllegalArgumentException("Every intent node needs a non-blank id");
        }
        if (!node.getId().matches("[A-Za-z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("Invalid intent id: " + node.getId());
        }
        if (!ids.add(node.getId())) {
            throw new IllegalArgumentException("Duplicate intent id: " + node.getId());
        }
        for (IntentNode child : node.getChildren()) {
            validateNode(child, ids, depth + 1);
        }
    }

    private List<IntentNode> defaultRoots() {
        IntentNode root = new IntentNode();
        root.setId("general_chat");
        root.setName("通用对话");
        root.setDescription("日常问答与通用任务");
        root.setPriority(0);

        IntentNode text = new IntentNode();
        text.setId("text_analysis");
        text.setName("文本统计");
        text.setKeywords(List.of("统计", "字数", "字符数", "词数", "行数", "多少字", "词频"));
        text.setSkills(List.of("text-stats"));
        text.setPriority(10);

        IntentNode math = new IntentNode();
        math.setId("math_calculate");
        math.setName("数学计算");
        math.setKeywords(List.of("计算", "算一下", "表达式", "等于", "求和", "平方", "开方", "sqrt", "百分比"));
        math.setSkills(List.of("calculator"));
        math.setPriority(10);

        root.setChildren(List.of(text, math));
        return List.of(root);
    }
}
