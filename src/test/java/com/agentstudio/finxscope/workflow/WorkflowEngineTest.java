package com.agentstudio.finxscope.workflow;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkflowEngineTest {

    private final WorkflowEngine engine = new WorkflowEngine();

    @Test
    void exposesAllEightStrategies() {
        assertThat(engine.strategies()).containsExactly(
                "SEQUENTIAL", "PARALLEL", "LOOP", "MSGHUB", "DEBATE", "GRAPH", "ROUTING", "SUPERVISOR");
    }

    @Test
    void runsSequentialParallelAndLoop() {
        WorkflowContext sequentialContext = new WorkflowContext("in");
        WorkflowResult sequential = engine.sequential(sequentialContext,
                List.of(ctx -> "A", ctx -> ctx.output() + "B"));
        assertThat(sequential.output()).isEqualTo("AB");
        assertThat(sequential.transcript()).hasSize(2);

        WorkflowContext parallelContext = new WorkflowContext("in");
        WorkflowResult parallel = engine.parallel(parallelContext, List.of(ctx -> "P1", ctx -> "P2"));
        assertThat(parallel.output()).contains("P1").contains("P2");

        AtomicInteger counter = new AtomicInteger();
        WorkflowContext loopContext = new WorkflowContext("in");
        WorkflowResult loop = engine.loop(loopContext, ctx -> {
            int value = counter.incrementAndGet();
            ctx.put("count", value);
            return "value-" + value;
        }, 5, result -> result.equals("value-3"));
        assertThat(loop.output()).isEqualTo("value-3");
        assertThat(loop.transcript()).hasSize(3);
    }

    @Test
    void runsGraphLayerByLayerAndDetectsCycles() {
        Map<String, WorkflowTask> nodes = new LinkedHashMap<>();
        nodes.put("start", ctx -> "s");
        nodes.put("left", ctx -> "l:" + ctx.get("graph.output.start"));
        nodes.put("right", ctx -> "r:" + ctx.get("graph.output.start"));
        nodes.put("join", ctx -> "j:" + ctx.get("graph.output.left") + "+" + ctx.get("graph.output.right"));
        Map<String, List<String>> edges = new LinkedHashMap<>();
        edges.put("start", List.of("left", "right"));
        edges.put("left", List.of("join"));
        edges.put("right", List.of("join"));

        WorkflowResult result = engine.graph(new WorkflowContext("in"), nodes, edges);
        assertThat(result.output()).isEqualTo("j:l:s+r:s");
        assertThat(result.transcript()).hasSize(4);

        assertThatThrownBy(() -> engine.graph(new WorkflowContext("in"),
                Map.of("a", ctx -> "a", "b", ctx -> "b"),
                Map.of("a", List.of("b"), "b", List.of("a"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cycle");
    }

    @Test
    void runsMsgHubDebateRoutingAndSupervisor() {
        Map<String, WorkflowTask> participants = new LinkedHashMap<>();
        participants.put("analyst", ctx -> "analysis");
        participants.put("reviewer", ctx -> "review(" + ctx.get("msghub.input") + ")");
        WorkflowResult hub = engine.msgHub(new WorkflowContext("in"), participants);
        assertThat(hub.output()).contains("analyst: analysis").contains("reviewer:");

        WorkflowResult debate = engine.debate(new WorkflowContext("in"),
                List.of(ctx -> "bull", ctx -> "bear"),
                ctx -> "judge:" + ctx.get("debate.statements"));
        assertThat(debate.output()).contains("judge:").contains("bull").contains("bear");

        WorkflowResult routing = engine.routing(new WorkflowContext("in"),
                ctx -> "math", Map.of("math", ctx -> "42", "chat", ctx -> "hello"));
        assertThat(routing.output()).isEqualTo("42");

        Map<String, WorkflowTask> workers = Map.of(
                "workerA", ctx -> "A-result",
                "workerB", ctx -> "B-result");
        WorkflowResult supervisor = engine.supervisor(new WorkflowContext("in"),
                ctx -> "workerB", workers,
                ctx -> "final:" + ctx.get("supervisor.workerOutput"));
        assertThat(supervisor.output()).isEqualTo("final:B-result");
    }
}
