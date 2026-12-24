package com.agentstudio.finxscope.todo;

public class TodoSubStep {

    private String id = "";
    private String title = "";
    private TodoStatus status = TodoStatus.PENDING;
    private String agent = "";
    private String updatedAt = "";

    public TodoSubStep() {
    }

    public TodoSubStep(String id, String title, String agent, String updatedAt) {
        this.id = id;
        this.title = title;
        this.agent = agent == null ? "" : agent;
        this.updatedAt = updatedAt;
    }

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

    public TodoStatus getStatus() {
        return status;
    }

    public void setStatus(TodoStatus status) {
        this.status = status;
    }

    public String getAgent() {
        return agent;
    }

    public void setAgent(String agent) {
        this.agent = agent;
    }

    public String getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(String updatedAt) {
        this.updatedAt = updatedAt;
    }
}
