package services;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import entities.Connection;
import entities.PoolDecorator;
import enums.ConnectionPoolStatus;
import factory.ConnectionFactory;

public class ConnectionPool {
    public static final long DEFAULT_TIMEOUT_MS = 5_000L;

    private final BlockingQueue<Connection> idleQueue;
    private final Set<Connection> liveConnections;
    private final ConnectionFactory factory;
    private final MetricsCollector metrics;
    private final int maxPoolSize;
    private final int minIdle;
    private final long defaultTimeoutMs;
    private final AtomicInteger currentSize;
    private final AtomicReference<ConnectionPoolStatus> status;

    public ConnectionPool(int maxPoolSize) {
        this(maxPoolSize / 2, maxPoolSize, DEFAULT_TIMEOUT_MS, ConnectionFactory.DEFAULT_MAX_LIFETIME_MS);
    }

    public ConnectionPool(int minIdle, int maxPoolSize, long defaultTimeoutMs) {
        this(minIdle, maxPoolSize, defaultTimeoutMs, ConnectionFactory.DEFAULT_MAX_LIFETIME_MS);
    }

    public ConnectionPool(int minIdle, int maxPoolSize, long defaultTimeoutMs, long maxConnectionLifeTimeMs) {
        this(minIdle, maxPoolSize, defaultTimeoutMs, new MetricsCollector(), maxConnectionLifeTimeMs);
    }

    private ConnectionPool(int minIdle, int maxPoolSize, long defaultTimeoutMs, MetricsCollector metrics,
            long maxConnectionLifeTimeMs) {
        this(minIdle, maxPoolSize, defaultTimeoutMs, new ConnectionFactory(maxConnectionLifeTimeMs, metrics), metrics);
    }

    public ConnectionPool(
            int minIdle,
            int maxPoolSize,
            long defaultTimeoutMs,
            ConnectionFactory factory,
            MetricsCollector metrics) {
        if (maxPoolSize <= 0) {
            throw new IllegalArgumentException("maxPoolSize must be positive");
        }
        if (minIdle < 0 || minIdle > maxPoolSize) {
            throw new IllegalArgumentException("minIdle must be between 0 and maxPoolSize");
        }
        if (defaultTimeoutMs < 0) {
            throw new IllegalArgumentException("defaultTimeoutMs must be non-negative");
        }
        this.factory = Objects.requireNonNull(factory, "ConnectionFactory cannot be null");
        this.metrics = Objects.requireNonNull(metrics, "MetricsCollector cannot be null");
        this.maxPoolSize = maxPoolSize;
        this.minIdle = minIdle;
        this.defaultTimeoutMs = defaultTimeoutMs;
        this.idleQueue = new LinkedBlockingQueue<>(maxPoolSize);
        this.liveConnections = ConcurrentHashMap.newKeySet();
        this.currentSize = new AtomicInteger(0);
        this.status = new AtomicReference<>(ConnectionPoolStatus.ACTIVE);

        prewarm();
    }

    private void prewarm() {
        try {
            for (int i = 0; i < minIdle; i++) {
                currentSize.incrementAndGet();
                Connection conn = createConnectionAfterReserve();
                idleQueue.offer(conn);
            }
        } catch (RuntimeException e) {
            Connection queued;
            while ((queued = idleQueue.poll()) != null) {
                destroyConnection(queued);
            }
            throw e;
        }
    }

    private boolean tryReserveSlot() {
        while (true) {
            if (status.get() != ConnectionPoolStatus.ACTIVE) {
                return false;
            }
            int curr = currentSize.get();
            if (curr >= maxPoolSize) {
                return false;
            }
            if (currentSize.compareAndSet(curr, curr + 1)) {
                return true;
            }
        }
    }

    private Connection createConnectionAfterReserve() {
        Connection conn;
        try {
            conn = factory.createConnection();
            if (conn == null) {
                throw new IllegalStateException("ConnectionFactory returned null connection");
            }
        } catch (RuntimeException e) {
            currentSize.decrementAndGet();
            tryCompleteShutdown();
            throw e;
        }
        liveConnections.add(conn);
        metrics.recordConnectionCreated();
        return conn;
    }

