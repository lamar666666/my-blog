package dev.island.graph;

import java.util.Map;

/** Dynamic routing decision returned by a node instead of a plain update. */
public record Command(String goTo, Map<String, Object> updates) {
    public static Command go(String node) { return new Command(node, Map.of()); }
    public static Command go(String node, Map<String, Object> updates) { return new Command(node, updates); }
}
