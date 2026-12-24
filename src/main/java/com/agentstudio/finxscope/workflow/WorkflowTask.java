package com.agentstudio.finxscope.workflow;

/**
 * One executable unit in a FinXScope workflow (LLM call, local skill, tool, sub-agent...).
 */
@FunctionalInterface
public interface WorkflowTask {
    String run(WorkflowContext context) throws Exception;
}
