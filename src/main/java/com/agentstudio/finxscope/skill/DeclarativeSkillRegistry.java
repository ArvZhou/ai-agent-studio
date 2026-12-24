package com.agentstudio.finxscope.skill;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.agentstudio.finxscope.config.FinXScopeProperties;
import com.agentstudio.skill.Skill;
import com.agentstudio.skill.SkillRegistry;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Third layer of the FinXScope skill system: declarative YAML skills.
 * No code needed: name + description + bound tools + content are loaded from
 * ai.finxscope.declarative-skills-file and merged into SkillRegistry.
 */
@Component
public class DeclarativeSkillRegistry {

    private static final Logger log = LoggerFactory.getLogger(DeclarativeSkillRegistry.class);
    private static final String NAME_PATTERN = "[A-Za-z0-9_-]{1,64}";

    private final FinXScopeProperties properties;
    private final SkillRegistry skillRegistry;
    private final Yaml yaml = new Yaml(new SafeConstructor(new LoaderOptions()));

    private volatile int version;
    private volatile int loadedCount;

    public DeclarativeSkillRegistry(FinXScopeProperties properties, SkillRegistry skillRegistry) {
        this.properties = properties;
        this.skillRegistry = skillRegistry;
    }

    @PostConstruct
    public void init() {
        reload();
    }

    public synchronized int reload() {
        Path file = Path.of(properties.getDeclarativeSkillsFile()).toAbsolutePath().normalize();
        Map<String, Skill> loaded = new LinkedHashMap<>();
        if (!Files.isRegularFile(file)) {
            log.debug("Declarative skills file not found: {}", file);
            skillRegistry.setDeclarativeSkills(Map.of());
            loadedCount = 0;
            version++;
            return 0;
        }
        try {
            String content = Files.readString(file, StandardCharsets.UTF_8);
            Object root = yaml.load(content);
            if (root instanceof Map<?, ?> map) {
                Object skillsValue = map.get("skills");
                if (skillsValue instanceof List<?> list) {
                    for (Object item : list) {
                        if (!(item instanceof Map<?, ?> skillMap)) {
                            continue;
                        }
                        try {
                            Skill skill = toSkill(skillMap, file);
                            if (loaded.containsKey(skill.name())) {
                                log.warn("Duplicate declarative skill name '{}', skipped", skill.name());
                                continue;
                            }
                            loaded.put(skill.name(), skill);
                        }
                        catch (Exception e) {
                            log.warn("Invalid declarative skill in {}: {}", file, e.getMessage());
                        }
                    }
                }
            }
        }
        catch (Exception e) {
            log.warn("Failed to load declarative skills from {}: {}", file, e.getMessage());
        }
        skillRegistry.setDeclarativeSkills(loaded);
        loadedCount = loaded.size();
        version++;
        log.info("Loaded {} declarative YAML skill(s) from {} (version {})", loaded.size(), file, version);
        return loaded.size();
    }

    public int size() {
        return loadedCount;
    }

    public int version() {
        return version;
    }

    private Skill toSkill(Map<?, ?> map, Path file) {
        String name = str(map.get("name"), "");
        if (!name.matches(NAME_PATTERN)) {
            throw new IllegalArgumentException("Invalid skill name: " + name);
        }
        String description = str(map.get("description"), "");
        String versionValue = str(map.get("version"), "1.0.0");
        String content = str(map.get("content"), "").strip();
        List<String> tools = new ArrayList<>();
        Object toolsValue = map.get("tools");
        if (toolsValue instanceof List<?> toolList) {
            for (Object tool : toolList) {
                if (tool != null && !String.valueOf(tool).isBlank()) {
                    tools.add(String.valueOf(tool).trim());
                }
            }
        }
        if (content.isEmpty()) {
            content = "# " + name + "\n\n" + description;
        }
        StringBuilder instructions = new StringBuilder(content);
        if (!tools.isEmpty()) {
            instructions.append("\n\n## 关联工具\n");
            for (String tool : tools) {
                instructions.append("- `").append(tool).append("`\n");
            }
        }
        String raw = """
                ---
                name: %s
                description: "%s"
                version: %s
                source: yaml
                tools: [%s]
                ---

                %s
                """.formatted(name, escape(description), versionValue, String.join(", ", tools),
                instructions.toString());
        return new Skill(name, description, versionValue, file, instructions.toString(), raw, List.of());
    }

    private static String str(Object value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? fallback : text;
    }

    private static String escape(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
