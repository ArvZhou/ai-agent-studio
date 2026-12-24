package com.agentstudio.web;

import java.util.List;
import java.util.Map;

import com.agentstudio.finxscope.skill.DeclarativeSkillRegistry;
import com.agentstudio.skill.ScriptRunner;
import com.agentstudio.skill.Skill;
import com.agentstudio.skill.SkillRegistry;
import com.agentstudio.skill.SkillScript;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/skills")
public class SkillController {

    private final SkillRegistry registry;
    private final ScriptRunner scriptRunner;
    private final DeclarativeSkillRegistry declarativeSkillRegistry;

    public SkillController(SkillRegistry registry,
                           ScriptRunner scriptRunner,
                           DeclarativeSkillRegistry declarativeSkillRegistry) {
        this.registry = registry;
        this.scriptRunner = scriptRunner;
        this.declarativeSkillRegistry = declarativeSkillRegistry;
    }

    @GetMapping
    public List<SkillView> list() {
        return registry.list().stream()
                .map(skill -> new SkillView(skill.name(), skill.description(), skill.version(),
                        skill.scripts().stream()
                                .map(script -> new ScriptView(script.relativePath(), script.type().name()))
                                .toList()))
                .toList();
    }

    @GetMapping("/{name}")
    public SkillDetail detail(@PathVariable String name) {
        Skill skill = registry.require(name);
        return new SkillDetail(skill.name(), skill.description(), skill.version(),
                skill.instructions(), skill.rawText(),
                skill.scripts().stream()
                        .map(script -> new ScriptView(script.relativePath(), script.type().name()))
                        .toList());
    }

    @PostMapping("/reload")
    public Map<String, Object> reload() {
        declarativeSkillRegistry.reload();
        registry.reload();
        int count = registry.list().size();
        return Map.of("count", count, "version", registry.version());
    }

    @PostMapping("/{name}/run")
    public RunScriptResponse run(@PathVariable String name, @RequestBody RunScriptRequest request) {
        Skill skill = registry.require(name);
        ScriptRunner.RunResult result = scriptRunner.run(skill, request.script(), request.args(),
                request.timeoutSeconds());
        return new RunScriptResponse(result.exitCode(), result.output(), result.timedOut(), result.truncated());
    }

    public record ScriptView(String path, String type) {
    }

    public record SkillView(String name, String description, String version, List<ScriptView> scripts) {
    }

    public record SkillDetail(String name, String description, String version, String instructions,
                              String rawText, List<ScriptView> scripts) {
    }

    public record RunScriptRequest(String script, List<String> args, Integer timeoutSeconds) {
        public RunScriptRequest {
            args = args == null ? List.of() : List.copyOf(args);
        }
    }

    public record RunScriptResponse(int exitCode, String output, boolean timedOut, boolean truncated) {
    }
}
