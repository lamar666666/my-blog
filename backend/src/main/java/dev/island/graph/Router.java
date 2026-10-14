package dev.island.graph;

import java.util.Map;

/** Pure routing function for a conditional edge: state → next node name. */
@FunctionalInterface
public interface Router {
    String route(Map<String, Object> state);
}
