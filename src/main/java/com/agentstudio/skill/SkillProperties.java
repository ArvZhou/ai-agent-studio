package com.agentstudio.skill;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ai.skills")
public class SkillProperties {

    /** Directory that contains one sub-directory per skill. Not packaged into the jar. */
    private Path dir = Path.of("./skills");

    private String pythonCommand = "python3";

    private String nodeCommand = "node";

    /** Upper bound for one script execution. */
    private long timeoutSeconds = 60;

    /** Max characters of stdout/stderr returned to the model. */
    private int maxOutputChars = 20000;

    public Path getDir() {
        return dir;
    }

    public void setDir(Path dir) {
        this.dir = dir;
    }

    public String getPythonCommand() {
        return pythonCommand;
    }

    public void setPythonCommand(String pythonCommand) {
        this.pythonCommand = pythonCommand;
    }

    public String getNodeCommand() {
        return nodeCommand;
    }

    public void setNodeCommand(String nodeCommand) {
        this.nodeCommand = nodeCommand;
    }

    public long getTimeoutSeconds() {
        return timeoutSeconds;
    }

    public void setTimeoutSeconds(long timeoutSeconds) {
        this.timeoutSeconds = timeoutSeconds;
    }

    public int getMaxOutputChars() {
        return maxOutputChars;
    }

    public void setMaxOutputChars(int maxOutputChars) {
        this.maxOutputChars = maxOutputChars;
    }
}
