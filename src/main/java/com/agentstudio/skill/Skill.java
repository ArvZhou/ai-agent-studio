package com.agentstudio.skill;

import java.nio.file.Path;
import java.util.List;

/**
 * A local skill loaded from {@code ./skills/<name>/SKILL.md}.
 *
 * @param name         unique skill name (frontmatter or directory name)
 * @param description  one line description shown to the model
 * @param version      optional version from frontmatter
 * @param directory    absolute skill directory
 * @param instructions markdown body of SKILL.md (frontmatter stripped)
 * @param rawText      full SKILL.md content
 * @param scripts      discoverable scripts under scripts/
 */
public record Skill(String name,
                    String description,
                    String version,
                    Path directory,
                    String instructions,
                    String rawText,
                    List<SkillScript> scripts) {

    public Skill {
        scripts = List.copyOf(scripts);
    }
}
