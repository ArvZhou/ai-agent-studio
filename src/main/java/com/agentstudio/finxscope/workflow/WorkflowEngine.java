package com.agentstudio.finxscope.workflow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;
import java.util.function.Predicate;

import org.springframework.stereotype.Component;

/**
 * Shared workflow execution engine implementing the eight FinXScope orchestration
 * strategies. All strategies share the same context / transcript so permission,
 * audit and memory hooks can be attached uniformly in one place.
 */
@Component
public class WorkflowEngine {

    public List<String> strategies() {
        return Arrays.stream(WorkflowStrategy.values()).map(Enum::name).toList();
    }

    public WorkflowResult sequential(WorkflowContext context, List<WorkflowTask> tasks) {
        long start = System.currentTimeMillis();
        List<String> outputs = new ArrayList<>();
        int index = 0;
        for (WorkflowTask task : tasks) {
            index++;
            String result = runTask(context, "step-" + index, task);
            outputs.add(result);
            context.setOutput(result);
        }
        return finish(WorkflowStrategy.SEQUENTIAL, context, outputs.isEmpty() ? "" : outputs.get(outputs.size() - 1), start);
    }

    public WorkflowResult parallel(WorkflowContext context, List<WorkflowTask> tasks) {
        long start = System.currentTimeMillis();
        List<CompletableFuture<String>> futures = new ArrayList<>();
        int index = 0;
        for (WorkflowTask task : tasks) {
            index++;
            final String name = "parallel-" + index;
            futures.add(CompletableFuture.supplyAsync(() -> runTask(context, name, task)));
        }
        List<String> outputs = new ArrayList<>();
        for (CompletableFuture<String> future : futures) {
            outputs.add(join(future));
        }
        String output = String.join("\n", outputs);
        context.setOutput(output);
        return finish(WorkflowStrategy.PARALLEL, context, output, start);
    }

    public WorkflowResult loop(WorkflowContext context, WorkflowTask task, int maxIterations, Predicate<String> stopCondition) {
        long start = System.currentTimeMillis();
        int limit = Math.max(1, maxIterations);
        String last = "";
        for (int i = 1; i <= limit; i++) {
            last = runTask(context, "loop-" + i, task);
            context.setOutput(last);
            if (stopCondition != null && stopCondition.test(last)) {
                break;
            }
        }
        return finish(WorkflowStrategy.LOOP, context, last, start);
    }

    public WorkflowResult msgHub(WorkflowContext context, Map<String, WorkflowTask> participants) {
        long start = System.currentTimeMillis();
        StringBuilder hub = new StringBuilder();
        for (Map.Entry<String, WorkflowTask> entry : participants.entrySet()) {
            context.put("msghub.input", hub.toString());
            String result = runTask(context, entry.getKey(), entry.getValue());
            hub.append(entry.getKey()).append(": ").append(result).append('\n');
            context.put("msghub.last", result);
        }
        String output = hub.toString().trim();
        context.setOutput(output);
        return finish(WorkflowStrategy.MSGHUB, context, output, start);
    }

    public WorkflowResult debate(WorkflowContext context, List<WorkflowTask> debaters, WorkflowTask judge) {
        long start = System.currentTimeMillis();
        StringBuilder statements = new StringBuilder();
        int index = 0;
        for (WorkflowTask debater : debaters) {
            index++;
            context.put("debate.statements", statements.toString());
            String statement = runTask(context, "debater-" + index, debater);
            statements.append("debater-").append(index).append(": ").append(statement).append('\n');
        }
        context.put("debate.statements", statements.toString());
        String ruling = runTask(context, "judge", judge);
        context.setOutput(ruling);
        return finish(WorkflowStrategy.DEBATE, context, ruling, start);
    }

