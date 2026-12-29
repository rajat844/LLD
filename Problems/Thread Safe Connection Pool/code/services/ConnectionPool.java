package code.entities;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import code.entities.Connection;
import code.enums.ConnectionPoolStatus;
import code.factory.ConnectionFactory;

public class ConnectionPool {
    private BlockingQueue<Connection> idleQueue;
    private ConnectionFactory factory;
    private AtomicInteger maxPoolSize;
    private AtomicInteger currentSize;
    private AtomicInteger minIdle;
    private ConnectionPoolStatus status;

    private ConnectionPool(int maxPoolSize) {
        this.maxPoolSize = new AtomicInteger(maxPoolSize);
        this.minIdle = new AtomicInteger(maxPoolSize / 2);
        this.currentSize = new AtomicInteger(0);
        this.factory = new ConnectionFactory();
        this.idleQueue = new LinkedBlockingQueue<>(maxPoolSize);

        for (int i = 0; i < minIdle.get(); i++) {
            idleQueue.offer(factory.createConnection(this));
            currentSize.incrementAndGet();
        }
        this.status = ConnectionPoolStatus.ACTIVE;
    }

    private boolean tryReseveSlot() {
        while (true) {
            int curr = currentSize.get();
            if (curr >= maxPoolSize.get())
                return false;
            if (currentSize.compareAndSet(curr, curr + 1))
                return true;
        }
    }

    public Connection acquire() throws TimeoutException {
        Connection conn = idleQueue.poll();
        if (conn == null) {
            if (tryReseveSlot()) {
                try {
                    conn = factory.createConnection(this);
                } catch (RuntimeException e) {
                    throw new TimeoutException("Timed out waiting for connection");
                }
            }
        }
        if (!conn.isValid()) {
            conn = factory.createConnection(this);
        }

        return conn;
    }

    public void release(Connection connection) {
        idleQueue.offer(connection);
    }

    public int getCurrentSize() {
        return currentSize != null ? currentSize.get() : 0;
    }

    public ConnectionFactory getFactory() {
        return factory;
    }
}
