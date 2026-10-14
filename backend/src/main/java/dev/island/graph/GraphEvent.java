package dev.island.graph;

import java.util.Map;

/** Emitted per super-step so callers can stream/observe graph transitions. */
public sealed interface GraphEvent {
    record Started(Map<String, Object> state) implements GraphEvent {}
    record NodeEnter(String node, int step) implements GraphEvent {}
    record NodeExit(String node, int step, Map<String, Object> update) implements GraphEvent {}
    record Checkpoint(int step, String node, String next, Map<String, Object> state) implements GraphEvent {}
    record Suspended(String node, int step, Object payload) implements GraphEvent {}
    record Finished(Map<String, Object> state) implements GraphEvent {}
}