    public WorkflowResult graph(WorkflowContext context,
                                Map<String, WorkflowTask> nodes,
                                Map<String, List<String>> edges) {
        long start = System.currentTimeMillis();
        Map<String, Integer> indegree = new LinkedHashMap<>();
        Map<String, List<String>> outgoing = new LinkedHashMap<>();
        for (String node : nodes.keySet()) {
            indegree.put(node, 0);
            outgoing.put(node, new ArrayList<>());
        }
        if (edges != null) {
            for (Map.Entry<String, List<String>> edge : edges.entrySet()) {
                String from = edge.getKey();
                if (!nodes.containsKey(from)) {
                    throw new IllegalArgumentException("Graph edge source not found: " + from);
                }
                for (String to : edge.getValue() == null ? List.<String>of() : edge.getValue()) {
                    if (!nodes.containsKey(to)) {
                        throw new IllegalArgumentException("Graph edge target not found: " + to);
                    }
                    outgoing.get(from).add(to);
                    indegree.put(to, indegree.get(to) + 1);
                }
            }
        }

        Map<String, String> outputs = new LinkedHashMap<>();
        List<String> ready = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : indegree.entrySet()) {
            if (entry.getValue() == 0) {
                ready.add(entry.getKey());
            }
        }
        int processed = 0;
        while (!ready.isEmpty()) {
            // All nodes in the current topological layer run in parallel.
            List<String> layer = new ArrayList<>(ready);
            ready.clear();
            List<CompletableFuture<String>> futures = new ArrayList<>();
            for (String node : layer) {
                futures.add(CompletableFuture.supplyAsync(() -> runTask(context, node, nodes.get(node))));
            }
            for (int i = 0; i < layer.size(); i++) {
                String node = layer.get(i);
                String output = join(futures.get(i));
                outputs.put(node, output);
                context.put("graph.output." + node, output);
                processed++;
            }
            for (String node : layer) {
                for (String next : outgoing.get(node)) {
                    int degree = indegree.get(next) - 1;
                    indegree.put(next, degree);
                    if (degree == 0) {
                        ready.add(next);
                    }
                }
            }
        }
        if (processed < nodes.size()) {
            throw new IllegalArgumentException("Workflow graph contains a cycle");
        }
        List<String> terminal = new ArrayList<>();
        for (String node : nodes.keySet()) {
            if (outgoing.get(node).isEmpty()) {
                terminal.add(outputs.getOrDefault(node, ""));
            }
        }
        String output = String.join("\n", terminal);
        context.setOutput(output);
        return finish(WorkflowStrategy.GRAPH, context, output, start);
    }

    public WorkflowResult routing(WorkflowContext context,
                                  Function<WorkflowContext, String> router,
                                  Map<String, WorkflowTask> routes) {
        long start = System.currentTimeMillis();
        String route = router.apply(context);
        WorkflowTask task = routes.get(route);
        if (task == null) {
            throw new IllegalArgumentException("No workflow route found for: " + route);
        }
        context.put("routing.selected", route);
        String output = runTask(context, "route-" + route, task);
        context.setOutput(output);
        return finish(WorkflowStrategy.ROUTING, context, output, start);
    }

    public WorkflowResult supervisor(WorkflowContext context,
                                     Function<WorkflowContext, String> selector,
                                     Map<String, WorkflowTask> workers,
                                     WorkflowTask synthesizer) {
        long start = System.currentTimeMillis();
        String workerName = selector.apply(context);
        WorkflowTask worker = workers.get(workerName);
        if (worker == null) {
            throw new IllegalArgumentException("No workflow worker found for: " + workerName);
        }
        context.put("supervisor.worker", workerName);
        String workerOutput = runTask(context, "worker-" + workerName, worker);
        context.put("supervisor.workerOutput", workerOutput);
        String finalOutput = runTask(context, "supervisor", synthesizer);
        context.setOutput(finalOutput);
        return finish(WorkflowStrategy.SUPERVISOR, context, finalOutput, start);
    }

    private static String runTask(WorkflowContext context, String speaker, WorkflowTask task) {
        try {
            String result = task.run(context);
            String safe = result == null ? "" : result;
            context.record(speaker, safe);
            return safe;
        }
        catch (RuntimeException e) {
            throw e;
        }
        catch (Exception e) {
            throw new IllegalStateException("Workflow task '" + speaker + "' failed: " + e.getMessage(), e);
        }
    }

    private static String join(CompletableFuture<String> future) {
        try {
            return future.join();
        }
        catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException(e.getCause() == null ? e.getMessage() : e.getCause().getMessage(), e);
        }
    }

    private static WorkflowResult finish(WorkflowStrategy strategy, WorkflowContext context, String output, long start) {
        return new WorkflowResult(strategy.name(), output, context.transcript(), context.variables(),
                System.currentTimeMillis() - start);
    }
}
