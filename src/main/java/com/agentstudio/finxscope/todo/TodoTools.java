package com.agentstudio.finxscope.todo;

import java.util.List;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * Agent-callable TodoList tools (7 standard tools) for long-running tasks.
 */
@Component
public class TodoTools {

    private final TodoListService todoListService;

    public TodoTools(TodoListService todoListService) {
        this.todoListService = todoListService;
    }

    @Tool(name = "create_todo",
            description = "Create a TodoList for a long multi-step task. Use the threadId from "
                    + "[FinXScope 会话上下文]. Steps are executed in order; the first step is activated automatically.")
    public String createTodo(
            @ToolParam(description = "Conversation threadId from [FinXScope 会话上下文]") String threadId,
            @ToolParam(description = "Short title of the task") String title,
            @ToolParam(description = "Ordered list of step titles") List<String> steps) {
        TodoList todo = todoListService.create(threadId, title, steps);
        return render(todo);
    }

    @Tool(name = "get_todo",
            description = "Read the current TodoList and progress of a conversation thread.")
    public String getTodo(
            @ToolParam(description = "Conversation threadId") String threadId) {
        return todoListService.find(threadId).map(this::render)
                .orElse("该会话暂无 TodoList，可使用 create_todo 创建。");
    }

    @Tool(name = "start_todo_step",
            description = "Mark a todo step as IN_PROGRESS. Only one step can be in progress at a time.")
    public String startTodoStep(
            @ToolParam(description = "Conversation threadId") String threadId,
            @ToolParam(description = "Step id such as step-1 (or 1-based index)") String stepId) {
        return render(todoListService.startStep(threadId, stepId));
    }

    @Tool(name = "complete_todo_step",
            description = "Mark a todo step as COMPLETED and automatically activate the next pending step.")
    public String completeTodoStep(
            @ToolParam(description = "Conversation threadId") String threadId,
            @ToolParam(description = "Step id such as step-1 (or 1-based index)") String stepId) {
        return render(todoListService.completeStep(threadId, stepId));
    }

    @Tool(name = "update_todo_step_status",
            description = "Update a todo step status: PENDING, IN_PROGRESS, COMPLETED, CANCELLED or BLOCKED.")
    public String updateTodoStepStatus(
            @ToolParam(description = "Conversation threadId") String threadId,
            @ToolParam(description = "Step id such as step-1") String stepId,
            @ToolParam(description = "New status") String status) {
        return render(todoListService.updateStepStatus(threadId, stepId, status));
    }

    @Tool(name = "add_todo_substep",
            description = "Add a level-2 sub-step under a todo step (for parallel/multi-agent work details).")
    public String addTodoSubStep(
            @ToolParam(description = "Conversation threadId") String threadId,
            @ToolParam(description = "Parent step id such as step-1") String stepId,
            @ToolParam(description = "Sub-step title") String title,
            @ToolParam(description = "Optional agent or owner name", required = false) String agent) {
        return render(todoListService.addSubStep(threadId, stepId, title, agent));
    }

    @Tool(name = "update_todo_substep_status",
            description = "Update a level-2 sub-step status: PENDING, IN_PROGRESS, COMPLETED, CANCELLED or BLOCKED.")
    public String updateTodoSubStepStatus(
            @ToolParam(description = "Conversation threadId") String threadId,
            @ToolParam(description = "Parent step id such as step-1") String stepId,
            @ToolParam(description = "Sub-step id such as step-1-sub-1") String subStepId,
            @ToolParam(description = "New status") String status) {
        return render(todoListService.updateSubStepStatus(threadId, stepId, subStepId, status));
    }

    private String render(TodoList todo) {
        StringBuilder sb = new StringBuilder();
        sb.append("TodoList [").append(todo.getThreadId()).append("] ").append(todo.getTitle()).append('\n');
        for (TodoStep step : todo.getSteps()) {
            sb.append("- [").append(step.getStatus()).append("] ")
                    .append(step.getId()).append(' ').append(step.getTitle()).append('\n');
            for (TodoSubStep subStep : step.getSubSteps()) {
                sb.append("    * [").append(subStep.getStatus()).append("] ")
                        .append(subStep.getId()).append(' ').append(subStep.getTitle());
                if (subStep.getAgent() != null && !subStep.getAgent().isBlank()) {
                    sb.append(" (agent: ").append(subStep.getAgent()).append(')');
                }
                sb.append('\n');
            }
        }
        return sb.toString().trim();
    }
}
