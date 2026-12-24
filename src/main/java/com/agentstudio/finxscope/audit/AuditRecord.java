package com.agentstudio.finxscope.audit;

import java.util.ArrayList;
import java.util.List;

import com.agentstudio.finxscope.intent.FinancialEntity;

/**
 * Full-link audit record for one chat request (decision chain, intent, skill,
 * security checks, tool calls, timing and result).
 */
public class AuditRecord {

    private String traceId = "";
    private String sessionId = "";
    private String userId = "";
    private String channel = "";
    private String startedAt = "";
    private String finishedAt = "";
    private String status = "RUNNING";
    private String input = "";
    private String rewrittenInput = "";
    private String intentId = "";
    private String intentName = "";
    private String intentPath = "";
    private double intentConfidence;
    private String effectiveSkill = "";
    private List<FinancialEntity> entities = new ArrayList<>();
    private String securityAction = "PASS";
    private List<String> securityReasons = new ArrayList<>();
    private int memoryRecalled;
    private List<String> toolCalls = new ArrayList<>();
    private String assistantPreview = "";
    private String error = "";
    private long durationMs;

    public String getTraceId() {
        return traceId;
    }

    public void setTraceId(String traceId) {
        this.traceId = traceId;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public String getChannel() {
        return channel;
    }

    public void setChannel(String channel) {
        this.channel = channel;
    }

    public String getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(String startedAt) {
        this.startedAt = startedAt;
    }

    public String getFinishedAt() {
        return finishedAt;
    }

    public void setFinishedAt(String finishedAt) {
        this.finishedAt = finishedAt;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getInput() {
        return input;
    }

    public void setInput(String input) {
        this.input = input;
    }

    public String getRewrittenInput() {
        return rewrittenInput;
    }

    public void setRewrittenInput(String rewrittenInput) {
        this.rewrittenInput = rewrittenInput;
    }

    public String getIntentId() {
        return intentId;
    }

    public void setIntentId(String intentId) {
        this.intentId = intentId;
    }

    public String getIntentName() {
        return intentName;
    }

    public void setIntentName(String intentName) {
        this.intentName = intentName;
    }

    public String getIntentPath() {
        return intentPath;
    }

    public void setIntentPath(String intentPath) {
        this.intentPath = intentPath;
    }

    public double getIntentConfidence() {
        return intentConfidence;
    }

    public void setIntentConfidence(double intentConfidence) {
        this.intentConfidence = intentConfidence;
    }

    public String getEffectiveSkill() {
        return effectiveSkill;
    }

    public void setEffectiveSkill(String effectiveSkill) {
        this.effectiveSkill = effectiveSkill;
    }

    public List<FinancialEntity> getEntities() {
        return entities;
    }

    public void setEntities(List<FinancialEntity> entities) {
        this.entities = entities == null ? new ArrayList<>() : entities;
    }

    public String getSecurityAction() {
        return securityAction;
    }

    public void setSecurityAction(String securityAction) {
        this.securityAction = securityAction;
    }

    public List<String> getSecurityReasons() {
        return securityReasons;
    }

    public void setSecurityReasons(List<String> securityReasons) {
        this.securityReasons = securityReasons == null ? new ArrayList<>() : securityReasons;
    }

    public int getMemoryRecalled() {
        return memoryRecalled;
    }

    public void setMemoryRecalled(int memoryRecalled) {
        this.memoryRecalled = memoryRecalled;
    }

    public List<String> getToolCalls() {
        return toolCalls;
    }

    public void setToolCalls(List<String> toolCalls) {
        this.toolCalls = toolCalls == null ? new ArrayList<>() : toolCalls;
    }

    public String getAssistantPreview() {
        return assistantPreview;
    }

    public void setAssistantPreview(String assistantPreview) {
        this.assistantPreview = assistantPreview;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(long durationMs) {
        this.durationMs = durationMs;
    }
}
