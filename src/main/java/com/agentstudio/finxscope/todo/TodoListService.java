package com.agentstudio.finxscope.todo;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.agentstudio.finxscope.config.FinXScopeProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * TodoList task management with two-level steps (step -> subSteps) and status
 * consistency constraints: only one step can be IN_PROGRESS and completing a step
 * automatically activates the next PENDING step.
 */
@Component
public class TodoListService {

    private static final Logger log = LoggerFactory.getLogger(TodoListService.class);
    private static final String THREAD_ID_PATTERN = "[A-Za-z0-9_-]{1,64}";

    private final FinXScopeProperties properties;
    private final ObjectMapper objectMapper;
    private final Map<String, TodoList> todos = new LinkedHashMap<>();

    public TodoListService(FinXScopeProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void load() {
        if (!properties.getTodo().isPersist()) {
            return;
        }
        Path file = storeFile();
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            List<TodoList> loaded = objectMapper.readValue(Files.readString(file, StandardCharsets.UTF_8),
                    new TypeReference<>() {
                    });
            synchronized (this) {
                for (TodoList todo : loaded) {
                    if (todo != null && todo.getThreadId() != null && !todo.getThreadId().isBlank()) {
                        todos.put(todo.getThreadId(), todo);
                    }
                }
            }
            log.info("Loaded {} todo list(s)", loaded.size());
        }
        catch (Exception e) {
            log.warn("Cannot load todo lists from {}: {}", file, e.getMessage());
        }
    }

    public synchronized TodoList create(String threadId, String title, List<String> stepTitles) {
        if (!properties.getTodo().isEnabled()) {
            throw new IllegalStateException("TodoList is disabled (ai.finxscope.todo.enabled=false)");
        }
        String safeThreadId = requireThreadId(threadId);
        List<String> titles = new ArrayList<>();
        if (stepTitles != null) {
            for (String step : stepTitles) {
                if (step != null && !step.isBlank()) {
                    titles.add(step.trim());
                }
            }
        }
        if (titles.isEmpty()) {
            throw new IllegalArgumentException("At least one todo step is required");
        }
        int maxSteps = Math.max(1, properties.getTodo().getMaxSteps());
        if (titles.size() > maxSteps) {
            throw new IllegalArgumentException("Too many todo steps (max " + maxSteps + ")");
        }
        String now = Instant.now().toString();
        TodoList todo = new TodoList();
        todo.setThreadId(safeThreadId);
        todo.setTitle(title == null || title.isBlank() ? "任务清单" : title.trim());
        todo.setCreatedAt(now);
        todo.setUpdatedAt(now);
        List<TodoStep> steps = new ArrayList<>();
        for (int i = 0; i < titles.size(); i++) {
            TodoStep step = new TodoStep();
            step.setId("step-" + (i + 1));
            step.setTitle(titles.get(i));
            step.setStatus(i == 0 ? TodoStatus.IN_PROGRESS : TodoStatus.PENDING);
            step.setCreatedAt(now);
            step.setUpdatedAt(now);
            steps.add(step);
        }
        todo.setSteps(steps);
        todos.put(safeThreadId, todo);
        persist();
        return todo;
    }

