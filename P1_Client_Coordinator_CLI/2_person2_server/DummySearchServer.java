// File: 2_person2_server/DummySearchServer.java
// Khairunnadia Khalid (RMI Search Server & Worker Threads)

import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Early stub implementation of SearchServer for integration testing by
 * Person 1 (Client/CLI), Person 4 (Experiment Runner), and Person 5 (Failure Handling).
 */
public class DummySearchServer extends UnicastRemoteObject implements SearchServer {
    private static final long serialVersionUID = 1L;

    private final int serverId;
    private final ConcurrentHashMap<String, AtomicBoolean> activeSearches = new ConcurrentHashMap<>();

    public DummySearchServer(int serverId) throws RemoteException {
        super();
        this.serverId = serverId;
    }

    @Override
    public boolean ping() throws RemoteException {
        return true;
    }

    @Override
    public ServerResult execute(SearchTask task) throws RemoteException {
        long startNanos = System.nanoTime();
        AtomicBoolean cancelled = new AtomicBoolean(false);
        activeSearches.put(task.searchId, cancelled);

        System.out.println("[DummyServer-" + serverId + "] Received task " + task.searchId
                + " | Range: [" + task.startIndex + ", " + task.endIndex + ")"
                + " | Threads: " + task.threadCount);

        try {
            // Simulate brief processing delay (150 ms) while respecting cancellation
            for (int step = 0; step < 15; step++) {
                if (cancelled.get()) {
                    long elapsed = System.nanoTime() - startNanos;
                    long[] partialCounts = new long[task.threadCount];
                    partialCounts[0] = (step + 1) * 100L;
                    return new ServerResult(
                            task.searchId,
                            serverId,
                            ServerStatus.CANCELLED,
                            null,
                            0,
                            partialCounts,
                            elapsed,
                            1_000_000L, // 1 ms simulated stop delay
                            "Dummy search cancelled"
                    );
                }
                Thread.sleep(10);
            }

            long[] counts = new long[task.threadCount];
            long totalDummy = Math.min(task.size(), 10_000L);
            long perThread = totalDummy / task.threadCount;
            for (int i = 0; i < task.threadCount; i++) {
                counts[i] = perThread;
            }

            long elapsed = System.nanoTime() - startNanos;

            // If Server 1 receives the known 4-char test hash, return its known match ("KJ3q")
            if (serverId == 1 && "9d64f0e38b080d131c1a27140df4e13b".equalsIgnoreCase(task.hash)) {
                return new ServerResult(
                        task.searchId,
                        serverId,
                        ServerStatus.FOUND,
                        "KJ3q",
                        1,
                        counts,
                        elapsed,
                        -1L,
                        "Dummy match found"
                );
            }

            return new ServerResult(
                    task.searchId,
                    serverId,
                    ServerStatus.EXHAUSTED,
                    null,
                    0,
                    counts,
                    elapsed,
                    -1L,
                    "Dummy range exhausted"
            );
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ServerResult(
                    task.searchId,
                    serverId,
                    ServerStatus.FAILED,
                    null,
                    0,
                    new long[task.threadCount],
                    System.nanoTime() - startNanos,
                    -1L,
                    "Dummy server interrupted"
            );
        } finally {
            activeSearches.remove(task.searchId);
        }
    }

    @Override
    public CancelAck cancel(String searchId) throws RemoteException {
        long cancelStart = System.nanoTime();
        AtomicBoolean flag = activeSearches.get(searchId);
        boolean wasRunning = (flag != null);
        if (wasRunning) {
            flag.set(true);
        }
        long stopNanos = System.nanoTime() - cancelStart;
        System.out.println("[DummyServer-" + serverId + "] cancel(" + searchId + ") wasRunning=" + wasRunning);
        return new CancelAck(searchId, serverId, wasRunning, stopNanos);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: java DummySearchServer <serverId> <port>");
            System.exit(1);
        }
        int serverId = Integer.parseInt(args[0]);
        int port = Integer.parseInt(args[1]);

        DummySearchServer server = new DummySearchServer(serverId);
        Registry registry = LocateRegistry.createRegistry(port);
        registry.rebind(SearchServer.BIND_NAME, server);

        System.out.println("DummySearchServer " + serverId + " bound as '"
                + SearchServer.BIND_NAME + "' on port " + port);
    }
}
