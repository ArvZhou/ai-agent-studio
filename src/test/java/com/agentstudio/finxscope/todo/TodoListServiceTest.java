package com.agentstudio.finxscope.todo;

import java.nio.file.Path;
import java.util.List;

import com.agentstudio.finxscope.config.FinXScopeProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TodoListServiceTest {

    @TempDir
    Path temp;

    private TodoListService service() {
        FinXScopeProperties properties = new FinXScopeProperties();
        properties.setDataDir(temp.toString());
        properties.getTodo().setPersist(false);
        return new TodoListService(properties, new ObjectMapper());
    }

    @Test
    void enforcesSingleInProgressStepAndAutoActivatesNext() {
        TodoListService service = service();
        TodoList todo = service.create("thread-1", "审批流程", List.of("查询", "校验", "确认"));

        assertThat(todo.getSteps()).hasSize(3);
        assertThat(todo.getSteps().get(0).getStatus()).isEqualTo(TodoStatus.IN_PROGRESS);
        assertThat(todo.getSteps().get(1).getStatus()).isEqualTo(TodoStatus.PENDING);

        assertThatThrownBy(() -> service.startStep("thread-1", "step-2"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Only one step");

        TodoList updated = service.completeStep("thread-1", "step-1");
        assertThat(updated.getSteps().get(0).getStatus()).isEqualTo(TodoStatus.COMPLETED);
        assertThat(updated.getSteps().get(1).getStatus()).isEqualTo(TodoStatus.IN_PROGRESS);
        assertThat(updated.getSteps().get(2).getStatus()).isEqualTo(TodoStatus.PENDING);
    }

    @Test
    void supportsTwoLevelSubStepsAndStatusUpdates() {
        TodoListService service = service();
        service.create("thread-2", "多智能体任务", List.of("调研", "汇总"));
        TodoList withSub = service.addSubStep("thread-2", "step-1", "行情子任务", "market-agent");
        assertThat(withSub.getSteps().get(0).getSubSteps()).hasSize(1);
        String subId = withSub.getSteps().get(0).getSubSteps().get(0).getId();

        TodoList doneSub = service.updateSubStepStatus("thread-2", "step-1", subId, "COMPLETED");
        assertThat(doneSub.getSteps().get(0).getSubSteps().get(0).getStatus()).isEqualTo(TodoStatus.COMPLETED);

        TodoList blocked = service.updateStepStatus("thread-2", "step-1", "BLOCKED");
        assertThat(blocked.getSteps().get(0).getStatus()).isEqualTo(TodoStatus.BLOCKED);
        assertThat(blocked.getSteps().get(1).getStatus()).isEqualTo(TodoStatus.IN_PROGRESS);

        assertThatThrownBy(() -> service.updateStepStatus("thread-2", "step-1", "UNKNOWN"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void persistsTodoListsWhenEnabled() {
        FinXScopeProperties properties = new FinXScopeProperties();
        properties.setDataDir(temp.toString());
        properties.getTodo().setPersist(true);
        TodoListService first = new TodoListService(properties, new ObjectMapper());
        first.create("thread-3", "持久化任务", List.of("A", "B"));

        TodoListService second = new TodoListService(properties, new ObjectMapper());
        second.load();
        assertThat(second.find("thread-3")).isPresent();
        assertThat(second.require("thread-3").getTitle()).isEqualTo("持久化任务");
    }
}
