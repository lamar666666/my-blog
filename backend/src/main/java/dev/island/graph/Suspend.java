package dev.island.graph;

/** Thrown by {@link NodeContext#interrupt} to suspend the run until resumed. */
public final class Suspend extends Exception {
    public final Object payload;
    Suspend(Object payload) { super("graph suspended"); this.payload = payload; }
}
