package entities;

import java.util.Objects;

public abstract class ConnectionDecorator implements Connection {
    protected final Connection connection;

    public ConnectionDecorator(Connection wrappedConnection) {
        this.connection = Objects.requireNonNull(wrappedConnection, "Wrapped connection cannot be null");
    }

    @Override
    public void execute(String query) {
        connection.execute(query);
    }

    @Override
    public void close() {
        connection.close();
    }

    @Override
    public boolean isValid() {
        return connection.isValid();
    }
}
