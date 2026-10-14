package dev.island.graph;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BinaryOperator;

/**
 * Declares the channels of a graph state and how each channel merges node
 * updates. Keys absent from the schema are rejected, so a node can never
 * silently write state the graph does not know about.
 */
public record StateSchema(Map<String, BinaryOperator<Object>> channels) {
    public StateSchema { channels = Map.copyOf(channels); }

    /** Last write wins; the default for undeclared merging behaviour. */
    public static BinaryOperator<Object> replace() { return (old, update) -> update; }

    /** Accumulate into an immutable list; a scalar update is treated as one item. */
    public static BinaryOperator<Object> append() {
        return (old, update) -> {
            List<Object> out = old == null ? new ArrayList<>() : new ArrayList<>((List<?>) old);
            if (update instanceof List<?> list) out.addAll(list); else out.add(update);
            return List.copyOf(out);
        };
    }

    /** Shallow-merge map entries. */
    public static BinaryOperator<Object> mergeMap() {
        return (old, update) -> {
            Map<String, Object> out = old == null ? new LinkedHashMap<>() : new LinkedHashMap<>((Map<String, ?>) old);
            out.putAll((Map<String, ?>) update);
            return Map.copyOf(out);
        };
    }

    /** Applies a node's partial update on top of the current state snapshot. */
    Map<String, Object> apply(Map<String, Object> state, Map<String, Object> update) {
        Map<String, Object> next = new LinkedHashMap<>(state);
        for (var entry : update.entrySet()) {
            var reducer = channels.get(entry.getKey());
            if (reducer == null) throw new IllegalStateException("节点写入了未声明的状态字段: " + entry.getKey());
            if (entry.getValue() == null) next.remove(entry.getKey()); // null clears a channel
            else next.put(entry.getKey(), reducer.apply(next.get(entry.getKey()), entry.getValue()));
        }
        return Map.copyOf(next);
    }
}
