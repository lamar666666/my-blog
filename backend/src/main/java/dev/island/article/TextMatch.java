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
