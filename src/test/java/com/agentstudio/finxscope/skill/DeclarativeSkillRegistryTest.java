package com.agentstudio.finxscope.skill;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.agentstudio.finxscope.config.FinXScopeModeService;
import com.agentstudio.finxscope.config.FinXScopeProperties;
import com.agentstudio.skill.SkillProperties;
import com.agentstudio.skill.SkillRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class DeclarativeSkillRegistryTest {

    @TempDir
    Path temp;

    @Test
    void mergesYamlSkillsWithDirectorySkills() throws IOException {
        Path skillsDir = temp.resolve("skills");
        Path markdownSkill = skillsDir.resolve("local-skill");
        Files.createDirectories(markdownSkill);
        Files.writeString(markdownSkill.resolve("SKILL.md"), """
                ---
                name: local-skill
                description: "Markdown skill"
                version: 1.0.0
                ---

                # Local
                """);

        Path yamlFile = temp.resolve("skills.yml");
        Files.writeString(yamlFile, """
                skills:
                  - name: compliance-note
                    description: "YAML skill"
                    version: 1.0.0
                    tools: [get_time]
                    content: |
                      # Compliance
                      Always include a risk warning.
                """);

        SkillProperties skillProperties = new SkillProperties();
        skillProperties.setDir(skillsDir);
        FinXScopeProperties finxProperties = new FinXScopeProperties();
        finxProperties.setDeclarativeSkillsFile(yamlFile.toString());
        FinXScopeModeService modeService = new FinXScopeModeService(finxProperties);
        SkillRegistry registry = new SkillRegistry(skillProperties, modeService);
        registry.init();

        DeclarativeSkillRegistry declarative = new DeclarativeSkillRegistry(finxProperties, registry);
        declarative.init();

        assertThat(registry.list()).hasSize(2);
        assertThat(registry.find("compliance-note")).isPresent();
        assertThat(registry.require("compliance-note").rawText()).contains("source: yaml").contains("get_time");
        assertThat(registry.promptIndex()).contains("local-skill").contains("compliance-note");
        assertThat(declarative.size()).isEqualTo(1);

        assertThat(declarative.reload()).isEqualTo(1);
        assertThat(registry.list()).hasSize(2);

        // Normal mode only exposes directory skills; FinXScope mode shows all three layers.
        modeService.set(FinXScopeModeService.Mode.NORMAL);
        assertThat(registry.list()).hasSize(1);
        assertThat(registry.find("compliance-note")).isEmpty();
        assertThat(registry.promptIndex()).doesNotContain("compliance-note");

        modeService.set(FinXScopeModeService.Mode.FINXSCOPE);
        assertThat(registry.list()).hasSize(2);
        assertThat(registry.find("compliance-note")).isPresent();
    }
}
