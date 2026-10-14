package dev.island.archipelago;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits a raw agent completion into visible speech and control markers.
 * Agents end a turn with optional lines like 【事实】…【风险】…【共识】…
 * and the moderator ends a round review with 【继续】 or 【收敛】.
 */
public final class MarkerParser {
    private MarkerParser() {}

    public enum Decision { NONE, CONTINUE, CONCLUDE }
    public record Note(Blackboard.Section section, String text) {}
    public record Turn(String agentId, String text, List<Note> notes, Decision decision) {}

    private static final String[] MARKERS = {"【事实】", "【风险】", "【共识】", "【继续】", "【收敛】", "【黑板】"};
    private static final Pattern LINE = Pattern.compile("【(事实|风险|共识|继续|收敛)】\\s*[:：]?\\s*([^【\\n]*)");

    /** How many characters of {@code text} are safe to display right now (marker prefix held back). */
    public static int visibleLength(String text) {
        int end = text.length();
        for (String marker : MARKERS) {
            int at = text.indexOf(marker);
            if (at >= 0) end = Math.min(end, at);
        }
        for (int len = Math.min(3, end); len > 0; len--) {
            String tail = text.substring(end - len, end);
            if (isMarkerPrefix(tail)) { end -= len; break; }
        }
        return end;
    }

    private static boolean isMarkerPrefix(String tail) {
        if (!tail.startsWith("【")) return false;
        for (String marker : MARKERS) if (marker.length() > tail.length() && marker.startsWith(tail)) return true;
        return false;
    }

    public static Turn parse(String agentId, String raw, int round) {
        String text = raw.substring(0, visibleLength(raw)).trim();
        List<Note> notes = new ArrayList<>();
        Decision decision = Decision.NONE;
        Matcher m = LINE.matcher(raw);
        while (m.find()) {
            String body = m.group(2).trim();
            switch (m.group(1)) {
                case "事实" -> { if (!body.isEmpty()) notes.add(new Note(Blackboard.Section.FACT, body)); }
                case "风险" -> { if (!body.isEmpty()) notes.add(new Note(Blackboard.Section.RISK, body)); }
                case "共识" -> { if (!body.isEmpty()) notes.add(new Note(Blackboard.Section.CONSENSUS, body)); }
                case "继续" -> decision = Decision.CONTINUE;
                case "收敛" -> decision = Decision.CONCLUDE;
                default -> { }
            }
        }
        return new Turn(agentId, text, List.copyOf(notes), decision);
    }
}
