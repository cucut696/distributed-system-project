import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

/** Test stand-in for Person 2's server: really searches its range. --delay-us N slows it, --crash-after-ms N kills it. */
public class DummyServer extends UnicastRemoteObject implements SearchServer {
    private static final long serialVersionUID = 1L;

    private final long delayNanos;
    private final long crashAfterMs;
    private final ConcurrentHashMap<String, Run> runs = new ConcurrentHashMap<>();

    private static final class Run {
        final int serverId;
        volatile boolean cancel;
        volatile long cancelReceivedNanos = -1;
        volatile long finishedAtNanos;
        volatile String password;
        final AtomicInteger winnerThread = new AtomicInteger(0);
        final CountDownLatch finished = new CountDownLatch(1);

        Run(int serverId) {
            this.serverId = serverId;
        }
    }

    public DummyServer(long delayNanos, long crashAfterMs) throws RemoteException {
        super();
        this.delayNanos = delayNanos;
        this.crashAfterMs = crashAfterMs;
    }

    @Override
    public boolean ping() {
        return true;
    }

    /** Searches the range with the requested number of threads. */
    @Override
    public ServerResult execute(final SearchTask task) throws RemoteException {
        final Run run = new Run(task.serverId);
        runs.put(task.searchId, run);
        final long t0 = System.nanoTime();
        System.out.println("[server " + task.serverId + "] execute " + task.startIndex + " - " + (task.endIndex - 1)
                + " with " + task.threadCount + " thread(s)");
        if (crashAfterMs > 0) {
            Thread killer = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Thread.sleep(crashAfterMs);
                    } catch (InterruptedException ignored) {
                        return;
                    }
                    System.out.println("[server " + task.serverId + "] simulated crash");
                    Runtime.getRuntime().halt(137);
                }
            });
            killer.setDaemon(true);
            killer.start();
        }
        try {
            final long[][] parts = Partitioner.split(task.startIndex, task.endIndex, task.threadCount);
            final long[] counts = new long[task.threadCount];
            final byte[] target = SearchSpace.hexToBytes(task.hash);
            Thread[] workers = new Thread[task.threadCount];
            for (int i = 0; i < workers.length; i++) {
                final int id = i;
                workers[i] = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        MessageDigest md = SearchSpace.newMd5();
                        long n = 0;
                        for (long idx = parts[id][0]; idx < parts[id][1]; idx++) {
                            if (run.cancel || run.winnerThread.get() != 0) {
                                break;
                            }
                            String cand = SearchSpace.candidate(idx, task.passwordLength);
                            n++;
                            if (Arrays.equals(SearchSpace.md5(md, cand), target)) {
                                if (run.winnerThread.compareAndSet(0, id + 1)) {
                                    run.password = cand;
                                }
                                break;
                            }
                            if (delayNanos > 0 && (n & 1023) == 0) {
                                LockSupport.parkNanos(delayNanos);
                            }
                        }
                        counts[id] = n;
                    }
                }, "Worker-" + (id + 1));
                workers[i].start();
            }
            for (Thread w : workers) {
                w.join();
            }
            run.finishedAtNanos = System.nanoTime();
            run.finished.countDown();

            ServerStatus status = run.winnerThread.get() != 0 ? ServerStatus.FOUND
                    : (run.cancel ? ServerStatus.CANCELLED : ServerStatus.EXHAUSTED);
            long stop = run.cancelReceivedNanos >= 0 ? run.finishedAtNanos - run.cancelReceivedNanos : -1;
            return new ServerResult(task.searchId, task.serverId, status, run.password, run.winnerThread.get(),
                    counts, run.finishedAtNanos - t0, stop, null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            run.finished.countDown();
            return new ServerResult(task.searchId, task.serverId, ServerStatus.FAILED, null, 0,
                    new long[task.threadCount], System.nanoTime() - t0, -1, "interrupted");
        }
    }

    /** Stops the search and waits until all threads have stopped. */
    @Override
    public CancelAck cancel(String searchId) throws RemoteException {
        Run run = runs.get(searchId);
        if (run == null) {
            return new CancelAck(searchId, 0, false, 0);
        }
        boolean wasRunning = run.finished.getCount() > 0;
        run.cancelReceivedNanos = System.nanoTime();
        run.cancel = true;
        try {
            run.finished.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        long stop = wasRunning ? Math.max(0, run.finishedAtNanos - run.cancelReceivedNanos) : 0;
        System.out.println("[server " + run.serverId + "] cancel acknowledged (stopped in " + stop / 1000 + " us)");
        return new CancelAck(searchId, run.serverId, wasRunning, stop);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("Usage: java DummyServer <port> [--delay-us N] [--crash-after-ms N]");
            System.exit(2);
        }
        int port = Integer.parseInt(args[0]);
        long delayNanos = 0;
        long crashMs = 0;
        for (int i = 1; i + 1 < args.length; i += 2) {
            if (args[i].equals("--delay-us")) {
                delayNanos = Long.parseLong(args[i + 1]) * 1000L;
            } else if (args[i].equals("--crash-after-ms")) {
                crashMs = Long.parseLong(args[i + 1]);
            }
        }
        DummyServer server = new DummyServer(delayNanos, crashMs);
        Registry registry = LocateRegistry.createRegistry(port);
        registry.rebind(SearchServer.BIND_NAME, server);
        System.out.println("DummyServer ready on port " + port + " (delay " + delayNanos / 1000 + " us, crash after " + crashMs + " ms)");
    }
}
