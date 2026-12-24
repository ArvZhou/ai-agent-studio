package com.agentstudio.finxscope.intent;

import java.util.List;

/**
 * Output of the four-stage intent pipeline:
 * NER -> query rewrite -> intent classification -> skill mapping.
 */
public record IntentResult(String originalText,
                           String rewrittenText,
                           List<FinancialEntity> entities,
                           String intentId,
                           String intentName,
                           String intentPath,
                           double confidence,
                           List<String> matchedSkills,
                           List<String> matchReasons,
                           boolean fallback) {

    public IntentResult {
        entities = entities == null ? List.of() : List.copyOf(entities);
        matchedSkills = matchedSkills == null ? List.of() : List.copyOf(matchedSkills);
        matchReasons = matchReasons == null ? List.of() : List.copyOf(matchReasons);
    }
}
