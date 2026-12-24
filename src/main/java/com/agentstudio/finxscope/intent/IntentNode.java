package com.agentstudio.finxscope.intent;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * One node of the intent tree (multi-level intent classification).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class IntentNode {

    private String id = "";
    private String name = "";
    private String description = "";
    private List<String> keywords = new ArrayList<>();
    private List<String> skills = new ArrayList<>();
    private int priority = 0;
    private boolean enabled = true;
    private List<IntentNode> children = new ArrayList<>();

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public List<String> getKeywords() {
        return keywords == null ? List.of() : keywords;
    }

    public void setKeywords(List<String> keywords) {
        this.keywords = keywords == null ? new ArrayList<>() : keywords;
    }

    public List<String> getSkills() {
        return skills == null ? List.of() : skills;
    }

    public void setSkills(List<String> skills) {
        this.skills = skills == null ? new ArrayList<>() : skills;
    }

    public int getPriority() {
        return priority;
    }

    public void setPriority(int priority) {
        this.priority = priority;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public List<IntentNode> getChildren() {
        return children == null ? List.of() : children;
    }

    public void setChildren(List<IntentNode> children) {
        this.children = children == null ? new ArrayList<>() : children;
    }
}
