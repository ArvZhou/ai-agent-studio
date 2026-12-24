package com.agentstudio.finxscope.todo;

import java.util.ArrayList;
import java.util.List;

public class TodoList {

    private String threadId = "";
    private String title = "";
    private List<TodoStep> steps = new ArrayList<>();
    private String createdAt = "";
    private String updatedAt = "";

    public String getThreadId() {
        return threadId;
    }

    public void setThreadId(String threadId) {
        this.threadId = threadId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public List<TodoStep> getSteps() {
        return steps == null ? List.of() : steps;
    }

    public void setSteps(List<TodoStep> steps) {
        this.steps = steps == null ? new ArrayList<>() : steps;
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