    public Connection acquire() throws TimeoutException {
        return acquire(defaultTimeoutMs);
    }

    public Connection acquire(long timeoutMs) throws TimeoutException {
        if (timeoutMs < 0) {
            throw new IllegalArgumentException("timeoutMs must be non-negative");
        }
        if (status.get() != ConnectionPoolStatus.ACTIVE) {
            throw new IllegalStateException("Connection pool is not active");
        }

        long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);

        while (true) {
            if (status.get() != ConnectionPoolStatus.ACTIVE) {
                throw new IllegalStateException("Connection pool is not active");
            }

            Connection conn = idleQueue.poll();
            if (conn == null) {
                if (tryReserveSlot()) {
                    conn = createConnectionAfterReserve();
                } else {
                    long remainingNanos = deadlineNanos - System.nanoTime();
                    if (remainingNanos <= 0) {
                        metrics.recordAcquireTimeout();
                        throw new TimeoutException("Timed out waiting for connection");
                    }
                    try {
                        conn = idleQueue.poll(remainingNanos, TimeUnit.NANOSECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Interrupted while waiting for connection", e);
                    }
                    if (conn == null) {
                        if (status.get() != ConnectionPoolStatus.ACTIVE) {
                            throw new IllegalStateException("Connection pool is not active");
                        }
                        metrics.recordAcquireTimeout();
                        throw new TimeoutException("Timed out waiting for connection");
                    }
                }
            }

            if (status.get() != ConnectionPoolStatus.ACTIVE) {
                destroyConnection(conn);
                throw new IllegalStateException("Connection pool is not active");
            }

            if (!conn.isValid()) {
                destroyConnection(conn);
                continue;
            }

            metrics.recordAcquireSuccess();
            return new PoolDecorator(conn, this);
        }
    }

    public void release(Connection connection) {
        if (connection == null) {
            return;
        }
        if (!liveConnections.contains(connection)) {
            throw new IllegalArgumentException("Connection does not belong to this pool");
        }

        if (status.get() != ConnectionPoolStatus.ACTIVE || !connection.isValid()) {
            destroyConnection(connection);
            return;
        }

        if (!idleQueue.offer(connection)) {
            destroyConnection(connection);
            return;
        }

        // Re-check status after offer in case shutdown() drained idleQueue concurrently
        if (status.get() != ConnectionPoolStatus.ACTIVE && idleQueue.remove(connection)) {
            destroyConnection(connection);
        }
    }

    public void shutdown() {
        status.compareAndSet(ConnectionPoolStatus.ACTIVE, ConnectionPoolStatus.WAITING_FOR_SHUTDOWN);
        Connection conn;
        while ((conn = idleQueue.poll()) != null) {
            destroyConnection(conn);
        }
        tryCompleteShutdown();
    }

    private void destroyConnection(Connection conn) {
        if (liveConnections.remove(conn)) {
            currentSize.decrementAndGet();
            try {
                conn.close();
            } finally {
                metrics.recordConnectionDestroyed();
                tryCompleteShutdown();
            }
        }
    }

    private void tryCompleteShutdown() {
        if (status.get() == ConnectionPoolStatus.WAITING_FOR_SHUTDOWN && currentSize.get() == 0) {
            status.compareAndSet(ConnectionPoolStatus.WAITING_FOR_SHUTDOWN, ConnectionPoolStatus.SHUTDOWN);
        }
    }

    public int getCurrentSize() {
        return currentSize.get();
    }

    public int getMaxPoolSize() {
        return maxPoolSize;
    }

    public int getMinIdle() {
        return minIdle;
    }

    public long getDefaultTimeoutMs() {
        return defaultTimeoutMs;
    }

    public ConnectionPoolStatus getStatus() {
        return status.get();
    }

    public MetricsCollector getMetrics() {
        return metrics;
    }

    public ConnectionFactory getFactory() {
        return factory;
    }
}