    public synchronized Optional<TodoList> find(String threadId) {
        if (threadId == null || threadId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(todos.get(threadId));
    }

    public synchronized TodoList require(String threadId) {
        return find(threadId).orElseThrow(() ->
                new IllegalArgumentException("No todo list for thread: " + threadId));
    }

    public synchronized List<TodoList> list() {
        return List.copyOf(todos.values());
    }

    public synchronized int count() {
        return todos.size();
    }

    public synchronized boolean delete(String threadId) {
        if (threadId == null) {
            return false;
        }
        boolean removed = todos.remove(threadId) != null;
        if (removed) {
            persist();
        }
        return removed;
    }

    public synchronized TodoList startStep(String threadId, String stepId) {
        TodoList todo = require(threadId);
        TodoStep step = requireStep(todo, stepId);
        if (step.getStatus() == TodoStatus.IN_PROGRESS) {
            return todo;
        }
        if (step.getStatus() == TodoStatus.COMPLETED || step.getStatus() == TodoStatus.CANCELLED) {
            throw new IllegalArgumentException("Cannot start a " + step.getStatus() + " step: " + step.getId());
        }
        for (TodoStep other : todo.getSteps()) {
            if (other.getStatus() == TodoStatus.IN_PROGRESS && !other.getId().equals(step.getId())) {
                throw new IllegalArgumentException(
                        "Only one step can be IN_PROGRESS at a time. Current: " + other.getId());
            }
        }
        step.setStatus(TodoStatus.IN_PROGRESS);
        touch(todo, step);
        persist();
        return todo;
    }

    public synchronized TodoList completeStep(String threadId, String stepId) {
        TodoList todo = require(threadId);
        TodoStep step = requireStep(todo, stepId);
        step.setStatus(TodoStatus.COMPLETED);
        touch(todo, step);
        activateNextIfIdle(todo);
        persist();
        return todo;
    }

    public synchronized TodoList updateStepStatus(String threadId, String stepId, String statusValue) {
        TodoStatus status = TodoStatus.parse(statusValue);
        if (status == TodoStatus.IN_PROGRESS) {
            return startStep(threadId, stepId);
        }
        if (status == TodoStatus.COMPLETED) {
            return completeStep(threadId, stepId);
        }
        TodoList todo = require(threadId);
        TodoStep step = requireStep(todo, stepId);
        step.setStatus(status);
        touch(todo, step);
        if (status == TodoStatus.CANCELLED || status == TodoStatus.BLOCKED) {
            activateNextIfIdle(todo);
        }
        persist();
        return todo;
    }

    public synchronized TodoList addSubStep(String threadId, String stepId, String title, String agent) {
        TodoList todo = require(threadId);
        TodoStep step = requireStep(todo, stepId);
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Sub-step title is required");
        }
        String now = Instant.now().toString();
        TodoSubStep subStep = new TodoSubStep(
                step.getId() + "-sub-" + (step.getSubSteps().size() + 1),
                title.trim(),
                agent,
                now);
        List<TodoSubStep> subSteps = new ArrayList<>(step.getSubSteps());
        subSteps.add(subStep);
        step.setSubSteps(subSteps);
        touch(todo, step);
        persist();
        return todo;
    }

    public synchronized TodoList updateSubStepStatus(String threadId, String stepId, String subStepId, String statusValue) {
        TodoStatus status = TodoStatus.parse(statusValue);
        TodoList todo = require(threadId);
        TodoStep step = requireStep(todo, stepId);
        TodoSubStep target = null;
        for (TodoSubStep subStep : step.getSubSteps()) {
            if (subStep.getId().equals(subStepId)) {
                target = subStep;
                break;
            }
        }
        if (target == null) {
            throw new IllegalArgumentException("Todo sub-step not found: " + subStepId);
        }
        target.setStatus(status);
        target.setUpdatedAt(Instant.now().toString());
        touch(todo, step);
        persist();
        return todo;
    }

    private void activateNextIfIdle(TodoList todo) {
        for (TodoStep step : todo.getSteps()) {
            if (step.getStatus() == TodoStatus.IN_PROGRESS) {
                return;
            }
        }
        for (TodoStep step : todo.getSteps()) {
            if (step.getStatus() == TodoStatus.PENDING) {
                step.setStatus(TodoStatus.IN_PROGRESS);
                step.setUpdatedAt(Instant.now().toString());
                return;
            }
        }
    }

    private static TodoStep requireStep(TodoList todo, String stepId) {
        if (stepId == null || stepId.isBlank()) {
            throw new IllegalArgumentException("Step id is required");
        }
        String key = stepId.trim();
        for (TodoStep step : todo.getSteps()) {
            if (step.getId().equals(key)) {
                return step;
            }
        }
        if (key.matches("\\d+")) {
            int index = Integer.parseInt(key);
            if (index >= 1 && index <= todo.getSteps().size()) {
                return todo.getSteps().get(index - 1);
            }
        }
        throw new IllegalArgumentException("Todo step not found: " + stepId);
    }

    private static void touch(TodoList todo, TodoStep step) {
        String now = Instant.now().toString();
        step.setUpdatedAt(now);
        todo.setUpdatedAt(now);
    }

    private static String requireThreadId(String threadId) {
        if (threadId == null || !threadId.matches(THREAD_ID_PATTERN)) {
            throw new IllegalArgumentException("Invalid threadId: " + threadId);
        }
        return threadId;
    }

    private void persist() {
        if (!properties.getTodo().isPersist()) {
            return;
        }
        try {
            Path file = storeFile();
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), new ArrayList<>(todos.values()));
        }
        catch (IOException e) {
            log.warn("Cannot persist todo lists: {}", e.getMessage());
        }
    }

    private Path storeFile() {
        return Path.of(properties.getDataDir()).toAbsolutePath().normalize().resolve("todos.json");
    }
}
