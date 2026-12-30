package services;

import java.util.concurrent.atomic.AtomicLong;

public class MetricsCollector {
    private final AtomicLong totalQueries = new AtomicLong();
    private final AtomicLong failedQueries = new AtomicLong();
    private final AtomicLong totalLatencyNanos = new AtomicLong();
    private final AtomicLong totalAcquires = new AtomicLong();
    private final AtomicLong timedOutAcquires = new AtomicLong();
    private final AtomicLong connectionsCreated = new AtomicLong();
    private final AtomicLong connectionsDestroyed = new AtomicLong();

    public void recordQuery(long latencyNanos, boolean success) {
        totalQueries.incrementAndGet();
        if (!success) {
            failedQueries.incrementAndGet();
        }
        if (latencyNanos > 0) {
            totalLatencyNanos.addAndGet(latencyNanos);
        }
    }

    public void recordAcquireSuccess() {
        totalAcquires.incrementAndGet();
    }

    public void recordAcquireTimeout() {
        timedOutAcquires.incrementAndGet();
    }

    public void recordConnectionCreated() {
        connectionsCreated.incrementAndGet();
    }

    public void recordConnectionDestroyed() {
        connectionsDestroyed.incrementAndGet();
    }

    public long getTotalQueries() {
        return totalQueries.get();
    }

    public long getFailedQueries() {
        return failedQueries.get();
    }

    public long getTotalLatencyNanos() {
        return totalLatencyNanos.get();
    }

    public double getAverageLatencyMs() {
        long queries = totalQueries.get();
        if (queries == 0) {
            return 0.0;
        }
        return (totalLatencyNanos.get() / 1_000_000.0) / queries;
    }

    public long getTotalAcquires() {
        return totalAcquires.get();
    }

    public long getTimedOutAcquires() {
        return timedOutAcquires.get();
    }

    public long getConnectionsCreated() {
        return connectionsCreated.get();
    }

    public long getConnectionsDestroyed() {
        return connectionsDestroyed.get();
    }
}
