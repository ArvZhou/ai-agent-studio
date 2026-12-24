package com.agentstudio.skill;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.agentstudio.finxscope.config.FinXScopeModeService;
import com.agentstudio.finxscope.config.FinXScopeProperties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class SkillRegistryTest {

    @TempDir
    Path temp;

    @Test
    void loadsFrontmatterAndDiscoversScripts() throws IOException {
        Path skillDir = temp.resolve("demo-skill");
        Files.createDirectories(skillDir.resolve("scripts"));
        Files.writeString(skillDir.resolve("SKILL.md"), """
                ---
                name: demo-skill
                description: "A demo skill"
                version: 1.2.3
                ---

                # Demo

                Instructions for the model.
                """);
        Files.writeString(skillDir.resolve("scripts/run.py"), "print('hi')");
        Files.writeString(skillDir.resolve("scripts/tool.mjs"), "console.log('hi')");
        Files.writeString(skillDir.resolve("scripts/ignore.txt"), "ignored");

        SkillProperties properties = new SkillProperties();
        properties.setDir(temp);
        SkillRegistry registry = new SkillRegistry(properties, new FinXScopeModeService(new FinXScopeProperties()));
        registry.init();

        assertThat(registry.list()).hasSize(1);
        Skill skill = registry.require("demo-skill");
        assertThat(skill.description()).isEqualTo("A demo skill");
        assertThat(skill.version()).isEqualTo("1.2.3");
        assertThat(skill.instructions()).contains("Instructions for the model.");
        assertThat(skill.scripts())
                .extracting(SkillScript::relativePath)
                .containsExactly("scripts/run.py", "scripts/tool.mjs");
        assertThat(registry.promptIndex()).contains("demo-skill");
    }

    @Test
    void usesDirectoryNameWhenFrontmatterIsMissing() throws IOException {
        Path skillDir = temp.resolve("plain-skill");
        Files.createDirectories(skillDir);
        Files.writeString(skillDir.resolve("SKILL.md"), "# Plain\n\nJust instructions.\n");

        SkillProperties properties = new SkillProperties();
        properties.setDir(temp);
        SkillRegistry registry = new SkillRegistry(properties, new FinXScopeModeService(new FinXScopeProperties()));
        registry.init();

        assertThat(registry.find("plain-skill")).isPresent();
    }

    @Test
    void reloadIncrementsVersion() throws IOException {
        Path skillDir = temp.resolve("one");
        Files.createDirectories(skillDir);
        Files.writeString(skillDir.resolve("SKILL.md"), "# One\n");

        SkillProperties properties = new SkillProperties();
        properties.setDir(temp);
        SkillRegistry registry = new SkillRegistry(properties, new FinXScopeModeService(new FinXScopeProperties()));
        registry.init();

        int version = registry.version();
        assertThat(registry.reload()).isEqualTo(1);
        assertThat(registry.version()).isGreaterThan(version);
    }
}
