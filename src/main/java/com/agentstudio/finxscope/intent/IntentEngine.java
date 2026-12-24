package com.agentstudio.finxscope.intent;

import java.util.List;

import com.agentstudio.finxscope.config.FinXScopeProperties;
import org.springframework.stereotype.Component;

/**
 * Four-stage intent engine: NER -> rewrite -> intent classification -> skill mapping.
 */
@Component
public class IntentEngine {

    private final FinXScopeProperties properties;
    private final QueryRewriter queryRewriter;
    private final IntentClassifier classifier;
    private final IntentTreeStore treeStore;

    public IntentEngine(FinXScopeProperties properties,
                        QueryRewriter queryRewriter,
                        IntentClassifier classifier,
                        IntentTreeStore treeStore) {
        this.properties = properties;
        this.queryRewriter = queryRewriter;
        this.classifier = classifier;
        this.treeStore = treeStore;
    }

    public IntentResult analyze(String message, String context) {
        String original = message == null ? "" : message.trim();
        if (!properties.getIntent().isEnabled()) {
            return new IntentResult(original, original, List.of(),
                    "general_chat", "通用对话", "通用对话", 0.0, List.of(), List.of("intent engine disabled"), true);
        }
        if (original.isEmpty()) {
            return new IntentResult("", "", List.of(),
                    "general_chat", "通用对话", "通用对话", 0.0, List.of(), List.of("empty input"), true);
        }

        QueryRewriter.RewriteResult rewrite = queryRewriter.rewrite(original, context);
        IntentClassifier.Classification classification =
                classifier.classify(rewrite.rewrittenText(), treeStore.current(), rewrite.entities());

        IntentNode node = classification.node();
        String intentId = node == null ? "general_chat" : node.getId();
        String intentName = node == null ? "通用对话" : node.getName();
        String path = classification.path().isBlank() ? intentName : classification.path();

        return new IntentResult(original,
                rewrite.rewrittenText(),
                rewrite.entities(),
                intentId,
                intentName,
                path,
                classification.confidence(),
                classification.skills(),
                classification.reasons(),
                classification.fallback());
    }
}
