package factory;

import java.util.Objects;

import entities.BasicConnection;
import entities.Connection;
import entities.HealthCheckConnection;
import entities.MetricsDecorator;
import services.MetricsCollector;

public class ConnectionFactory {
    public static final long DEFAULT_MAX_LIFETIME_MS = 30_000L;

    private final long maxLifeTimeMs;
    private final MetricsCollector metrics;

    public ConnectionFactory() {
        this(DEFAULT_MAX_LIFETIME_MS, new MetricsCollector());
    }

    public ConnectionFactory(long maxLifeTimeMs, MetricsCollector metrics) {
        if (maxLifeTimeMs <= 0) {
            throw new IllegalArgumentException("maxLifeTimeMs must be positive");
        }
        this.maxLifeTimeMs = maxLifeTimeMs;
        this.metrics = Objects.requireNonNull(metrics, "MetricsCollector cannot be null");
    }

    public Connection createConnection() {
        Connection conn = createRawConnection();
        conn = new HealthCheckConnection(conn, maxLifeTimeMs);
        conn = new MetricsDecorator(conn, metrics);
        return conn;
    }

    protected Connection createRawConnection() {
        return new BasicConnection();
    }

    public long getMaxLifeTimeMs() {
        return maxLifeTimeMs;
    }

    public MetricsCollector getMetrics() {
        return metrics;
    }
}
