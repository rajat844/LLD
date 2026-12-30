import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import entities.BasicConnection;
import entities.Connection;
import enums.ConnectionPoolStatus;
import enums.ConnectionStatus;
import factory.ConnectionFactory;
import services.ConnectionPool;
import services.MetricsCollector;

public class Main {
    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) throws Exception {
        runTest("1. Pool pre-warming, validation, and pre-warm rollback", Main::testMinIdleAndPrewarmRollback);
        runTest("2. Acquire, execute, release reuse & metrics tracking", Main::testAcquireExecuteReleaseAndMetrics);
        runTest("3. Closed handle rejects execute, reports invalid, ignores double close",
                Main::testClosedHandleAndDoubleClose);
        runTest("4. Pool caps at maxPoolSize, throws TimeoutException, recovers on release",
                Main::testMaxPoolSizeCapAndTimeout);
        runTest("5. Blocking acquire waits and succeeds when connection is released",
                Main::testBlockingAcquireWakesOnRelease);
        runTest("6. Factory failure during acquire rolls back slot and rethrows cause",
                Main::testFactoryFailureRollbackAndRethrow);
        runTest("7. Repeated acquire/close cycles retain PoolDecorator & metrics",
                Main::testRepeatedReusePreservesPoolDecorator);
        runTest("8. Expired idle connections physically halt BasicConnection and are replaced",
                Main::testExpiredConnectionHaltsAndReplaces);
        runTest("9. Direct release rejects unowned connections and destroys expired ones",
                Main::testReleaseOwnershipAndExpiredDestruction);
        runTest("10. Graceful shutdown closes idle and drains in-use connections", Main::testGracefulShutdown);
        runTest("11. Multi-pool isolation", Main::testMultiPoolIsolation);
        runTest("12. Concurrent burst with short timeout never exceeds maxPoolSize", Main::testConcurrentBurstCap);
        runTest("13. Multi-threaded stress test with try/finally and metrics verification",
                Main::testConcurrentAcquireReleaseStress);

        System.out.println("\n==========================================");
        System.out.printf("SUMMARY: %d passed, %d failed (total %d)%n", passed, failed, passed + failed);
        System.out.println("==========================================");

        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void testMinIdleAndPrewarmRollback() {
        ConnectionPool pool = new ConnectionPool(4);
        assertEquals(2, pool.getCurrentSize(), "Pool should pre-warm maxPoolSize / 2 = 2 connections");
        assertEquals(ConnectionPoolStatus.ACTIVE, pool.getStatus(), "New pool should be ACTIVE");
        assertEquals(2L, pool.getMetrics().getConnectionsCreated(), "Metrics should record 2 created connections");

        assertThrows(IllegalArgumentException.class, () -> new ConnectionPool(0),
                "maxPoolSize <= 0 must throw IllegalArgumentException");
        assertThrows(IllegalArgumentException.class, () -> new ConnectionPool(5, 4, 100),
                "minIdle > maxPoolSize must throw IllegalArgumentException");

        // Pre-warm rollback when 2nd creation fails
        List<BasicConnection> createdRaw = new ArrayList<>();
        MetricsCollector metrics = new MetricsCollector();
        AtomicInteger callCount = new AtomicInteger(0);
        ConnectionFactory failingFactory = new ConnectionFactory(30_000L, metrics) {
            @Override
            protected Connection createRawConnection() {
                if (callCount.incrementAndGet() == 2) {
                    throw new IllegalStateException("Simulated DB down");
                }
                BasicConnection raw = new BasicConnection();
                createdRaw.add(raw);
                return raw;
            }
        };

        assertThrows(IllegalStateException.class,
                () -> new ConnectionPool(3, 4, 1000, failingFactory, metrics),
                "Pre-warm failure must propagate original RuntimeException");
        assertEquals(1, createdRaw.size(), "One raw connection should have been created before failure");
        assertFalse(createdRaw.get(0).isValid(), "Rolled-back connection must be physically closed");
        assertEquals(ConnectionStatus.HALTED, createdRaw.get(0).getStatus(),
                "Rolled-back BasicConnection status must be HALTED");
    }

    private static void testAcquireExecuteReleaseAndMetrics() throws Exception {
        ConnectionPool pool = new ConnectionPool(4);
        Connection conn = pool.acquire();
        assertTrue(conn != null && conn.isValid(), "Acquired connection must be valid");

        conn.execute("SELECT 1");
        conn.close();

        assertEquals(2, pool.getCurrentSize(), "Releasing connection should not increase currentSize");

        Connection reused = pool.acquire();
        assertTrue(reused != null && reused.isValid(), "Reused connection must be valid");
        reused.execute("SELECT 2");
        reused.close();

        assertEquals(2, pool.getCurrentSize(), "Reusing idle connection should keep currentSize at minIdle");
        assertEquals(2L, pool.getMetrics().getTotalAcquires(), "Metrics should record 2 successful acquires");
        assertEquals(2L, pool.getMetrics().getTotalQueries(), "Metrics should record 2 executed queries");
        assertEquals(0L, pool.getMetrics().getFailedQueries(), "Metrics should record 0 failed queries");
        assertTrue(pool.getMetrics().getTotalLatencyNanos() >= 0, "Latency should be non-negative");
    }

    private static void testClosedHandleAndDoubleClose() throws Exception {
        ConnectionPool pool = new ConnectionPool(2);
        Connection c1 = pool.acquire();
        c1.close();

        assertFalse(c1.isValid(), "Closed PoolDecorator handle must report isValid() == false");
        assertThrows(IllegalStateException.class,
                () -> c1.execute("SELECT 1"),
                "Executing on a closed connection handle must throw IllegalStateException");

        // Double close must be a safe no-op and must not duplicate entries in idleQueue
        c1.close();

        Connection a = pool.acquire();
        Connection b = pool.acquire();
        assertTrue(a != b, "Double-closing c1 must not put duplicate references into idleQueue");
        a.close();
        b.close();
    }

    private static void testMaxPoolSizeCapAndTimeout() throws Exception {
        ConnectionPool pool = new ConnectionPool(1, 3, 50);
        Connection c1 = pool.acquire();
        Connection c2 = pool.acquire();
        Connection c3 = pool.acquire();
        assertEquals(3, pool.getCurrentSize(), "Pool should scale up to maxPoolSize = 3");

        assertThrows(TimeoutException.class,
                () -> pool.acquire(50),
                "Acquiring a 4th connection while 3 are active must throw TimeoutException");
        assertEquals(3, pool.getCurrentSize(), "Failed acquire must not increment currentSize past maxPoolSize");
        assertEquals(1L, pool.getMetrics().getTimedOutAcquires(), "Metrics should record 1 timed-out acquire");

        c1.close();
        Connection c4 = pool.acquire(50);
        assertTrue(c4 != null && c4.isValid(), "Acquiring after a release must succeed");
        assertEquals(3, pool.getCurrentSize(), "Pool size must remain capped at 3");

        c2.close();
        c3.close();
        c4.close();
    }

    private static void testBlockingAcquireWakesOnRelease() throws Exception {
        ConnectionPool pool = new ConnectionPool(1, 1, 500);
        Connection held = pool.acquire();

        ExecutorService executor = Executors.newSingleThreadExecutor();
        long startNanos = System.nanoTime();
        Future<Connection> waiter = executor.submit(() -> pool.acquire(500));

        Thread.sleep(60);
        held.close();

        Connection acquiredAfterRelease = waiter.get();
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        executor.shutdown();

        assertTrue(acquiredAfterRelease != null && acquiredAfterRelease.isValid(),
                "Blocked waiter must wake up and acquire released connection");
        assertTrue(elapsedMs < 450, "Waiter should wake up promptly upon release instead of timing out");
        acquiredAfterRelease.close();
    }

    private static void testFactoryFailureRollbackAndRethrow() throws Exception {
        MetricsCollector metrics = new MetricsCollector();
        AtomicInteger attempts = new AtomicInteger(0);
        ConnectionFactory flakyFactory = new ConnectionFactory(30_000L, metrics) {
            @Override
            protected Connection createRawConnection() {
                if (attempts.incrementAndGet() == 2) {
                    throw new IllegalStateException("Simulated connect error");
                }
                return new BasicConnection();
            }
        };

        ConnectionPool pool = new ConnectionPool(1, 2, 50, flakyFactory, metrics);
        Connection first = pool.acquire(); // pops pre-warmed #1

        assertThrows(IllegalStateException.class,
                () -> pool.acquire(50),
                "Factory failure must propagate original IllegalStateException, not TimeoutException");
        assertEquals(1, pool.getCurrentSize(), "Failed creation must roll back currentSize slot");

        // Next creation (#3) succeeds, proving slot was not leaked
        Connection second = pool.acquire(50);
        assertTrue(second != null && second.isValid(), "Pool capacity must remain usable after factory failure");
        assertEquals(2, pool.getCurrentSize(), "Pool size should be 2 once second connection succeeds");

        first.close();
        second.close();
    }

    private static void testRepeatedReusePreservesPoolDecorator() throws Exception {
        ConnectionPool pool = new ConnectionPool(2);
        for (int i = 0; i < 6; i++) {
            Connection c1 = pool.acquire();
            Connection c2 = pool.acquire();
            c1.execute("SELECT " + i);
            c2.execute("SELECT " + i);
            c1.close();
            c2.close();

            assertThrows(IllegalStateException.class,
                    () -> c1.execute("SELECT AFTER CLOSE"),
                    "Iteration " + i + ": closed handle must reject execute (PoolDecorator must remain attached)");
        }
        assertEquals(2, pool.getCurrentSize(), "Repeated acquire/close must not leak or grow beyond maxPoolSize");
        assertEquals(12L, pool.getMetrics().getTotalQueries(), "Metrics should record all 12 queries");
    }

    private static void testExpiredConnectionHaltsAndReplaces() throws Exception {
        List<BasicConnection> createdRaw = new CopyOnWriteArrayList<>();
        MetricsCollector metrics = new MetricsCollector();
        ConnectionFactory shortLivedFactory = new ConnectionFactory(50L, metrics) {
            @Override
            protected Connection createRawConnection() {
                BasicConnection raw = new BasicConnection();
                createdRaw.add(raw);
                return raw;
            }
        };

        ConnectionPool pool = new ConnectionPool(2, 2, 500, shortLivedFactory, metrics);
        assertEquals(2, createdRaw.size(), "Pool should pre-warm 2 connections");

        Thread.sleep(80); // Expire both pre-warmed connections

        Connection fresh = pool.acquire();
        assertTrue(fresh != null && fresh.isValid(), "Acquire after expiry must return a fresh valid connection");
        fresh.execute("SELECT 1");
        fresh.close();

        // At least the expired connection polled on acquire must now be physically HALTED
        assertFalse(createdRaw.get(0).isValid(), "Expired BasicConnection must become invalid after physical close");
        assertEquals(ConnectionStatus.HALTED, createdRaw.get(0).getStatus(),
                "Expired BasicConnection must transition to HALTED");
        assertThrows(IllegalStateException.class,
                () -> createdRaw.get(0).execute("SELECT ON HALTED"),
                "Halted BasicConnection must reject execute()");
        assertTrue(pool.getCurrentSize() <= 2, "Replacing expired connection must not exceed maxPoolSize");
        assertTrue(metrics.getConnectionsDestroyed() >= 1, "Metrics should count destroyed expired connection(s)");
    }

    private static void testReleaseOwnershipAndExpiredDestruction() throws Exception {
        List<BasicConnection> createdRaw = new CopyOnWriteArrayList<>();
        MetricsCollector metrics = new MetricsCollector();
        ConnectionFactory shortLivedFactory = new ConnectionFactory(40L, metrics) {
            @Override
            protected Connection createRawConnection() {
                BasicConnection raw = new BasicConnection();
                createdRaw.add(raw);
                return raw;
            }
        };

        ConnectionPool pool = new ConnectionPool(0, 2, 100, shortLivedFactory, metrics);
        Connection unowned = new BasicConnection();
        assertThrows(IllegalArgumentException.class,
                () -> pool.release(unowned),
                "Releasing an unowned connection directly must throw IllegalArgumentException");

        Connection handle = pool.acquire();
        assertEquals(1, createdRaw.size(), "One raw connection should be active");
        Thread.sleep(70); // Let checked-out connection expire before release

        handle.close(); // release() should destroy expired connection immediately instead of re-queueing
        assertEquals(0, pool.getCurrentSize(), "Expired connection should be destroyed on release");
        assertEquals(ConnectionStatus.HALTED, createdRaw.get(0).getStatus(),
                "Expired connection released back must be physically HALTED");
        assertEquals(1L, metrics.getConnectionsDestroyed(), "Metrics should record destroyed connection on release");
    }

    private static void testGracefulShutdown() throws Exception {
        List<BasicConnection> createdRaw = new CopyOnWriteArrayList<>();
        MetricsCollector metrics = new MetricsCollector();
        ConnectionFactory trackedFactory = new ConnectionFactory(30_000L, metrics) {
            @Override
            protected Connection createRawConnection() {
                BasicConnection raw = new BasicConnection();
                createdRaw.add(raw);
                return raw;
            }
        };

        ConnectionPool pool = new ConnectionPool(2, 3, 200, trackedFactory, metrics);
        Connection inUse = pool.acquire(); // 1 in-use, 1 idle in queue

        pool.shutdown();
        assertEquals(ConnectionPoolStatus.WAITING_FOR_SHUTDOWN, pool.getStatus(),
                "Pool should enter WAITING_FOR_SHUTDOWN while an in-use connection is checked out");
        assertEquals(1, pool.getCurrentSize(), "Idle connection must be drained & destroyed immediately on shutdown");

        long haltedOnShutdown = createdRaw.stream().filter(c -> c.getStatus() == ConnectionStatus.HALTED).count();
        assertEquals(1L, haltedOnShutdown, "Exactly the 1 idle BasicConnection should be HALTED immediately");

        assertThrows(IllegalStateException.class,
                pool::acquire,
                "acquire() must be rejected once shutdown() begins");

        // In-use connection can finish its work, then close() destroys it and completes SHUTDOWN
        inUse.execute("FINAL QUERY");
        inUse.close();

        assertEquals(0, pool.getCurrentSize(), "All connections must be destroyed after in-use connection closes");
        assertEquals(ConnectionPoolStatus.SHUTDOWN, pool.getStatus(),
                "Pool must transition to SHUTDOWN once last in-use connection returns");
        assertTrue(createdRaw.stream().allMatch(c -> c.getStatus() == ConnectionStatus.HALTED && !c.isValid()),
                "Every BasicConnection must be HALTED after SHUTDOWN");
    }

    private static void testMultiPoolIsolation() throws Exception {
        ConnectionPool poolA = new ConnectionPool(1, 1, 50);
        ConnectionPool poolB = new ConnectionPool(1, 2, 50);

        Connection a1 = poolA.acquire();
        assertThrows(TimeoutException.class, () -> poolA.acquire(50), "Pool A should be exhausted");

        Connection b1 = poolB.acquire();
        assertTrue(b1 != null && b1.isValid(), "Pool B must remain healthy while Pool A is exhausted");

        a1.close();
        poolA.shutdown();
        assertEquals(ConnectionPoolStatus.SHUTDOWN, poolA.getStatus(), "Pool A should be SHUTDOWN");
        assertEquals(ConnectionPoolStatus.ACTIVE, poolB.getStatus(), "Pool B must stay ACTIVE after Pool A shutdown");

        b1.execute("SELECT 1");
        b1.close();
        poolB.shutdown();
    }

    private static void testConcurrentBurstCap() throws Exception {
        int maxPoolSize = 3;
        int threads = 8;
        ConnectionPool pool = new ConnectionPool(1, maxPoolSize, 5_000L);

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch releaseHold = new CountDownLatch(1);

        AtomicInteger acquiredCount = new AtomicInteger(0);
        AtomicInteger timeoutCount = new AtomicInteger(0);
        Set<Connection> borrowed = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    // Explicit 50ms timeout so burst failure test finishes before releaseHold opens at 120ms
                    Connection conn = pool.acquire(50);
                    synchronized (borrowed) {
                        borrowed.add(conn);
                    }
                    acquiredCount.incrementAndGet();
                    releaseHold.await();
                    conn.close();
                } catch (TimeoutException expected) {
                    timeoutCount.incrementAndGet();
                }
                return null;
            }));
        }

        ready.await();
        start.countDown();
        Thread.sleep(120);
        releaseHold.countDown();

        for (Future<?> f : futures) {
            f.get();
        }
        executor.shutdown();

        assertEquals(maxPoolSize, acquiredCount.get(),
                "Exactly maxPoolSize threads should succeed in concurrent burst");
        assertEquals(threads - maxPoolSize, timeoutCount.get(),
                "Remaining threads should receive TimeoutException");
        assertEquals(maxPoolSize, borrowed.size(),
                "All concurrently acquired connections must be distinct instances");
        assertEquals(maxPoolSize, pool.getCurrentSize(),
                "currentSize must never exceed maxPoolSize under concurrent burst");
        assertEquals((long) (threads - maxPoolSize), pool.getMetrics().getTimedOutAcquires(),
                "Metrics should match timed-out acquire count");
    }

    private static void testConcurrentAcquireReleaseStress() throws Exception {
        int maxPoolSize = 4;
        int workers = 10;
        int iterations = 50;
        ConnectionPool pool = new ConnectionPool(2, maxPoolSize, 200L);

        ExecutorService executor = Executors.newFixedThreadPool(workers);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger activeInUse = new AtomicInteger(0);
        AtomicInteger maxObservedActive = new AtomicInteger(0);
        AtomicInteger executedQueries = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (int w = 0; w < workers; w++) {
            futures.add(executor.submit(() -> {
                start.await();
                for (int i = 0; i < iterations; i++) {
                    try {
                        Connection conn = pool.acquire();
                        try {
                            int nowActive = activeInUse.incrementAndGet();
                            maxObservedActive.accumulateAndGet(nowActive, Math::max);
                            conn.execute("SELECT 1");
                            executedQueries.incrementAndGet();
                        } finally {
                            activeInUse.decrementAndGet();
                            conn.close();
                        }
                    } catch (TimeoutException ignored) {
                        // Acceptable if contention exceeds 200ms
                    }
                }
                return null;
            }));
        }

        start.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        executor.shutdown();

        assertTrue(maxObservedActive.get() <= maxPoolSize,
                "Simultaneous active connections (" + maxObservedActive.get() + ") exceeded maxPoolSize");
        assertTrue(pool.getCurrentSize() <= maxPoolSize,
                "pool.getCurrentSize() (" + pool.getCurrentSize() + ") exceeded maxPoolSize");
        assertEquals((long) executedQueries.get(), pool.getMetrics().getTotalQueries(),
                "Metrics query count must equal executed queries across all worker threads");
    }

    // --- Test Helpers ---

    private static void runTest(String name, ThrowingRunnable test) {
        try {
            test.run();
            passed++;
            System.out.println("[PASS] " + name);
        } catch (Throwable t) {
            failed++;
            System.out.println("[FAIL] " + name + " -> " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertFalse(boolean condition, String message) {
        if (condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertEquals(Object expected, Object actual, String message) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(message + " (expected: " + expected + ", actual: " + actual + ")");
        }
    }

    private static void assertThrows(Class<? extends Throwable> expectedType, ThrowingRunnable action, String message) {
        try {
            action.run();
        } catch (Throwable t) {
            if (expectedType.isInstance(t)) {
                return;
            }
            throw new AssertionError(message + " (expected " + expectedType.getSimpleName()
                    + " but threw " + t.getClass().getSimpleName() + ": " + t.getMessage() + ")");
        }
        throw new AssertionError(
                message + " (expected " + expectedType.getSimpleName() + " but nothing was thrown)");
    }
}
