package dev.island.ai;

import java.io.InputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

/** Owns the resources of one SSE request, including a stalled upstream body. */
public final class StreamCancellation {
    private static final ScheduledExecutorService DEADLINES = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "ai-stream-deadlines"); thread.setDaemon(true); return thread;
    });
    private final List<ScheduledFuture<?>> deadlines = new ArrayList<>();
    private boolean cancelled;
    private volatile boolean timedOut;
    private Future<?> worker;
    private InputStream body;

    public synchronized boolean isCancelled() { return cancelled; }
    public boolean isTimedOut() { return timedOut; }
    public void check() { if (isCancelled()) throw new CancellationException("AI stream cancelled"); }
    public void attachWorker(Future<?> future) {
        synchronized (this) { if (!cancelled) { worker = future; return; } }
        future.cancel(true);
    }
    public void attachBody(InputStream stream) {
        synchronized (this) { if (!cancelled) { body = stream; return; } }
        close(stream);
        throw new CancellationException("AI stream cancelled");
    }
    public synchronized void detachBody(InputStream stream) { if (body == stream) body = null; }
    public void deadline(Duration timeout) {
        ScheduledFuture<?> timer = DEADLINES.schedule(() -> { timedOut = true; cancel(); }, timeout.toMillis(), TimeUnit.MILLISECONDS);
        synchronized (this) { if (!cancelled) { deadlines.add(timer); return; } }
        timer.cancel(false);
    }
    public void cancel() {
        Future<?> task; InputStream stream; List<ScheduledFuture<?>> timers;
        synchronized (this) {
            if (cancelled) return;
            cancelled = true; task = worker; stream = body; body = null;
            timers = List.copyOf(deadlines); deadlines.clear();
        }
        for (var timer : timers) timer.cancel(false);
        if (task != null) task.cancel(true);
        close(stream);
    }
    private static void close(InputStream stream) {
        if (stream != null) try { stream.close(); } catch (java.io.IOException ignored) {}
    }
}
