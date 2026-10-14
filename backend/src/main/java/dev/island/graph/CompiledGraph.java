package dev.island.graph;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Immutable compiled graph. {@link #run} returns an {@link Execution} that
 * proceeds in super-steps — enter node, merge its partial update through the
 * schema, checkpoint — until END, a {@link Suspend} interrupt, or the step
 * cap. State snapshots are plain maps, so any {@link GraphEvent.Checkpoint}
 * can seed a fresh run for time-travel/replay.
 */
public final class CompiledGraph {
    private final StateGraph definition;

    CompiledGraph(StateGraph definition) { this.definition = definition; }
    public Map<String, Object> describe() { return definition.describe(); }

    public Execution run(Map<String, Object> input) {
        var unknown = input.keySet().stream().filter(k -> !definition.schema.channels().containsKey(k)).toList();
        if (!unknown.isEmpty()) throw new IllegalStateException("输入包含未声明的状态字段: " + unknown);
        return new Execution(input);
    }
    public Execution run() { return run(Map.of()); }
    /** Replay/time-travel: continue from a checkpoint's post-state and next cursor. */
    public Execution replay(GraphEvent.Checkpoint checkpoint) { return new Execution(checkpoint); }
    /** Restore a persisted run positioned at {@code node}, ready to {@code proceed()}. */
    public Execution restore(Map<String, Object> state, String node) {
        if (!definition.nodes.containsKey(node)) throw new IllegalStateException("恢复到不存在的节点: " + node);
        return new Execution(state, node);
    }
    /** Restore a persisted run suspended at {@code node}, ready to {@code resume(value)}. */
    public Execution restoreSuspended(Map<String, Object> state, String node) {
        var run = restore(state, node);
        run.status = "SUSPENDED"; run.suspendedNode = node;
        return run;
    }

    public final class Execution {
        private Map<String, Object> state;
        private String cursor, status = "READY", suspendedNode;
        private int step;
        private Object suspendedPayload;
        private final List<GraphEvent.Checkpoint> history = new ArrayList<>();

        private Execution(Map<String, Object> input) { state = Map.copyOf(input); cursor = definition.entry; }
        private Execution(Map<String, Object> state, String cursor) { this.state = Map.copyOf(state); this.cursor = cursor; }
        private Execution(GraphEvent.Checkpoint from) { state = from.state(); cursor = from.next(); step = from.step(); }

        public Map<String, Object> state() { return state; }
        public String status() { return status; }
        public Object suspendedPayload() { return suspendedPayload; }
        public String suspendedNode() { return suspendedNode; }
        /** Per-super-step checkpoints; any snapshot can seed a fresh {@link #run}. */
        public List<GraphEvent.Checkpoint> checkpoints() { return List.copyOf(history); }

        public Execution proceed() { return proceed(e -> {}); }
        public Execution proceed(Consumer<GraphEvent> sink) { return drive(null, sink); }
        /** Resume a suspended run; the interrupted node's {@code interrupt()} returns {@code value}. */
        public Execution resume(Object value) { return resume(value, e -> {}); }
        public Execution resume(Object value, Consumer<GraphEvent> sink) {
            if (!status.equals("SUSPENDED")) throw new IllegalStateException("图未处于挂起状态: " + status);
            cursor = suspendedNode;
            suspendedNode = null; suspendedPayload = null;
            return drive(value, sink);
        }

        private Execution drive(Object resumeValue, Consumer<GraphEvent> sink) {
            if (status.equals("DONE") || status.equals("FAILED")) throw new IllegalStateException("图已结束: " + status);
            status = "RUNNING";
            if (step == 0) sink.accept(new GraphEvent.Started(state));
            while (!cursor.equals(StateGraph.END)) {
                GraphNode node = definition.nodes.get(cursor);
                if (node == null) { status = "FAILED"; throw new IllegalStateException("路由到不存在的节点: " + cursor); }
                if (++step > definition.maxSteps) { status = "FAILED"; throw new IllegalStateException("超过最大步数 " + definition.maxSteps); }
                String name = cursor;
                sink.accept(new GraphEvent.NodeEnter(name, step));
                var ctx = new NodeContext(name, step);
                ctx.resumeValue = resumeValue;
                ctx.resumePending = resumeValue != null;
                resumeValue = null; // the resume value feeds only the re-run of the suspended node
                Object result;
                try { result = node.run(state, ctx); }
                catch (Suspend s) {
                    status = "SUSPENDED"; suspendedNode = name; suspendedPayload = s.payload;
                    sink.accept(new GraphEvent.Suspended(name, step, s.payload));
                    return this;
                }
                String goTo = null;
                Map<String, Object> update = Map.of();
                if (result instanceof Command c) { goTo = c.goTo(); update = c.updates() == null ? Map.of() : c.updates(); }
                else if (result instanceof Map<?, ?> m) update = (Map<String, Object>) m;
                else if (result != null) { status = "FAILED"; throw new IllegalStateException("节点返回值必须是 Map 或 Command: " + name); }
                if (!update.isEmpty()) state = definition.schema.apply(state, update);
                sink.accept(new GraphEvent.NodeExit(name, step, update));
                String next = goTo != null ? goTo : definition.edges.containsKey(name) ? definition.edges.get(name) : route(name);
                if (!next.equals(StateGraph.END) && !definition.nodes.containsKey(next)) {
                    status = "FAILED"; throw new IllegalStateException("条件路由指向不存在的节点: " + next);
                }
                var checkpoint = new GraphEvent.Checkpoint(step, name, next, state);
                history.add(checkpoint);
                sink.accept(checkpoint);
                cursor = next;
            }
            status = "DONE";
            sink.accept(new GraphEvent.Finished(state));
            return this;
        }

        private String route(String from) {
            var router = definition.routers.get(from);
            if (router == null) return StateGraph.END;
            String target = router.route(state);
            return target == null ? StateGraph.END : target;
        }
    }
}
