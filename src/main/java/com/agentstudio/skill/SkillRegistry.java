package com.agentstudio.skill;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import com.agentstudio.finxscope.config.FinXScopeModeService;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Loads skills from a plain directory on disk (default {@code ./skills}).
 * Skills are NOT packaged into the jar, so they can be edited and reloaded at runtime.
 */
@Component
public class SkillRegistry {

    private static final Logger log = LoggerFactory.getLogger(SkillRegistry.class);
    private static final String SKILL_FILE = "SKILL.md";

    private final SkillProperties properties;
    private final FinXScopeModeService modeService;
    private final Yaml yaml = new Yaml(new SafeConstructor(new LoaderOptions()));

    private volatile Map<String, Skill> directorySkills = Map.of();
    private volatile Map<String, Skill> declarativeSkills = Map.of();
    private volatile int version;

    public SkillRegistry(SkillProperties properties, FinXScopeModeService modeService) {
        this.properties = properties;
        this.modeService = modeService;
    }

    @PostConstruct
    public void init() {
        reload();
    }

    /**
     * Scans the skill directory again. Returns the number of skills loaded.
     */
    public synchronized int reload() {
        Path root = properties.getDir().toAbsolutePath().normalize();
        Map<String, Skill> loaded = new LinkedHashMap<>();
        if (!Files.isDirectory(root)) {
            log.warn("Skills directory does not exist: {}", root);
            this.directorySkills = Map.of();
            this.version++;
            return 0;
        }

        try (Stream<Path> children = Files.list(root)) {
            List<Path> skillDirs = children
                    .filter(Files::isDirectory)
                    .filter(dir -> Files.isRegularFile(dir.resolve(SKILL_FILE)))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .toList();

            for (Path dir : skillDirs) {
                try {
                    Skill skill = loadSkill(dir);
                    if (loaded.containsKey(skill.name())) {
                        log.warn("Duplicate skill name '{}' in {}, skipped", skill.name(), dir);
                        continue;
                    }
                    loaded.put(skill.name(), skill);
                }
                catch (Exception e) {
                    log.warn("Failed to load skill from {}: {}", dir, e.getMessage());
                }
            }
        }
        catch (IOException e) {
            log.error("Failed to scan skills directory {}", root, e);
        }

        this.directorySkills = Collections.unmodifiableMap(new LinkedHashMap<>(loaded));
        this.version++;
        log.info("Loaded {} skill(s) from {} (version {})", loaded.size(), root, this.version);
        return loaded.size();
    }

    /**
     * Replaces the declarative YAML skill layer (FinXScope layer 1).
     * Directory skills (SKILL.md, layer 2) take precedence when names collide.
     */
    public synchronized void setDeclarativeSkills(Map<String, Skill> skills) {
        this.declarativeSkills = Collections.unmodifiableMap(new LinkedHashMap<>(
                skills == null ? Map.of() : skills));
        this.version++;
        log.info("Registered {} declarative YAML skill(s) (skill version {})",
                this.declarativeSkills.size(), this.version);
    }

    private Map<String, Skill> allSkills() {
        if (declarativeSkills.isEmpty() || modeService.isNormal()) {
            return directorySkills;
        }
        Map<String, Skill> merged = new LinkedHashMap<>(declarativeSkills);
        // Directory skills (layer 2) override declarative skills with the same name.
        merged.putAll(directorySkills);
        return merged;
    }

    private Skill loadSkill(Path dir) throws IOException {
        Path file = dir.resolve(SKILL_FILE);
        String raw = Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
        Map<String, Object> meta = parseFrontmatter(raw);
        String body = stripFrontmatter(raw);

        String dirName = dir.getFileName().toString();
        String name = stringOrDefault(meta.get("name"), dirName);
        if (!name.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("Invalid skill name: " + name);
        }
        String description = stringOrDefault(meta.get("description"), firstLine(body));
        String version = stringOrDefault(meta.get("version"), "");

        return new Skill(name, description, version, dir.toAbsolutePath().normalize(), body, raw,
                discoverScripts(dir));
    }

