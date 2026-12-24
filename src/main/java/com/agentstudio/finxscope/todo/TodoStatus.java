package com.agentstudio.finxscope.todo;

public enum TodoStatus {
    PENDING,
    IN_PROGRESS,
    COMPLETED,
    CANCELLED,
    BLOCKED;

    public static TodoStatus parse(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Todo status is required");
        }
        try {
            return TodoStatus.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        }
        catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid todo status: " + value
                    + ". Allowed: PENDING, IN_PROGRESS, COMPLETED, CANCELLED, BLOCKED");
        }
    }
}
