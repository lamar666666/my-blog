package dev.island.graph;

import java.util.Map;

/**
 * One unit of work in a graph. Returns either a {@code Map<String,Object>}
 * partial update (applied through the channel reducers), a {@link Command}
 * for dynamic routing, or {@code null} for no state change. Throw
 * {@link Suspend} via {@link NodeContext#interrupt} to pause mid-node.
 */
@FunctionalInterface
public interface GraphNode {
    Object run(Map<String, Object> state, NodeContext context) throws Suspend;
}
