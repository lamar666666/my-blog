package dev.island.graph;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Declarative graph definition: named nodes, static edges and conditional
 * routers. {@link #compile()} validates structure and returns an immutable,
 * runnable {@link CompiledGraph}.
 */
public final class StateGraph {
    public static final String START = "__start__", END = "__end__";

    final StateSchema schema;
    final Map<String, GraphNode> nodes = new LinkedHashMap<>();
    final Map<String, String> edges = new HashMap<>();
    final Map<String, Router> routers = new HashMap<>();
    final Map<String, Set<String>> routerTargets = new HashMap<>();
    String entry;
    int maxSteps = 50;

    public StateGraph(StateSchema schema) { this.schema = schema; }

    public StateGraph node(String name, GraphNode node) {
        if (nodes.containsKey(name)) throw new IllegalArgumentException("节点重复定义: " + name);
        nodes.put(name,node);
        return this;
    }

    public StateGraph edge(String from, String to) {
        if (routers.containsKey(from)) throw new IllegalArgumentException("节点已有条件边: " + from);
        edges.put(from, to);
        return this;
    }

    /** Conditional edge; {@code targets} optionally declares possible destinations for static validation. */
    public StateGraph conditionalEdge(String from, Router router, String... targets) {
        if (edges.containsKey(from)) throw new IllegalArgumentException("节点已有固定边: " + from);
        routers.put(from, router);
        routerTargets.put(from, Set.of(targets));
        return this;
    }

    public StateGraph entry(String node) { entry = node; return edge(START, node); }
    public StateGraph maxSteps(int limit) { maxSteps = limit; return this; }

    public CompiledGraph compile() {
        if (entry == null) throw new IllegalStateException("缺少入口节点");
        for (var e : edges.entrySet()) checkTarget(e.getKey(), e.getValue());
        for (var e : routerTargets.entrySet()) e.getValue().forEach(t -> checkTarget(e.getKey(), t));
        StateGraph frozen=new StateGraph(schema);
        frozen.nodes.putAll(nodes);frozen.edges.putAll(edges);frozen.routers.putAll(routers);
        routerTargets.forEach((name,targets)->frozen.routerTargets.put(name,Set.copyOf(targets)));
        frozen.entry=entry;frozen.maxSteps=maxSteps;
        return new CompiledGraph(frozen);
    }

    private void checkTarget(String from, String to) {
        if (!to.equals(END) && !nodes.containsKey(to)) throw new IllegalStateException("节点 " + from + " 指向不存在的节点: " + to);
    }

    /** Topology view for debugging/visualization; unreachable nodes are reported, not rejected (Command targets are runtime-dynamic). */
    public Map<String, Object> describe() {
        var reachable = new HashSet<String>();
        var queue = new ArrayDeque<String>(); if (entry != null) queue.add(entry);
        while (!queue.isEmpty()) {
            String n = queue.remove();
            if (!reachable.add(n)) continue;
            String fixed = edges.get(n);
            if (fixed != null && !fixed.equals(END)) queue.add(fixed);
            routerTargets.getOrDefault(n, Set.of()).stream().filter(t -> !t.equals(END)).forEach(queue::add);
        }
        var unreachable = nodes.keySet().stream().filter(n -> !reachable.contains(n)).toList();
        return Map.of("nodes", nodes.keySet(), "edges", edges, "conditional", routers.keySet(), "entry", entry, "unreachable", unreachable);
    }
}