    private List<SkillScript> discoverScripts(Path skillDir) throws IOException {
        Path scriptsDir = skillDir.resolve("scripts");
        if (!Files.isDirectory(scriptsDir)) {
            return List.of();
        }
        List<SkillScript> scripts = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(scriptsDir, 6)) {
            walk.filter(Files::isRegularFile)
                    .filter(path -> !isHidden(path))
                    .forEach(path -> {
                        ScriptType type = scriptType(path);
                        if (type == null) {
                            return;
                        }
                        String relative = skillDir.relativize(path).toString().replace('\\', '/');
                        scripts.add(new SkillScript(relative, type));
                    });
        }
        scripts.sort(Comparator.comparing(SkillScript::relativePath));
        return scripts;
    }

    private static boolean isHidden(Path path) {
        String name = path.getFileName().toString();
        return name.startsWith(".") || path.toString().contains("node_modules");
    }

    private static ScriptType scriptType(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".py")) {
            return ScriptType.PYTHON;
        }
        if (name.endsWith(".js") || name.endsWith(".mjs") || name.endsWith(".cjs")) {
            return ScriptType.NODE;
        }
        return null;
    }

    private Map<String, Object> parseFrontmatter(String text) {
        if (!text.startsWith("---\n")) {
            return Map.of();
        }
        int end = text.indexOf("\n---", 4);
        if (end < 0) {
            return Map.of();
        }
        String frontmatter = text.substring(4, end);
        try {
            Object value = yaml.load(frontmatter);
            if (value instanceof Map<?, ?> map) {
                Map<String, Object> result = new LinkedHashMap<>();
                map.forEach((key, val) -> result.put(String.valueOf(key), val));
                return result;
            }
        }
        catch (Exception e) {
            log.warn("Invalid YAML frontmatter: {}", e.getMessage());
        }
        return Map.of();
    }

    private static String stripFrontmatter(String text) {
        if (!text.startsWith("---\n")) {
            return text;
        }
        int end = text.indexOf("\n---", 4);
        if (end < 0) {
            return text;
        }
        int bodyStart = text.indexOf('\n', end + 4);
        return bodyStart >= 0 ? text.substring(bodyStart + 1) : "";
    }

    private static String stringOrDefault(Object value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? fallback : text;
    }

    private static String firstLine(String body) {
        for (String line : body.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                return trimmed.length() > 200 ? trimmed.substring(0, 200) : trimmed;
            }
        }
        return "";
    }

    public List<Skill> list() {
        return List.copyOf(allSkills().values());
    }

    public Optional<Skill> find(String name) {
        return Optional.ofNullable(allSkills().get(name));
    }

    public Skill require(String name) {
        Map<String, Skill> current = allSkills();
        return Optional.ofNullable(current.get(name)).orElseThrow(() -> new IllegalArgumentException(
                "Skill not found: " + name + ". Available: " + String.join(", ", current.keySet())));
    }

    public int version() {
        return version;
    }

    /**
     * Index injected into the agent instruction so that the model knows which skills exist.
     */
    public String promptIndex() {
        Map<String, Skill> current = allSkills();
        if (current.isEmpty()) {
            return "(目前没有可用的本地 skills)";
        }
        StringBuilder sb = new StringBuilder();
        for (Skill skill : current.values()) {
            sb.append("- **").append(skill.name()).append("**");
            if (!skill.description().isBlank()) {
                sb.append(": ").append(skill.description());
            }
            if (!skill.scripts().isEmpty()) {
                sb.append(" | scripts: ");
                sb.append(String.join(", ",
                        skill.scripts().stream().map(SkillScript::relativePath).toList()));
            }
            sb.append('\n');
        }
        return sb.toString();
    }
}
