package dev.island.graph;

/** Per-execution context handed to a node: identity, position and interrupt. */
public final class NodeContext {
    final String node;
    final int step;
    Object resumeValue;
    boolean resumePending;

    NodeContext(String node, int step) { this.node = node; this.step = step; }

    public String node() { return node; }
    public int step() { return step; }

    /**
     * Suspends the run, surfacing {@code payload} to the caller. On resume the
     * node re-runs and this call returns the resumed value instead of throwing.
     */
    @SuppressWarnings("unchecked")
    public <T> T interrupt(Object payload) throws Suspend {
        if (resumePending) { resumePending = false; return (T) resumeValue; }
        throw new Suspend(payload);
    }
}
