package com.agentstudio.finxscope.todo;

import java.util.ArrayList;
import java.util.List;

public class TodoStep {

    private String id = "";
    private String title = "";
    private String description = "";
    private TodoStatus status = TodoStatus.PENDING;
    private List<TodoSubStep> subSteps = new ArrayList<>();
    private String createdAt = "";
    private String updatedAt = "";

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public TodoStatus getStatus() {
        return status;
    }

    public void setStatus(TodoStatus status) {
        this.status = status;
    }

    public List<TodoSubStep> getSubSteps() {
        return subSteps == null ? List.of() : subSteps;
    }

    public void setSubSteps(List<TodoSubStep> subSteps) {
        this.subSteps = subSteps == null ? new ArrayList<>() : subSteps;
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
