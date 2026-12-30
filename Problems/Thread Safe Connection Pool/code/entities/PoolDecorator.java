package entities;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import services.ConnectionPool;

public class PoolDecorator extends ConnectionDecorator {
    private final ConnectionPool pool;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    public PoolDecorator(Connection wrappedConnection, ConnectionPool pool) {
        super(wrappedConnection);
        this.pool = Objects.requireNonNull(pool, "ConnectionPool cannot be null");
    }

    @Override
    public void execute(String query) {
        if (closed.get()) {
            throw new IllegalStateException("Cannot execute on a closed connection handle");
        }
        connection.execute(query);
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            pool.release(this.connection);
        }
    }

    @Override
    public boolean isValid() {
        return !closed.get() && super.isValid();
    }

    public ConnectionPool getPool() {
        return pool;
    }
}
