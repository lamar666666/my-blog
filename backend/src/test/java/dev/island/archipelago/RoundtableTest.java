package dev.island.archipelago;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RoundtableTest {
    private static Agent agent(String id, String role) {
        return new Agent(id, id + "·名", "🔹", role, id + " 的人设提示词");
    }
    private static List<Agent> roster() {
        return List.of(agent("beacon", "协调"), agent("drift", "调研"), agent("quill", "执笔"), agent("reef", "评审"));
    }
    /** Scripted model: completions are consumed in speaking order. */
    private static ChatModel scripted(String... replies) {
        ArrayDeque<String> queue = new ArrayDeque<>(List.of(replies));
        return (messages, onDelta) -> {
            String reply = queue.poll();
            assertNotNull(reply, "engine spoke more turns than the script provides");
            for (String chunk : reply.split("(?<=。)")) if (!chunk.isEmpty()) onDelta.accept(chunk);
        };
    }
    private static List<SessionEvent> run(ChatModel model, int maxRounds) {
        List<SessionEvent> events = new ArrayList<>();
        new Roundtable(roster(), model, maxRounds, events::add).discuss("测试议题");
        return events;
    }
    private static List<String> kinds(List<SessionEvent> events) {
        return events.stream().map(e -> e.kind().name()).toList();
    }

    @Test void streamsOnlyVisibleTextAndPostsNotesToBoard() {
        var events = run(scripted(
            "开场白，分工开始。",
            "Vue 生态事实摆在这。\n\n【事实】Java 侧多 Agent 项目稀缺",
            "草案：四角色加黑板。",
            "挑刺：成本会翻倍。\n\n【风险】每轮多次调用，成本高",
            "本轮有分歧但方向已清。【收敛】"), 3);
        var notes = events.stream().filter(e -> e instanceof SessionEvent.Note).map(e -> (SessionEvent.Note) e).toList();
        assertEquals(2, notes.size());
        assertEquals(Blackboard.Section.FACT, notes.get(0).section());
        // Marker text must never reach the visible stream.
        String streamed = events.stream().filter(e -> e instanceof SessionEvent.Delta).map(e -> ((SessionEvent.Delta) e).text()).reduce("", String::concat);
        assertFalse(streamed.contains("【"), "control markers must be held back from visible deltas");
        assertEquals(1, events.stream().filter(e -> e instanceof SessionEvent.Round).count());
        assertEquals("DONE", kinds(events).get(kinds(events).size() - 1));
        var verdict = events.stream().filter(e -> e instanceof SessionEvent.Verdict).map(e -> ((SessionEvent.Verdict) e).text()).findFirst().orElse("");
        assertTrue(verdict.contains("方向已清"));
    }

    @Test void keepsDebatingUntilConcludeOrMaxRounds() {
        // Every review says 【继续】 -> engine must cap at maxRounds.
        var events = run(scripted(
            "开场。", "d1", "q1", "r1", "一轮小结。【继续】",
            "d2", "q2", "r2", "二轮小结。【继续】",
            "d3", "q3", "r3", "三轮小结，强制收尾。【继续】"), 3);
        long rounds = events.stream().filter(e -> e instanceof SessionEvent.Round).count();
        assertEquals(3, rounds);
        // Early conclude ends the session after round 1.
        var early = run(scripted("开场。", "d", "q", "r", "直接给结论。【收敛】"), 5);
        assertEquals(1, early.stream().filter(e -> e instanceof SessionEvent.Round).count());
    }

    @Test void blackboardDeduplicatesNormalizedAndContainedNotes() {
        Blackboard board = new Blackboard();
        assertTrue(board.post(Blackboard.Section.FACT, "drift", "Java 侧多 Agent 项目稀缺", 1));
        assertFalse(board.post(Blackboard.Section.FACT, "quill", "Java侧多agent项目稀缺！", 1));
        assertFalse(board.post(Blackboard.Section.FACT, "reef", "Java 侧多 Agent 项目稀缺，生态几乎全是 Python", 1));
        assertTrue(board.post(Blackboard.Section.RISK, "reef", "Java 侧多 Agent 项目稀缺，生态几乎全是 Python", 1));
        assertEquals(2, board.entries().size());
    }

    @Test void markerParserHoldsBackPartialMarkerTails() {
        assertEquals("正常正文。", "正常正文。".substring(0, MarkerParser.visibleLength("正常正文。")));
        assertEquals(2, MarkerParser.visibleLength("正文【事"));
        assertEquals(0, MarkerParser.visibleLength("【事实】x"));
        var turn = MarkerParser.parse("drift", "发言内容。\n\n【风险】成本高\n【收敛】", 1);
        assertEquals("发言内容。", turn.text());
        assertEquals(MarkerParser.Decision.CONCLUDE, turn.decision());
        assertEquals(1, turn.notes().size());
        assertEquals(Blackboard.Section.RISK, turn.notes().get(0).section());
    }

    @Test void failureSurfacesAsEventNotException() {
        ChatModel broken = (messages, onDelta) -> { throw new IllegalStateException("llm down"); };
        var events = run(broken, 3);
        assertEquals("FAILED", kinds(events).get(kinds(events).size() - 1));
        assertTrue(((SessionEvent.Failed) events.get(events.size() - 1)).reason().contains("llm down"));
    }
}
