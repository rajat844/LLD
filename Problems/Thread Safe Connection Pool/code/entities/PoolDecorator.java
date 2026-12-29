package code.entities;

import java.util.concurrent.atomic.AtomicBoolean;

import code.services.ConnectionPool;

public class PoolDecorator extends ConnectionDecorator {
    private ConnectionPool pool;
    private final AtomicBoolean closed = new AtomicBoolean();

    public PoolDecorator(Connection wrappedConnection, ConnectionPool pool) {
        super(wrappedConnection);
        this.pool = pool;
        closed.set(false);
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

    public ConnectionPool getPool() {
        return pool;
    }
}
