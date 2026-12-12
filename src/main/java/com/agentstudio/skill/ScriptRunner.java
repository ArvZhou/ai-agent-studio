package com.agentstudio.skill;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Executes Python / Node scripts that belong to a skill.
 *
 * <p>Safety measures: only files inside {@code <skill>/scripts} can be executed,
 * symlinks escaping the directory are rejected, execution is time limited and
 * output is truncated before being handed back to the model.</p>
 */
@Component
public class ScriptRunner {

    private static final Logger log = LoggerFactory.getLogger(ScriptRunner.class);

    private final SkillProperties properties;

    public ScriptRunner(SkillProperties properties) {
        this.properties = properties;
    }

    public RunResult run(Skill skill, String scriptRelativePath, List<String> args, Integer timeoutSeconds) {
        if (scriptRelativePath == null || scriptRelativePath.isBlank()) {
            throw new IllegalArgumentException("script is required, e.g. scripts/calc.py");
        }
        Path skillDir = skill.directory().toAbsolutePath().normalize();
        Path scriptsDir = skillDir.resolve("scripts").normalize();
        if (!Files.isDirectory(scriptsDir)) {
            throw new IllegalArgumentException("Skill '" + skill.name() + "' has no scripts/ directory");
        }

        Path requested = skillDir.resolve(scriptRelativePath).normalize();
        if (!requested.startsWith(scriptsDir)) {
            throw new IllegalArgumentException("Script must live inside " + skill.name() + "/scripts/");
        }
        if (!Files.isRegularFile(requested)) {
            throw new IllegalArgumentException("Script not found: " + scriptRelativePath);
        }

        Path script;
        Path realScripts;
        try {
            script = requested.toRealPath();
            realScripts = scriptsDir.toRealPath();
        }
        catch (IOException e) {
            throw new IllegalArgumentException("Cannot resolve script: " + scriptRelativePath, e);
        }
        if (!script.startsWith(realScripts)) {
            throw new IllegalArgumentException("Script escapes the skill scripts directory");
        }

        ScriptType type = typeOf(script.getFileName().toString());
        List<String> command = new ArrayList<>();
        command.add(type == ScriptType.PYTHON ? properties.getPythonCommand() : properties.getNodeCommand());
        command.add(script.toString());
        command.addAll(sanitizeArgs(args));

        long timeout = clamp(timeoutSeconds == null ? properties.getTimeoutSeconds() : timeoutSeconds, 1, 600);
        log.info("Running skill script: {}", String.join(" ", command));

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(skillDir.toFile());
        pb.redirectErrorStream(true);
        pb.environment().put("PYTHONUNBUFFERED", "1");
        pb.environment().put("SKILL_NAME", skill.name());
        pb.environment().put("SKILL_DIR", skillDir.toString());

        Process process;
        try {
            process = pb.start();
        }
        catch (IOException e) {
            throw new IllegalStateException(
                    "Cannot start interpreter '" + command.get(0)
                            + "'. Make sure it is installed and on PATH (see ai.skills.python-command / node-command).",
                    e);
        }

        StringBuilder output = new StringBuilder();
        boolean[] truncated = {false};
        int maxChars = properties.getMaxOutputChars();
        Thread reader = new Thread(() -> readOutput(process, output, truncated, maxChars), "skill-script-reader");
        reader.setDaemon(true);
        reader.start();

        boolean finished;
        try {
            finished = process.waitFor(timeout, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(3, TimeUnit.SECONDS);
            }
            reader.join(2000);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IllegalStateException("Script execution interrupted", e);
        }

        int exitCode = -1;
        if (finished) {
            exitCode = process.exitValue();
        }
        return new RunResult(exitCode, output.toString(), !finished, truncated[0]);
    }

    private void readOutput(Process process, StringBuilder output, boolean[] truncated, int maxChars) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            char[] buffer = new char[4096];
            int read;
            while ((read = reader.read(buffer)) != -1) {
                synchronized (output) {
                    int remaining = maxChars - output.length();
                    if (remaining > 0) {
                        output.append(buffer, 0, Math.min(read, remaining));
                    }
                    if (read > remaining) {
                        truncated[0] = true;
                    }
                }
            }
        }
        catch (IOException e) {
            log.debug("Script output stream closed: {}", e.getMessage());
        }
    }

    private static List<String> sanitizeArgs(List<String> args) {
        if (args == null || args.isEmpty()) {
            return List.of();
        }
        if (args.size() > 32) {
            throw new IllegalArgumentException("Too many arguments (max 32)");
        }
        List<String> result = new ArrayList<>();
        int total = 0;
        for (String arg : args) {
            if (arg == null) {
                continue;
            }
            if (arg.length() > 4000) {
                throw new IllegalArgumentException("Argument too long (max 4000 chars)");
            }
            total += arg.length();
            if (total > 12000) {
                throw new IllegalArgumentException("Arguments too long in total (max 12000 chars)");
            }
            result.add(arg);
        }
        return result;
    }

    private static ScriptType typeOf(String fileName) {
        String name = fileName.toLowerCase();
        if (name.endsWith(".py")) {
            return ScriptType.PYTHON;
        }
        if (name.endsWith(".js") || name.endsWith(".mjs") || name.endsWith(".cjs")) {
            return ScriptType.NODE;
        }
        throw new IllegalArgumentException("Only .py, .js, .mjs and .cjs scripts are supported");
    }

    private static long clamp(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }

    public record RunResult(int exitCode, String output, boolean timedOut, boolean truncated) {
    }
}
