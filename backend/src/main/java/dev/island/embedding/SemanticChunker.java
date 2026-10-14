package dev.island.embedding;

import dev.island.article.Article;
import java.util.ArrayList;
import java.util.List;

/** Markdown block boundaries first; only oversized blocks need bounded splitting. */
public final class SemanticChunker {
    private static final int TARGET = 600, MAX = 900, OVERLAP = 60;
    private SemanticChunker() {}

    public static List<String> chunks(Article article) {
        List<String> blocks = new ArrayList<>();
        String head = String.join("。", safe(article.title), safe(article.tags), safe(article.excerpt)).trim();
        if (!head.replace("。", "").isBlank()) blocks.add(head);
        StringBuilder block = new StringBuilder();
        boolean fenced = false;
        String fence = "";
        for (String line : safe(article.content).replace("\r\n", "\n").split("\n", -1)) {
            String stripped = line.stripLeading();
            boolean marker = stripped.startsWith("```") || stripped.startsWith("~~~");
            if (marker && !fenced) {
                flush(blocks, block); fenced = true; fence = stripped.substring(0, 3);
            } else if (!fenced && (line.isBlank() || stripped.matches("#{1,6} .*"))) {
                flush(blocks, block);
                if (line.isBlank()) continue;
            }
            if (!block.isEmpty()) block.append('\n');
            block.append(line);
            if (marker && fenced && stripped.startsWith(fence)) {
                // A block's opening marker is its first line.
                if (block.indexOf("\n") >= 0) { flush(blocks, block); fenced = false; }
            }
        }
        flush(blocks, block);
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String text : blocks) {
            if (text.stripLeading().matches("(?s)#{1,6} .*")) flush(result, current);
            if (text.length() > MAX) {
                flush(result, current);
                splitOversized(text, result);
            } else {
                if (!current.isEmpty() && current.length() + text.length() + 2 > TARGET) flush(result, current);
                if (!current.isEmpty()) current.append("\n\n");
                current.append(text);
            }
        }
        flush(result, current);
        return result.isEmpty() ? List.of("空") : List.copyOf(result);
    }

    private static void splitOversized(String text, List<String> result) {
        boolean code = text.startsWith("```") || text.startsWith("~~~");
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + MAX);
            if (end < text.length()) {
                int boundary = -1;
                for (int i = end - 1; i > start + TARGET; i--)
                    if (text.charAt(i) == '\n' || (!code && "。！？.!?".indexOf(text.charAt(i)) >= 0)) { boundary = i + 1; break; }
                if (boundary > start) end = boundary;
                if (end > start && Character.isHighSurrogate(text.charAt(end - 1))) end--;
            }
            result.add(text.substring(start, end));
            if (end == text.length()) break;
            // Overlap only oversized prose; complete blocks/code are never repeated.
            start = code ? end : Math.max(start + 1, end - OVERLAP);
            if (start < text.length() && Character.isLowSurrogate(text.charAt(start))) start++;
        }
    }
    private static void flush(List<String> target, StringBuilder value) {
        if (!value.toString().isBlank()) target.add(value.toString().strip());
        value.setLength(0);
    }
    private static String safe(String value) { return value == null ? "" : value; }
}
