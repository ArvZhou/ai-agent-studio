package com.agentstudio.skill;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScriptRunnerTest {

    @TempDir
    Path temp;

    @Test
    void rejectsScriptsOutsideTheScriptsDirectory() throws IOException {
        Path skillDir = temp.resolve("demo");
        Files.createDirectories(skillDir.resolve("scripts"));
        Files.writeString(skillDir.resolve("SKILL.md"), "# Demo\n");
        Files.writeString(skillDir.resolve("scripts/ok.py"), "print('ok')");

        Skill skill = new Skill("demo", "demo", "1.0.0", skillDir, "", "", List.of());
        ScriptRunner runner = new ScriptRunner(new SkillProperties());

        assertThatThrownBy(() -> runner.run(skill, "../SKILL.md", List.of(), 5))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("scripts");
    }

    @Test
    void rejectsUnsupportedScriptTypes() throws IOException {
        Path skillDir = temp.resolve("demo");
        Files.createDirectories(skillDir.resolve("scripts"));
        Files.writeString(skillDir.resolve("scripts/run.rb"), "puts 'hi'");

        Skill skill = new Skill("demo", "demo", "1.0.0", skillDir, "", "", List.of());
        ScriptRunner runner = new ScriptRunner(new SkillProperties());

        assertThatThrownBy(() -> runner.run(skill, "scripts/run.rb", List.of(), 5))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Only");
    }
}
