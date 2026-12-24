package com.agentstudio.finxscope.config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration of the FinXScope-style agent foundation.
 *
 * <p>All capabilities are local-first: no database, Redis or vector store is required.
 * The structure mirrors the FinXScope runtime capabilities so the storage/runtime
 * adapters can be swapped later (for example STM -> Redis, LTM -> PostgreSQL).</p>
 */
@ConfigurationProperties(prefix = "ai.finxscope")
public class FinXScopeProperties {

    /** Master switch. When false the app falls back to the original AgentService path. */
    private boolean enabled = true;

    /** Runtime data directory (audit jsonl, ltm/profile/todo snapshots). */
    private String dataDir = "./data/finxscope";

    /** Optional file with declarative YAML skills (third layer of the skill system). */
    private String declarativeSkillsFile = "./finxscope/skills.yml";

    private boolean metricsEnabled = true;

    private Intent intent = new Intent();

    private Memory memory = new Memory();

    private Security security = new Security();

    private Audit audit = new Audit();

    private Gateway gateway = new Gateway();

    private Todo todo = new Todo();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getDataDir() {
        return dataDir;
    }

    public void setDataDir(String dataDir) {
        this.dataDir = dataDir;
    }

    public String getDeclarativeSkillsFile() {
        return declarativeSkillsFile;
    }

    public void setDeclarativeSkillsFile(String declarativeSkillsFile) {
        this.declarativeSkillsFile = declarativeSkillsFile;
    }

    public boolean isMetricsEnabled() {
        return metricsEnabled;
    }

    public void setMetricsEnabled(boolean metricsEnabled) {
        this.metricsEnabled = metricsEnabled;
    }

    public Intent getIntent() {
        return intent;
    }

    public void setIntent(Intent intent) {
        this.intent = intent;
    }

    public Memory getMemory() {
        return memory;
    }

    public void setMemory(Memory memory) {
        this.memory = memory;
    }

    public Security getSecurity() {
        return security;
    }

    public void setSecurity(Security security) {
        this.security = security;
    }

    public Audit getAudit() {
        return audit;
    }

    public void setAudit(Audit audit) {
        this.audit = audit;
    }

    public Gateway getGateway() {
        return gateway;
    }

    public void setGateway(Gateway gateway) {
        this.gateway = gateway;
    }

    public Todo getTodo() {
        return todo;
    }

    public void setTodo(Todo todo) {
        this.todo = todo;
    }

    public static class Intent {
        private boolean enabled = true;

        /** Route matched intent to a local skill when the explicit skill is empty. */
        private boolean autoRouteSkill = true;

        /** Editable intent tree file. Falls back to the classpath default if absent. */
        private String treeFile = "./finxscope/intent-tree.yml";

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isAutoRouteSkill() {
            return autoRouteSkill;
        }

        public void setAutoRouteSkill(boolean autoRouteSkill) {
            this.autoRouteSkill = autoRouteSkill;
        }

        public String getTreeFile() {
            return treeFile;
        }

        public void setTreeFile(String treeFile) {
            this.treeFile = treeFile;
        }
    }

    public static class Memory {
        private boolean enabled = true;

        private int stmMaxTurns = 12;

        private int stmMaxChars = 6000;

        private int ltmTopK = 3;

        private double ltmMinScore = 0.05;

        private boolean asyncWrite = true;

        private boolean persist = true;

        /** Max characters injected into the prompt as memory context. */
        private int maxPromptChars = 2600;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getStmMaxTurns() {
            return stmMaxTurns;
        }

        public void setStmMaxTurns(int stmMaxTurns) {
            this.stmMaxTurns = stmMaxTurns;
        }

        public int getStmMaxChars() {
            return stmMaxChars;
        }

        public void setStmMaxChars(int stmMaxChars) {
            this.stmMaxChars = stmMaxChars;
        }

        public int getLtmTopK() {
            return ltmTopK;
        }

        public void setLtmTopK(int ltmTopK) {
            this.ltmTopK = ltmTopK;
        }

