// File: 2_person2_server/RMISearchServer.java
// Khairunnadia Khalid (RMI Search Server & Worker Threads)

import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Production Java RMI Search Server for TMN4013/TMT4703 Assignment 2.
 * Executes assigned MD5 brute-force search partitions across 1-10 local worker threads
 * and supports idempotent, low-latency distributed cancellation.
 */
public class RMISearchServer extends UnicastRemoteObject implements SearchServer {
    private static final long serialVersionUID = 1L;

    /**
     * Number of candidate hashes evaluated before polling the shared stop flag.
     * Power-of-two (1024) enables fast bitwise masking ((count & 1023L) == 0L)
     * with sub-millisecond cancellation response time.
     */
    public static final long CANCEL_CHECK_INTERVAL = 1024L;
    public static final long CANCEL_CHECK_MASK = CANCEL_CHECK_INTERVAL - 1L;

    private final int serverId;
    private final ConcurrentHashMap<String, SearchContext> activeSearches = new ConcurrentHashMap<>();

    // Bounded history of recent searches so late/duplicate cancel() calls remain idempotent
    private final Map<String, SearchContext> completedSearches = Collections.synchronizedMap(
            new LinkedHashMap<String, SearchContext>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, SearchContext> eldest) {
                    return size() > 64;
                }
            }
    );

    /** Per-search synchronization and metrics state. */
    private static final class SearchContext {
        final String searchId;
        final int serverId;
        final AtomicBoolean stopRequested = new AtomicBoolean(false);
        final AtomicBoolean externalCancelReceived = new AtomicBoolean(false);
        final AtomicInteger winnerThreadId = new AtomicInteger(0); // 1-based worker ID; 0 = none
        final CountDownLatch workersFinished = new CountDownLatch(1);

        volatile String foundPassword = null;
        volatile long cancelReceivedNanos = -1L;
        volatile long allWorkersStoppedNanos = -1L;

        SearchContext(String searchId, int serverId) {
            this.searchId = searchId;
            this.serverId = serverId;
        }
    }

    public RMISearchServer(int serverId) throws RemoteException {
        super();
        this.serverId = serverId;
    }

    @Override
    public boolean ping() throws RemoteException {
        return true;
    }

    @Override
    public ServerResult execute(final SearchTask task) throws RemoteException {
        if (task == null) {
            throw new RemoteException("SearchTask cannot be null");
        }
        if (task.threadCount < 1 || task.threadCount > 10) {
            return new ServerResult(
                    task.searchId, serverId, ServerStatus.FAILED, null, 0,
                    new long[0], 0L, -1L,
                    "Invalid worker thread count: " + task.threadCount + " (must be 1..10)"
            );
        }
        if (!SearchSpace.isValidHash(task.hash)) {
            return new ServerResult(
                    task.searchId, serverId, ServerStatus.FAILED, null, 0,
                    new long[task.threadCount], 0L, -1L,
                    "Invalid MD5 target hash format"
            );
        }

        // Register search context (or reuse if cancel arrived slightly ahead of execute)
        final SearchContext ctx = activeSearches.computeIfAbsent(
                task.searchId, id -> new SearchContext(id, serverId)
        );

        final long localStartNanos = System.nanoTime();
        final int numThreads = task.threadCount;
        final long[] candidatesPerThread = new long[numThreads];

        // Handle empty range edge case cleanly
        if (task.size() <= 0) {
            ctx.allWorkersStoppedNanos = System.nanoTime();
            ctx.workersFinished.countDown();
            archiveContext(ctx);
            ServerStatus status = ctx.externalCancelReceived.get()
                    ? ServerStatus.CANCELLED : ServerStatus.EXHAUSTED;
            return new ServerResult(
                    task.searchId, serverId, status, null, 0,
                    candidatesPerThread, ctx.allWorkersStoppedNanos - localStartNanos, -1L,
                    "Empty search range assigned"
            );
        }

        // Split server's assigned range across local worker threads using shared Partitioner
        final long[][] threadRanges = Partitioner.split(task.startIndex, task.endIndex, numThreads);
        final byte[] targetHashBytes = SearchSpace.hexToBytes(task.hash);
        final Thread[] workers = new Thread[numThreads];

        System.out.printf("[Server %d] Starting search %s | Range: [%d, %d) | Workers: %d%n",
                serverId, task.searchId, task.startIndex, task.endIndex, numThreads);

        try {
            for (int i = 0; i < numThreads; i++) {
                final int threadIdx = i;
                final int workerId = i + 1; // 1-based thread ID for reporting
                final long rangeStart = threadRanges[i][0];
                final long rangeEnd = threadRanges[i][1];

                workers[i] = new Thread(() -> {
                    MessageDigest md = SearchSpace.newMd5();
                    long evaluated = 0L;

                    for (long idx = rangeStart; idx < rangeEnd; idx++) {
                        // Poll shared stop flag every CANCEL_CHECK_INTERVAL (1024) candidates
                        if ((evaluated & CANCEL_CHECK_MASK) == 0L && ctx.stopRequested.get()) {
                            break;
                        }

                        String candidate = SearchSpace.candidate(idx, task.passwordLength);
                        byte[] digest = SearchSpace.md5(md, candidate);
                        evaluated++;

                        if (Arrays.equals(digest, targetHashBytes)) {
                            // First matching thread wins; stops all sibling threads on this server
                            if (ctx.winnerThreadId.compareAndSet(0, workerId)) {
                                ctx.foundPassword = candidate;
                                ctx.stopRequested.set(true);
                            }
                            break;
                        }
                    }

                    // Record exact candidate count including any candidates checked prior to cancellation
                    candidatesPerThread[threadIdx] = evaluated;
                }, "Server" + serverId + "-Worker-" + workerId);

                workers[i].start();
            }

            // Wait for every local worker thread to terminate
            for (Thread worker : workers) {
                worker.join();
            }

            ctx.allWorkersStoppedNanos = System.nanoTime();
            ctx.workersFinished.countDown();
            archiveContext(ctx);

            long localElapsedNanos = ctx.allWorkersStoppedNanos - localStartNanos;
            long cancelStopNanos = (ctx.externalCancelReceived.get() && ctx.cancelReceivedNanos >= 0L)
                    ? Math.max(0L, ctx.allWorkersStoppedNanos - ctx.cancelReceivedNanos)
                    : -1L;

            int winner = ctx.winnerThreadId.get();
            ServerStatus finalStatus;
            String message;

            if (winner != 0) {
                finalStatus = ServerStatus.FOUND;
                message = "Match found by Server " + serverId + ", Worker-" + winner;
            } else if (ctx.externalCancelReceived.get()) {
                finalStatus = ServerStatus.CANCELLED;
                message = "Search cancelled by coordinator";
            } else {
                finalStatus = ServerStatus.EXHAUSTED;
                message = "Assigned partition exhausted without match";
            }

            System.out.printf("[Server %d] Finished search %s | Status: %s | Elapsed: %.4f s%n",
                    serverId, task.searchId, finalStatus, localElapsedNanos / 1_000_000_000.0);

            return new ServerResult(
                    task.searchId,
                    serverId,
                    finalStatus,
                    ctx.foundPassword,
                    winner,
                    candidatesPerThread,
                    localElapsedNanos,
                    cancelStopNanos,
                    message
            );

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            ctx.stopRequested.set(true);
            ctx.allWorkersStoppedNanos = System.nanoTime();
            ctx.workersFinished.countDown();
            archiveContext(ctx);

            return new ServerResult(
                    task.searchId,
                    serverId,
                    ServerStatus.FAILED,
                    null,
                    0,
                    candidatesPerThread,
                    ctx.allWorkersStoppedNanos - localStartNanos,
                    -1L,
                    "Server execution interrupted: " + e.getMessage()
            );
        }
    }

    @Override
    public CancelAck cancel(String searchId) throws RemoteException {
        if (searchId == null) {
            return new CancelAck(null, serverId, false, 0L);
        }

        SearchContext ctx = activeSearches.get(searchId);
        if (ctx == null) {
            ctx = completedSearches.get(searchId);
            if (ctx == null) {
                // Unknown or already evicted searchId: idempotent no-op
                return new CancelAck(searchId, serverId, false, 0L);
            }
        }

        boolean wasRunning = ctx.workersFinished.getCount() > 0;

        // Record first cancellation arrival time for stop-duration measurement
        if (ctx.externalCancelReceived.compareAndSet(false, true)) {
            ctx.cancelReceivedNanos = System.nanoTime();
        }
        ctx.stopRequested.set(true);

        if (wasRunning) {
            try {
                // Block until all local worker threads have completely stopped
                ctx.workersFinished.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        long stopDurationNanos = 0L;
        if (wasRunning && ctx.cancelReceivedNanos >= 0L) {
            long endNanos = (ctx.allWorkersStoppedNanos >= 0L)
                    ? ctx.allWorkersStoppedNanos
                    : System.nanoTime();
            stopDurationNanos = Math.max(0L, endNanos - ctx.cancelReceivedNanos);
        }

        System.out.printf("[Server %d] Cancel ack for %s | wasRunning=%b | stopDelay=%.3f ms%n",
                serverId, searchId, wasRunning, stopDurationNanos / 1_000_000.0);

        return new CancelAck(searchId, serverId, wasRunning, stopDurationNanos);
    }

    private void archiveContext(SearchContext ctx) {
        activeSearches.remove(ctx.searchId);
        completedSearches.put(ctx.searchId, ctx);
    }

    public static void main(String[] args) {
        if (args.length < 2) {
            System.err.println("Usage: java [-Djava.rmi.server.hostname=<IP>] RMISearchServer <serverId> <port>");
            System.exit(1);
        }

        int serverId;
        int port;
        try {
            serverId = Integer.parseInt(args[0]);
            port = Integer.parseInt(args[1]);
        } catch (NumberFormatException e) {
            System.err.println("Error: serverId and port must be valid integers.");
            System.exit(1);
            return;
        }

        try {
            String rmiHost = System.getProperty("java.rmi.server.hostname", "default (localhost/auto)");
            RMISearchServer server = new RMISearchServer(serverId);
            Registry registry = LocateRegistry.createRegistry(port);
            registry.rebind(SearchServer.BIND_NAME, server);

            System.out.println("==========================================");
            System.out.println("  RMI Search Server " + serverId + " Ready");
            System.out.println("  Registry Port : " + port);
            System.out.println("  Bind Name     : " + SearchServer.BIND_NAME);
            System.out.println("  RMI Hostname  : " + rmiHost);
            System.out.println("  Check Interval: " + CANCEL_CHECK_INTERVAL + " candidates");
            System.out.println("==========================================");
        } catch (Exception e) {
            System.err.println("Failed to start RMISearchServer " + serverId + " on port " + port + ": " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }
}
