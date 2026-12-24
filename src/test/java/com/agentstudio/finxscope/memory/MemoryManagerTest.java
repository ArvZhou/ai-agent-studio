package com.agentstudio.finxscope.memory;

import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.agentstudio.finxscope.config.FinXScopeProperties;
import com.agentstudio.finxscope.core.TraceContext;
import com.agentstudio.finxscope.observability.BizLogger;
import com.agentstudio.finxscope.observability.MetricsRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class MemoryManagerTest {

    @TempDir
    Path temp;

    @Test
    void recordsTurnAndInjectsThreeLayerMemoryContext() {
        FinXScopeProperties properties = new FinXScopeProperties();
        properties.setDataDir(temp.toString());
        properties.getMemory().setAsyncWrite(false);
        properties.getMemory().setPersist(false);
        ObjectMapper objectMapper = new ObjectMapper();
        ShortTermMemory stm = new ShortTermMemory(properties);
        LongTermMemory ltm = new LongTermMemory(properties, objectMapper);
        UserProfileService profileService = new UserProfileService(properties, objectMapper);
        MetricsRegistry metrics = new MetricsRegistry(properties);
        BizLogger bizLogger = new BizLogger(objectMapper, properties);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        MemoryManager manager = new MemoryManager(properties, stm, ltm, profileService, metrics, bizLogger, executor);
        try {
            TraceContext trace = new TraceContext("fx-test", "thread-1", "user-1", "test");
            manager.recordTurn("user-1", "thread-1",
                    "我是稳健型投资者，偏好低风险基金，预算 5 万元，关注新能源板块。",
                    "已记录您的偏好，建议关注风险等级匹配的产品。",
                    "finance_research", "", trace);

            assertThat(profileService.summary("user-1")).contains("风险等级=稳健型");
            assertThat(profileService.summary("user-1")).contains("关注:新能源");
            assertThat(ltm.size()).isGreaterThanOrEqualTo(1);

            MemoryContext context = manager.prepareContext("user-1", "thread-1", "新能源基金怎么配置");
            assertThat(context.promptBlock()).contains("[FinXScope 记忆上下文]");
            assertThat(context.promptBlock()).contains("风险等级=稳健型");
            assertThat(context.recalled()).isNotEmpty();
            assertThat(context.recentTurns()).hasSize(2);
        }
        finally {
            executor.shutdownNow();
        }
    }

    @Test
    void compressesEvictedShortTermTurnsIntoSummary() {
        FinXScopeProperties properties = new FinXScopeProperties();
        properties.getMemory().setStmMaxTurns(2);
        properties.getMemory().setStmMaxChars(200);
        ShortTermMemory stm = new ShortTermMemory(properties);

        stm.append("thread-2", "user", "第一轮问题：帮我看看茅台");
        stm.append("thread-2", "assistant", "茅台是贵州茅台");
        stm.append("thread-2", "user", "第二轮问题：那宁德时代呢");
        stm.append("thread-2", "assistant", "宁德时代是动力电池企业");

        ShortTermSnapshot snapshot = stm.snapshot("thread-2");
        assertThat(snapshot.turns()).hasSize(2);
        assertThat(snapshot.summary()).contains("第一轮问题");
        assertThat(snapshot.turns().get(0).content()).isEqualTo("第二轮问题：那宁德时代呢");
    }
}
