package code.factory;

import code.entities.BasicConnection;
import code.entities.Connection;
import code.entities.HealthCheckConnection;
import code.entities.MetricsDecorator;
import code.entities.PoolDecorator;
import code.services.ConnectionPool;

public class ConnectionFactory {

    public Connection createConnection(ConnectionPool pool) {
        Connection conn = new BasicConnection();
        conn = new PoolDecorator(conn, pool);
        conn = new HealthCheckConnection(conn, 50);
        conn = new MetricsDecorator(conn);

        return conn;
    }
}
