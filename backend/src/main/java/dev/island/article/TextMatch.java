package dev.island.article;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class TextMatch {
    private TextMatch() {}

    public static List<Map.Entry<Article, Integer>> ranked(Collection<Article> articles, String query) {
        Set<String> tokens = tokens(query);
        List<Map.Entry<Article, Integer>> result = new ArrayList<>();
        for (Article a : articles) result.add(Map.entry(a, score(a, tokens)));
        result.sort((x, y) -> Integer.compare(y.getValue(), x.getValue()));
        return result;
    }

    public static int score(Article a, Set<String> tokens) {
        int score = 0;
        for (String token : tokens) {
            if (a.title != null && a.title.contains(token)) score += 4;
            if (a.tags != null && a.tags.toLowerCase().contains(token)) score += 3;
            if (a.category != null && a.category.contains(token)) score += 2;
            if (a.excerpt != null && a.excerpt.contains(token)) score += 1;
            if (a.content != null && a.content.contains(token)) score += 1;
        }
        return score;
    }

    private static final Set<String> TECH_VOCAB = Set.of(
            "spring","boot","mvc","security","cloud","data","jpa","web","webflux","batch",
            "mybatis","plus","redis","mysql","postgres","postgresql","docker","k8s","nginx","minio",
            "vue","react","node","js","ts","express","vite","pinia","langchain","langgraph",
            "elastic","elasticsearch","kafka","grpc","graphql","jwt","llm","rag","sse","ci","cd");

    /**
     * Concatenated tech names like "springboot" never match spaced text ("Spring Boot").
     * Emit spaced variants for latin tokens whose split halves are both known tech terms.
     */
    public static List<String> variants(String query) {
        if (query == null) return List.of();
        String lower = query.toLowerCase();
        List<String> out = new ArrayList<>();
        var matcher = java.util.regex.Pattern.compile("[a-z][a-z0-9]{5,}").matcher(lower);
        while (matcher.find()) {
            String token = matcher.group();
            if (TECH_VOCAB.contains(token)) continue;
            for (int i = 1; i < token.length(); i++) {
                String left = token.substring(0, i), right = token.substring(i);
                if (TECH_VOCAB.contains(left) && TECH_VOCAB.contains(right)) {
                    String v = lower.replace(token, left + " " + right).trim();
                    if (!v.equals(lower.trim()) && !out.contains(v)) out.add(v);
                    break;
                }
            }
        }
        return out;
    }

    public static Set<String> tokens(String text) {
        String lower = text.toLowerCase();
        Set<String> tokens = new HashSet<>();
        StringBuilder latin = new StringBuilder();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (Character.isLetterOrDigit(c) && c < 0x2e80) { latin.append(c); continue; }
            if (latin.length() > 1) tokens.add(latin.toString());
            latin.setLength(0);
            if (c >= 0x4e00 && c <= 0x9fff && i + 1 < lower.length() && lower.charAt(i + 1) >= 0x4e00 && lower.charAt(i + 1) <= 0x9fff) tokens.add(lower.substring(i, i + 2));
        }
        if (latin.length() > 1) tokens.add(latin.toString());
        return tokens;
    }
}
