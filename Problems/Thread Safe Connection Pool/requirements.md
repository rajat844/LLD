# Thread Safe Connection Pool

## Functional Requirements

1. The system will create a pool of reuseable connections configured with minIdle and maxPoolSize limits.
2. Application can request a connection via aquire. If idle connection exist, return connection object. If at capacity connection pool will wait for configurable time before failing the request.
3. The system will check the health of connection present in pool before handling. If unhealthy destroy the connection and provision a fresh one.
4. Once the connection is released it will safely return tp connection pool. The closed connection can run execute commands.
5. System will capture the health metrices for querying.
6. On pool shutdown, pool will not accept any acquire calls and will wait for active connections to return to pool.

## Non Functional Requirements

1. The two threads must not borrow 2 connections simultaneously.
2. The current active connection size must not exceed the max connection size.
3. All the connection must operate independently.
4. The code will be extensible as features can be added to connection pool without modifying connection pool logic.

## Entities

1. Connection Pool
2. Connection Interface
3. Basic Connection
4. Connection Decorator
5. Pooled Connection
6. Metrices Connection
7. Health Check Connection
8. Connection Factory
9. Metrics Collector
