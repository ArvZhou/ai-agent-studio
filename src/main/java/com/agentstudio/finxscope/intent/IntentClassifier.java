package com.agentstudio.finxscope.intent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.stereotype.Component;

/**
 * Rule-based multi-level intent classifier over the configurable intent tree.
 * Supports multi-skill mapping and priority ordering.
 */
@Component
public class IntentClassifier {

    public Classification classify(String text, IntentTreeSnapshot snapshot, List<FinancialEntity> entities) {
        String haystack = text == null ? "" : text.toLowerCase(Locale.ROOT);
        List<Candidate> candidates = new ArrayList<>();
        List<String> path = new ArrayList<>();
        for (IntentNode root : snapshot.getRoots()) {
            traverse(root, haystack, path, candidates, 0);
        }

        if (candidates.isEmpty()) {
            IntentNode fallback = findFallback(snapshot);
            return new Classification(fallback, fallback == null ? "" : fallback.getName(), 0.25,
                    List.of("no keyword matched"), true, List.of());
        }

        candidates.sort(Comparator
                .comparingDouble(Candidate::score).reversed()
                .thenComparingInt(Candidate::depth).reversed()
                .thenComparing(Comparator.comparingInt((Candidate c) -> c.node().getPriority()).reversed()));

        Candidate best = candidates.get(0);
        double maxScore = best.score();
        Set<String> skills = new LinkedHashSet<>();
        // Multi-intent combination: include high-scoring sibling intents (>= 60% of top score)
        for (Candidate candidate : candidates) {
            if (candidate.score() < maxScore * 0.6) {
                continue;
            }
            if (candidate == best) {
                for (String skill : candidate.node().getSkills()) {
                    if (skill != null && !skill.isBlank()) {
                        skills.add(skill);
                    }
                }
            }
            else {
                for (String skill : candidate.node().getSkills()) {
                    if (skill != null && !skill.isBlank()) {
                        skills.add(skill);
                    }
                }
            }
            if (skills.size() >= 3) {
                break;
            }
        }

        double confidence = Math.min(0.99, 0.45 + 0.15 * Math.min(3, best.hits()));
        if (!entities.isEmpty()) {
            confidence = Math.min(0.99, confidence + 0.05);
        }
        return new Classification(best.node(), best.path(), Math.round(confidence * 100.0) / 100.0,
                best.reasons(), false, List.copyOf(skills));
    }

    private void traverse(IntentNode node, String text, List<String> ancestors, List<Candidate> candidates, int depth) {
        if (node == null || !node.isEnabled()) {
            return;
        }
        List<String> path = new ArrayList<>(ancestors);
        path.add(node.getName().isBlank() ? node.getId() : node.getName());

        int hits = 0;
        double score = 0.0;
        List<String> reasons = new ArrayList<>();
        for (String keyword : node.getKeywords()) {
            if (keyword == null || keyword.isBlank()) {
                continue;
            }
            String normalized = keyword.trim().toLowerCase(Locale.ROOT);
            if (!normalized.isEmpty() && text.contains(normalized)) {
                hits++;
                // Longer keywords are more specific
                score += 1.0 + Math.min(6, normalized.length()) * 0.08;
                reasons.add("keyword:" + keyword.trim());
            }
        }
        if (!node.getName().isBlank() && text.contains(node.getName().toLowerCase(Locale.ROOT))) {
            hits++;
            score += 0.8;
            reasons.add("name:" + node.getName());
        }
        if (hits > 0) {
            score += node.getPriority() * 0.02 + depth * 0.05;
            if (score > 0) {
                candidates.add(new Candidate(node, String.join(" / ", path), score, hits, reasons, depth));
            }
        }
        for (IntentNode child : node.getChildren()) {
            traverse(child, text, path, candidates, depth + 1);
        }
    }

    private IntentNode findFallback(IntentTreeSnapshot snapshot) {
        for (IntentNode root : snapshot.getRoots()) {
            if ("general_chat".equals(root.getId())) {
                return root;
            }
        }
        return snapshot.getRoots().isEmpty() ? null : snapshot.getRoots().get(0);
    }

    private record Candidate(IntentNode node, String path, double score, int hits, List<String> reasons, int depth) {
    }

    public record Classification(IntentNode node,
                                 String path,
                                 double confidence,
                                 List<String> reasons,
                                 boolean fallback,
                                 List<String> skills) {
    }
}
