package code.entities;

public class MetricsDecorator extends ConnectionDecorator {

    public MetricsDecorator(Connection wrappedConnection) {
        super(wrappedConnection);
    }

    @Override
    public void execute(String query) {
        super.execute(query);
        // Measure latency
    }
}
