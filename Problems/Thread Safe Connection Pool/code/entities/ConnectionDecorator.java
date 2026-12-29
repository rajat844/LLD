package code.entities;

public abstract class ConnectionDecorator implements Connection {
    protected Connection connection;

    public ConnectionDecorator(Connection wrappedConnection) {
        this.connection = wrappedConnection;
    }

    @Override
    public void execute(String query) {
        if (connection != null) {
            connection.execute(query);
        }
    }

    @Override
    public void close() {
        if (connection != null) {
            connection.close();
        }
    }

    @Override
    public boolean isValid() {
        return connection != null && connection.isValid();
    }

    public Connection getWrappedConnection() {
        return connection;
    }
}
