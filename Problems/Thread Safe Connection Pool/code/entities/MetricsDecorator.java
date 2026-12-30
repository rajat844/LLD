package entities;

import java.util.Objects;

import services.MetricsCollector;

public class MetricsDecorator extends ConnectionDecorator {
    private final MetricsCollector metrics;

    public MetricsDecorator(Connection wrappedConnection, MetricsCollector metrics) {
        super(wrappedConnection);
        this.metrics = Objects.requireNonNull(metrics, "MetricsCollector cannot be null");
    }

    @Override
    public void execute(String query) {
        long startNanos = System.nanoTime();
        boolean success = false;
        try {
            super.execute(query);
            success = true;
        } finally {
            metrics.recordQuery(System.nanoTime() - startNanos, success);
        }
    }
}
