package com.agentstudio.skill;

import java.nio.file.Path;

/**
 * A runnable script that lives inside {@code <skill>/scripts/}.
 *
 * @param relativePath path relative to the skill directory, e.g. {@code scripts/calc.py}
 * @param type interpreter to use
 */
public record SkillScript(String relativePath, ScriptType type) {
}
