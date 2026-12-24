package com.agentstudio.finxscope.memory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Structured user profile built on top of long-term memory.
 */
public class UserProfile {

    private String userId = "";
    private Map<String, String> staticAttributes = new LinkedHashMap<>();
    private Map<String, String> dynamicAttributes = new LinkedHashMap<>();
    private List<String> preferences = new ArrayList<>();
    private List<String> tags = new ArrayList<>();
    private String createdAt = "";
    private String updatedAt = "";

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public Map<String, String> getStaticAttributes() {
        return staticAttributes == null ? Map.of() : staticAttributes;
    }

    public void setStaticAttributes(Map<String, String> staticAttributes) {
        this.staticAttributes = staticAttributes == null ? new LinkedHashMap<>() : staticAttributes;
    }

    public Map<String, String> getDynamicAttributes() {
        return dynamicAttributes == null ? Map.of() : dynamicAttributes;
    }

    public void setDynamicAttributes(Map<String, String> dynamicAttributes) {
        this.dynamicAttributes = dynamicAttributes == null ? new LinkedHashMap<>() : dynamicAttributes;
    }

    public List<String> getPreferences() {
        return preferences == null ? List.of() : preferences;
    }

    public void setPreferences(List<String> preferences) {
        this.preferences = preferences == null ? new ArrayList<>() : preferences;
    }

    public List<String> getTags() {
        return tags == null ? List.of() : tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags == null ? new ArrayList<>() : tags;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }

    public String getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(String updatedAt) {
        this.updatedAt = updatedAt;
    }
}
