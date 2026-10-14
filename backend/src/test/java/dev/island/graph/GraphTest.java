package dev.island.graph;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

public class GraphTest {
    static StateSchema schema() {
        return new StateSchema(Map.of(
            "log", StateSchema.append(),
            "value", StateSchema.replace(),
            "flag", StateSchema.replace(),
            "meta", StateSchema.mergeMap()));
    }

    @Test void linearFlowMergesUpdatesThroughReducers() {
        var graph = new StateGraph(schema())
            .node("a", (s, c) -> Map.of("log", "first", "value", 1))
            .node("b", (s, c) -> Map.of("log", List.of("second", "third"), "meta", Map.of("k", "v")))
            .entry("a").edge("a", "b").edge("b", StateGraph.END)
            .compile();
        var run = graph.run().proceed();
        assertEquals("DONE", run.status());
        assertEquals(List.of("first", "second", "third"), run.state().get("log"));
        assertEquals(1, run.state().get("value"));
        assertEquals(Map.of("k", "v"), run.state().get("meta"));
        assertEquals(2, run.checkpoints().size());
        assertEquals("a", run.checkpoints().get(0).node());
    }

    @Test void conditionalEdgeRoutesFromState() {
        var graph = new StateGraph(schema())
            .node("route", (s, c) -> null)
            .node("yes", (s, c) -> Map.of("log", "yes"))
            .node("no", (s, c) -> Map.of("log", "no"))
            .entry("route")
            .conditionalEdge("route", s -> Boolean.TRUE.equals(s.get("flag")) ? "yes" : "no", "yes", "no")
            .edge("yes", StateGraph.END).edge("no", StateGraph.END)
            .compile();
        assertEquals(List.of("yes"), graph.run(Map.of("flag", true)).proceed().state().get("log"));
        assertEquals(List.of("no"), graph.run(Map.of("flag", false)).proceed().state().get("log"));
    }

    @Test void commandOverridesEdgesForDynamicGoto() {
        var graph = new StateGraph(schema())
            .node("a", (s, c) -> Command.go("c", Map.of("log", "jumped")))
            .node("b", (s, c) -> Map.of("log", "skipped"))
            .node("c", (s, c) -> Map.of("log", "landed"))
            .entry("a").edge("a", "b").edge("b", StateGraph.END).edge("c", StateGraph.END)
            .compile();
        assertEquals(List.of("jumped", "landed"), graph.run().proceed().state().get("log"));
    }

    @Test void interruptSuspendsAndResumeFeedsValueBackIntoNode() {
        var events = new ArrayList<GraphEvent>();
        var graph = new StateGraph(schema())
            .node("ask", (s, c) -> {
                String answer = c.interrupt(Map.of("question", "确认继续吗"));
                return Map.of("log", "answer:" + answer);
            })
            .entry("ask").edge("ask", StateGraph.END).compile();
        var run = graph.run().proceed(events::add);
        assertEquals("SUSPENDED", run.status());
        assertEquals("ask", run.suspendedNode());
        assertTrue(events.stream().anyMatch(e -> e instanceof GraphEvent.Suspended s && s.payload().equals(Map.of("question", "确认继续吗"))));
        run.resume("yes", events::add);
        assertEquals("DONE", run.status());
        assertEquals(List.of("answer:yes"), run.state().get("log"));
    }

    @Test void checkpointsAllowReplayFromAnyStep() {
        var graph = new StateGraph(schema())
            .node("a", (s, c) -> Map.of("log", "a", "value", 1))
            .node("b", (s, c) -> Map.of("log", "b", "value", 2))
            .entry("a").edge("a", "b").edge("b", StateGraph.END).compile();
        var first = graph.run().proceed();
        var mid = first.checkpoints().get(0);
        var replayed = graph.replay(mid).proceed();
        assertEquals("DONE", replayed.status());
        assertEquals(List.of("a", "b"), replayed.state().get("log"));
        assertEquals(2, replayed.state().get("value"));
        assertEquals("b", replayed.checkpoints().get(0).node());
    }

    @Test void compileRejectsBrokenTopology() {
        assertThrows(IllegalStateException.class, () -> new StateGraph(schema())
            .node("a", (s, c) -> null).entry("a").edge("a", "ghost").compile());
        var lonely = new StateGraph(schema())
            .node("a", (s, c) -> null).node("lonely", (s, c) -> null)
            .entry("a").edge("a", StateGraph.END).compile();
        assertEquals(List.of("lonely"), lonely.describe().get("unreachable"));
        assertThrows(IllegalStateException.class, () -> new StateGraph(schema()).node("a", (s, c) -> null).compile());
        assertThrows(IllegalStateException.class, () -> new StateGraph(schema())
            .node("a", (s, c) -> null).entry("a").edge("a", StateGraph.END).compile()
            .run(Map.of("evil", 1)));
        var compiled = new StateGraph(schema())
            .node("a", (s, c) -> Map.of("rogue", "field")).entry("a").edge("a", StateGraph.END).compile();
        assertThrows(IllegalStateException.class, () -> compiled.run().proceed());
    }

    @Test void stepCapStopsUnboundedLoops() {
        var graph = new StateGraph(schema())
            .node("loop", (s, c) -> Map.of("log", "again"))
            .entry("loop").edge("loop", "loop").maxSteps(7).compile();
        var run = graph.run();
        var thrown = assertThrows(IllegalStateException.class, run::proceed);
        assertTrue(thrown.getMessage().contains("最大步数"));
        assertEquals("FAILED", run.status());
    }

    @Test void assistantStyleLoopRoutesObservesAndInterrupts() {
        // The assistant's ROUTE → DISPATCH → OBSERVE loop expressed declaratively:
        // planner decides one action, tool node executes, observation loops back,
        // and a confirmation interrupt pauses mid-graph like LangGraph interrupt().
        var graph = new StateGraph(schema())
            .node("route", (s, c) -> (int) s.getOrDefault("value", 0) >= 2
                ? Command.go("finish", Map.of("log", "goal reached"))
                : Command.go("act"))
            .node("act", (s, c) -> {
                if (((List<?>) s.getOrDefault("log", List.of())).isEmpty()) c.interrupt("确认执行第一步");
                int done = (int) s.getOrDefault("value", 0) + 1;
                return Map.of("log", "step " + done, "value", done);
            })
            .node("finish", (s, c) -> Map.of("log", "done"))
            .entry("route").edge("act", "route").edge("finish", StateGraph.END).maxSteps(12)
            .compile();
        var run = graph.run().proceed();
        assertEquals("SUSPENDED", run.status());
        run.resume("confirmed");
        assertEquals("DONE", run.status());
        assertEquals(List.of("step 1", "step 2", "goal reached", "done"), run.state().get("log"));
    }

    @Test void eventsStreamEveryTransition() {
        var events = new ArrayList<GraphEvent>();
        new StateGraph(schema())
            .node("a", (s, c) -> Map.of("log", "x")).entry("a").edge("a", StateGraph.END).compile()
            .run().proceed(events::add);
        var types = events.stream().map(e -> e.getClass().getSimpleName()).toList();
        assertEquals(List.of("Started", "NodeEnter", "NodeExit", "Checkpoint", "Finished"), types);
    }
}
