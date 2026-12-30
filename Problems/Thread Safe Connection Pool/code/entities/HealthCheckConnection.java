package entities;

import java.util.concurrent.TimeUnit;

public class HealthCheckConnection extends ConnectionDecorator {
    private final long createdAtMillis;
    private final long createdAtNanos;
    private final long maxLifeTimeMs;
    private final long maxLifeTimeNanos;

    public HealthCheckConnection(Connection wrappedConnection, long maxLifeTimeMs) {
        super(wrappedConnection);
        if (maxLifeTimeMs <= 0) {
            throw new IllegalArgumentException("maxLifeTimeMs must be positive");
        }
        this.createdAtMillis = System.currentTimeMillis();
        this.createdAtNanos = System.nanoTime();
        this.maxLifeTimeMs = maxLifeTimeMs;
        this.maxLifeTimeNanos = TimeUnit.MILLISECONDS.toNanos(maxLifeTimeMs);
    }

    @Override
    public boolean isValid() {
        long elapsedNanos = System.nanoTime() - this.createdAtNanos;
        return elapsedNanos <= maxLifeTimeNanos && super.isValid();
    }

    public long getCreatedAt() {
        return createdAtMillis;
    }

    public long getMaxLifeTime() {
        return maxLifeTimeMs;
    }
}
