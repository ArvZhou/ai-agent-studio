package com.agentstudio.finxscope.intent;

import java.nio.file.Path;
import java.util.List;

import com.agentstudio.finxscope.config.FinXScopeProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class IntentEngineTest {

    @TempDir
    Path temp;

    private IntentEngine engine() {
        FinXScopeProperties properties = new FinXScopeProperties();
        properties.getIntent().setTreeFile(temp.resolve("intent-tree.yml").toString());
        ObjectMapper objectMapper = new ObjectMapper();
        IntentTreeStore store = new IntentTreeStore(properties, objectMapper);
        store.init();
        return new IntentEngine(properties, new QueryRewriter(new EntityExtractor()),
                new IntentClassifier(), store);
    }

    @Test
    void extractsFinancialEntitiesAndRewritesColloquialQuery() {
        IntentEngine engine = engine();

        IntentResult result = engine.analyze("茅台最近咋样", "");

        assertThat(result.rewrittenText()).contains("贵州茅台(600519)").contains("走势");
        assertThat(result.entities())
                .extracting(FinancialEntity::type)
                .contains("COMPANY", "STOCK_CODE");
        assertThat(result.entities())
                .filteredOn(entity -> entity.type().equals("COMPANY"))
                .extracting(FinancialEntity::normalized)
                .containsExactly("贵州茅台(600519)");
        assertThat(result.intentId()).isEqualTo("finance_research");
    }

    @Test
    void mapsIntentToLocalSkill() {
        IntentEngine engine = engine();

        IntentResult math = engine.analyze("帮我算一下 (2+3)*4 等于多少", "");
        assertThat(math.intentId()).isEqualTo("math_calculate");
        assertThat(math.matchedSkills()).contains("calculator");

        IntentResult text = engine.analyze("统计这段文字的字数", "");
        assertThat(text.intentId()).isEqualTo("text_analysis");
        assertThat(text.matchedSkills()).contains("text-stats");
    }

    @Test
    void resolvesPronounFromConversationContext() {
        IntentEngine engine = engine();

        IntentResult result = engine.analyze("它最近走势怎么样", "茅台最近咋样");

        assertThat(result.rewrittenText()).startsWith("贵州茅台(600519)");
        assertThat(result.intentId()).isEqualTo("finance_research");
    }

    @Test
    void fallsBackToGeneralChatWithoutKeywords() {
        IntentEngine engine = engine();

        IntentResult result = engine.analyze("今天天气真好", "");

        assertThat(result.fallback()).isTrue();
        assertThat(result.intentId()).isEqualTo("general_chat");
        assertThat(result.matchedSkills()).isEmpty();
    }

    @Test
    void supportsVersionedIntentTreeUpdateAndRollback() {
        FinXScopeProperties properties = new FinXScopeProperties();
        properties.getIntent().setTreeFile(temp.resolve("tree.yml").toString());
        IntentTreeStore store = new IntentTreeStore(properties, new ObjectMapper());
        store.init();
        assertThat(store.current().getVersion()).isEqualTo(1);

        IntentNode custom = new IntentNode();
        custom.setId("custom");
        custom.setName("自定义意图");
        custom.setKeywords(List.of("自定义"));
        IntentTreeSnapshot updated = store.update(List.of(custom));
        assertThat(updated.getVersion()).isEqualTo(2);
        assertThat(updated.getRoots()).extracting(IntentNode::getId).containsExactly("custom");

        IntentTreeSnapshot rolledBack = store.rollback(1);
        assertThat(rolledBack.getVersion()).isEqualTo(3);
        assertThat(rolledBack.getRoots()).extracting(IntentNode::getId).contains("general_chat");
        assertThat(store.versions()).hasSize(3);

        IntentTreeStore reloaded = new IntentTreeStore(properties, new ObjectMapper());
        reloaded.init();
        assertThat(reloaded.current().getVersion()).isEqualTo(3);
        assertThat(reloaded.current().getRoots()).extracting(IntentNode::getId).contains("general_chat");
    }
}