        public double getLtmMinScore() {
            return ltmMinScore;
        }

        public void setLtmMinScore(double ltmMinScore) {
            this.ltmMinScore = ltmMinScore;
        }

        public boolean isAsyncWrite() {
            return asyncWrite;
        }

        public void setAsyncWrite(boolean asyncWrite) {
            this.asyncWrite = asyncWrite;
        }

        public boolean isPersist() {
            return persist;
        }

        public void setPersist(boolean persist) {
            this.persist = persist;
        }

        public int getMaxPromptChars() {
            return maxPromptChars;
        }

        public void setMaxPromptChars(int maxPromptChars) {
            this.maxPromptChars = maxPromptChars;
        }
    }

    public static class Security {
        private boolean enabled = true;

        /** NONE | FILTER | REJECT */
        private String mode = "FILTER";

        private boolean blockPromptInjection = true;

        private double blockThreshold = 0.8;

        private List<String> allowedSkills = new ArrayList<>();

        private List<String> deniedSkills = new ArrayList<>();

        /** Per-user skill deny list: userId -> skill names. */
        private Map<String, List<String>> userDeniedSkills = new LinkedHashMap<>();

        private List<String> sensitiveWords = new ArrayList<>();

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getMode() {
            return mode;
        }

        public void setMode(String mode) {
            this.mode = mode;
        }

        public boolean isBlockPromptInjection() {
            return blockPromptInjection;
        }

        public void setBlockPromptInjection(boolean blockPromptInjection) {
            this.blockPromptInjection = blockPromptInjection;
        }

        public double getBlockThreshold() {
            return blockThreshold;
        }

        public void setBlockThreshold(double blockThreshold) {
            this.blockThreshold = blockThreshold;
        }

        public List<String> getAllowedSkills() {
            return allowedSkills;
        }

        public void setAllowedSkills(List<String> allowedSkills) {
            this.allowedSkills = allowedSkills == null ? new ArrayList<>() : allowedSkills;
        }

        public List<String> getDeniedSkills() {
            return deniedSkills;
        }

        public void setDeniedSkills(List<String> deniedSkills) {
            this.deniedSkills = deniedSkills == null ? new ArrayList<>() : deniedSkills;
        }

        public Map<String, List<String>> getUserDeniedSkills() {
            return userDeniedSkills;
        }

        public void setUserDeniedSkills(Map<String, List<String>> userDeniedSkills) {
            this.userDeniedSkills = userDeniedSkills == null ? new LinkedHashMap<>() : userDeniedSkills;
        }

        public List<String> getSensitiveWords() {
            return sensitiveWords;
        }

        public void setSensitiveWords(List<String> sensitiveWords) {
            this.sensitiveWords = sensitiveWords == null ? new ArrayList<>() : sensitiveWords;
        }
    }

    public static class Audit {
        private boolean enabled = true;

        private boolean persist = true;

        private int maxEntries = 500;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isPersist() {
            return persist;
        }

        public void setPersist(boolean persist) {
            this.persist = persist;
        }

        public int getMaxEntries() {
            return maxEntries;
        }

        public void setMaxEntries(int maxEntries) {
            this.maxEntries = maxEntries;
        }
    }

    public static class Gateway {
        private boolean aguiEnabled = true;

        private int maxInputChars = 20000;

        public boolean isAguiEnabled() {
            return aguiEnabled;
        }

        public void setAguiEnabled(boolean aguiEnabled) {
            this.aguiEnabled = aguiEnabled;
        }

        public int getMaxInputChars() {
            return maxInputChars;
        }

        public void setMaxInputChars(int maxInputChars) {
            this.maxInputChars = maxInputChars;
        }
    }

    public static class Todo {
        private boolean enabled = true;

        private boolean persist = true;

        private int maxSteps = 20;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isPersist() {
            return persist;
        }

        public void setPersist(boolean persist) {
            this.persist = persist;
        }

        public int getMaxSteps() {
            return maxSteps;
        }

        public void setMaxSteps(int maxSteps) {
            this.maxSteps = maxSteps;
        }
    }
}
