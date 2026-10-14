package dev.island.archipelago;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Shared session memory: typed notes, deduplicated by normalized text, bounded in size. */
public final class Blackboard {
    public enum Section { FACT, RISK, CONSENSUS }
    public record Entry(Section section, String agentId, String text, int round) {}

    private static final int MAX_ENTRIES = 24;
    private static final int MAX_TEXT = 160;
    private final List<Entry> entries = new CopyOnWriteArrayList<>();
    private final Set<String> seen = ConcurrentHashMap.newKeySet();

    public boolean post(Section section, String agentId, String text, int round) {
        if (section == null || text == null) return false;
        String clipped = text.trim();
        if (clipped.isEmpty()) return false;
        if (clipped.length() > MAX_TEXT) clipped = clipped.substring(0, MAX_TEXT);
        String key = normalize(clipped);
        if (key.length() < 4) return false;
        String prefix = section.name() + '|';
        for (String existing : seen) {
            if (!existing.startsWith(prefix)) continue;
            String other = existing.substring(prefix.length());
            if (other.equals(key)) return false;
            if (other.length() >= 12 && key.length() >= 12 && (key.contains(other) || other.contains(key))) return false;
        }
        if (entries.size() >= MAX_ENTRIES || !seen.add(prefix + key)) return false;
        entries.add(new Entry(section, agentId, clipped, round));
        return true;
    }

    public List<Entry> entries() { return List.copyOf(entries); }

    /** Compact snapshot rendered into each agent's prompt context. */
    public String render() {
        StringBuilder out = new StringBuilder();
        for (Entry e : entries) out.append('[').append(label(e.section())).append("] ").append(e.text()).append('\n');
        return out.toString();
    }

    static String label(Section section) {
        return switch (section) { case FACT -> "事实"; case RISK -> "风险"; case CONSENSUS -> "共识"; };
    }

    static String normalize(String text) {
        return text.replaceAll("[\\s\\p{Punct}\\p{IsPunctuation}，。！？、：；「」『』【】（）《》]+", "").toLowerCase();
    }
}
