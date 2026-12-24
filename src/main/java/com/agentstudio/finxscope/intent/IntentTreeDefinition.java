package com.agentstudio.finxscope.intent;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Editable intent tree configuration (YAML / REST payload).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class IntentTreeDefinition {

    /** Documented version in the YAML file; runtime versions are managed by IntentTreeStore. */
    private Integer version;

    private List<IntentNode> roots = new ArrayList<>();

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public List<IntentNode> getRoots() {
        return roots == null ? List.of() : roots;
    }

    public void setRoots(List<IntentNode> roots) {
        this.roots = roots == null ? new ArrayList<>() : roots;
    }
}
