package com.agentstudio.finxscope.intent;

import java.util.ArrayList;
import java.util.List;

/**
 * Versioned snapshot of the intent tree.
 */
public class IntentTreeSnapshot {

    private int version;
    private String updatedAt = "";
    private List<IntentNode> roots = new ArrayList<>();

    public IntentTreeSnapshot() {
    }

    public IntentTreeSnapshot(int version, String updatedAt, List<IntentNode> roots) {
        this.version = version;
        this.updatedAt = updatedAt;
        this.roots = roots == null ? new ArrayList<>() : roots;
    }

    public int getVersion() {
        return version;
    }

    public void setVersion(int version) {
        this.version = version;
    }

    public String getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(String updatedAt) {
        this.updatedAt = updatedAt;
    }

    public List<IntentNode> getRoots() {
        return roots == null ? List.of() : roots;
    }

    public void setRoots(List<IntentNode> roots) {
        this.roots = roots == null ? new ArrayList<>() : roots;
    }
}
