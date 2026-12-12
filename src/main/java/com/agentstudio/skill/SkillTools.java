package com.agentstudio.skill;

import java.util.List;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * Tools exposed to the LLM. They are the bridge between the agent and the local skills.
 */
@Component
public class SkillTools {

    private static final int MAX_SKILL_TEXT_CHARS = 20000;

    private final SkillRegistry registry;
    private final ScriptRunner scriptRunner;

    public SkillTools(SkillRegistry registry, ScriptRunner scriptRunner) {
        this.registry = registry;
        this.scriptRunner = scriptRunner;
    }

    @Tool(name = "list_skills",
            description = "List the local skills available in this application. "
                    + "A skill bundles instructions (SKILL.md) and optional python/node scripts. "
                    + "Call this before using a skill you have not seen yet.")
    public String listSkills() {
        List<Skill> skills = registry.list();
        if (skills.isEmpty()) {
            return "No skills are available. Add a directory with a SKILL.md under ./skills and reload.";
        }
        StringBuilder sb = new StringBuilder("Available skills:\n");
        for (Skill skill : skills) {
            sb.append("- ").append(skill.name());
            if (!skill.description().isBlank()) {
                sb.append(" — ").append(skill.description());
            }
            if (!skill.scripts().isEmpty()) {
                sb.append(" (scripts: ");
                sb.append(String.join(", ", skill.scripts().stream().map(SkillScript::relativePath).toList()));
                sb.append(")");
            }
            sb.append('\n');
        }
        sb.append("\nUse read_skill to load a skill's full instructions, then run_skill_script to run its scripts.");
        return sb.toString();
    }

    @Tool(name = "read_skill",
            description = "Read the full SKILL.md instructions of a local skill. "
                    + "Always read a skill before running its scripts, because the document explains "
                    + "the expected arguments, the runtime (python/node) and the output format.")
    public String readSkill(
            @ToolParam(description = "Skill name exactly as returned by list_skills") String name) {
        Skill skill = registry.require(name);
        String text = skill.rawText();
        if (text.length() > MAX_SKILL_TEXT_CHARS) {
            text = text.substring(0, MAX_SKILL_TEXT_CHARS)
                    + "\n\n...[SKILL.md truncated at " + MAX_SKILL_TEXT_CHARS + " characters]";
        }
        return "Skill directory: " + skill.directory() + "\n\n" + text;
    }

    @Tool(name = "run_skill_script",
            description = "Run a python (.py) or node (.js/.mjs/.cjs) script inside a skill's scripts/ directory. "
                    + "Arguments are passed to the script as command line arguments. "
                    + "Returns the exit code, stdout and stderr (merged). "
                    + "Only use scripts that are listed by list_skills / read_skill.")
    public String runSkillScript(
            @ToolParam(description = "Skill name") String skill,
            @ToolParam(description = "Script path relative to the skill directory, e.g. scripts/calc.py") String script,
            @ToolParam(description = "Command line arguments, one entry per argument (optional)",
                    required = false) List<String> args,
            @ToolParam(description = "Timeout in seconds, 1-600 (optional, default 60)",
                    required = false) Integer timeoutSeconds) {
        Skill resolved = registry.require(skill);
        ScriptRunner.RunResult result = scriptRunner.run(resolved, script, args, timeoutSeconds);

        StringBuilder sb = new StringBuilder();
        sb.append("exitCode: ").append(result.exitCode()).append('\n');
        sb.append("timedOut: ").append(result.timedOut()).append('\n');
        sb.append("truncated: ").append(result.truncated()).append('\n');
        sb.append("--- output ---\n");
        sb.append(result.output().isBlank() ? "(no output)" : result.output());
        if (result.timedOut()) {
            sb.append("\n...[process killed after timeout]");
        }
        return sb.toString();
    }
}
