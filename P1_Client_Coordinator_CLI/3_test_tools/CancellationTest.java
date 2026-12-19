// File: 3_test_tools/CancellationTest.java
// Siti Aisah (Distributed Cancellation Test)

import java.io.File;
import java.io.FileWriter;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

// Verifies distributed cancellation: when one server finds a match, remaining servers are cancelled
// and the coordinator returns only a single final FOUND outcome.
public class CancellationTest {

    private static final int PORT_1 = 11991;
    private static final int PORT_2 = 11992;

    public static void main(String[] args) throws Exception {
        System.out.println("=== Distributed Cancellation Verification ===\n");

        MockSearchServer server1 = new MockSearchServer(1, true, 200);
        MockSearchServer server2 = new MockSearchServer(2, false, 10_000);

        Registry reg1 = LocateRegistry.createRegistry(PORT_1);
        Registry reg2 = LocateRegistry.createRegistry(PORT_2);

        SearchServer stub1 = (SearchServer) UnicastRemoteObject.exportObject(server1, 0);
        SearchServer stub2 = (SearchServer) UnicastRemoteObject.exportObject(server2, 0);

        reg1.rebind(SearchServer.BIND_NAME, stub1);
        reg2.rebind(SearchServer.BIND_NAME, stub2);

        File tempConfig = File.createTempFile("cancel_test_", ".properties");
        tempConfig.deleteOnExit();

        try {
            try (FileWriter w = new FileWriter(tempConfig)) {
                w.write("server.1=127.0.0.1:" + PORT_1 + "\n");
                w.write("server.2=127.0.0.1:" + PORT_2 + "\n");
                w.write("ping.timeout.seconds=2\n");
                w.write("cancel.grace.seconds=5\n");
                w.write("heartbeat.interval.seconds=1\n");
                w.write("heartbeat.max.failures=3\n");
            }

            ServerConfig cfg = ServerConfig.load(tempConfig.getAbsolutePath());
            Coordinator coordinator = new Coordinator(cfg, true, true);

            String dummyHash = "00000000000000000000000000000000";
            SearchOutcome outcome = coordinator.search(dummyHash, 4, 2, 2, 10);

            System.out.println("\n--- Test Results ---");
            System.out.println("Final status       : " + outcome.status);
            System.out.println("Password found     : " + outcome.password);
            System.out.println("Winner server ID   : " + outcome.winnerServerId);
            System.out.println("All cancel acked   : " + outcome.allCancelAcked);
            System.out.println("Server 2 cancelled : " + server2.cancelCalled.get()
                    + " (calls=" + server2.cancelCount.get() + ")");
            System.out.println("Server 2 stopped   : " + server2.stopped.get());

            if (outcome.status != FinalStatus.FOUND) {
                throw new AssertionError("Expected FOUND, got " + outcome.status);
            }
            if (outcome.winnerServerId != 1) {
                throw new AssertionError("Expected winner server 1, got " + outcome.winnerServerId);
            }
            if (!server2.cancelCalled.get()) {
                throw new AssertionError("FAIL: cancel() was NOT called on Server 2!");
            }
            if (!server2.stopped.get()) {
                throw new AssertionError("FAIL: Server 2 did not stop after cancel!");
            }
            if (!outcome.allCancelAcked) {
                throw new AssertionError("FAIL: Not all cancellations were acknowledged!");
            }

            System.out.println("\nALL TESTS PASSED: Distributed cancellation verified.");
        } finally {
            tempConfig.delete();
            UnicastRemoteObject.unexportObject(server1, true);
            UnicastRemoteObject.unexportObject(server2, true);
            UnicastRemoteObject.unexportObject(reg1, true);
            UnicastRemoteObject.unexportObject(reg2, true);
        }
    }

    private static class MockSearchServer implements SearchServer {
        final int serverId;
        final boolean shouldFind;
        final long delayMs;
        final AtomicBoolean cancelCalled = new AtomicBoolean(false);
        final AtomicInteger cancelCount = new AtomicInteger(0);
        final AtomicBoolean stopped = new AtomicBoolean(false);
        final CountDownLatch stopLatch = new CountDownLatch(1);

        MockSearchServer(int serverId, boolean shouldFind, long delayMs) {
            this.serverId = serverId;
            this.shouldFind = shouldFind;
            this.delayMs = delayMs;
        }

        @Override
        public ServerResult execute(SearchTask task) throws RemoteException {
            long start = System.nanoTime();
            try {
                if (shouldFind) {
                    Thread.sleep(delayMs);
                    stopped.set(true);
                    return new ServerResult(
                            task.searchId, serverId, ServerStatus.FOUND, "test", 0,
                            new long[]{1000L}, System.nanoTime() - start, -1, null);
                }
                // Wait until cancelled or timeout
                stopLatch.await(delayMs, TimeUnit.MILLISECONDS);
                stopped.set(true);
                ServerStatus status = cancelCalled.get() ? ServerStatus.CANCELLED : ServerStatus.EXHAUSTED;
                return new ServerResult(
                        task.searchId, serverId, status, null, -1,
                        new long[]{500L}, System.nanoTime() - start, cancelCalled.get() ? 1_000_000L : -1, null);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                stopped.set(true);
                return new ServerResult(
                        task.searchId, serverId, ServerStatus.CANCELLED, null, -1,
                        new long[]{0L}, System.nanoTime() - start, -1, "interrupted");
            }
        }

        @Override
        public CancelAck cancel(String searchId) throws RemoteException {
            cancelCalled.set(true);
            cancelCount.incrementAndGet();
            boolean wasRunning = !stopped.get();
            stopLatch.countDown();
            return new CancelAck(searchId, serverId, wasRunning, 1_000_000L);
        }

        @Override
        public boolean ping() throws RemoteException {
            return true;
        }
    }
}