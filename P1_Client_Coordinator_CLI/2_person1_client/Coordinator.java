import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Logical coordinator: splits the search space across servers, calls them in parallel, cancels the rest on a match,
 * and reports INCOMPLETE (never "not found") when a server fails or times out. End-to-end time includes connect + ping.
 */
public final class Coordinator {

    private static final long NANOS = 1_000_000_000L;

    private final ServerConfig cfg;
    private final boolean abortIfUnreachableAtStart;
    private final boolean verbose;
    private volatile Run current;

    public Coordinator(ServerConfig cfg, boolean abortIfUnreachableAtStart, boolean verbose) {
        this.cfg = cfg;
        this.abortIfUnreachableAtStart = abortIfUnreachableAtStart;
        this.verbose = verbose;
    }

    /** Runs one search and returns the outcome. */
    public SearchOutcome search(String hash, int length, int serverCount, int threadsPerServer, long timeoutSeconds) {
        Run run = new Run(hash, length, serverCount, threadsPerServer, timeoutSeconds);
        current = run;
        try {
            return run.execute();
        } finally {
            current = null;
            run.shutdown();
        }
    }

    /** Tells the servers to stop the running search (used on Ctrl+C). */
    public void cancelCurrent() {
        Run r = current;
        if (r != null) {
            r.emergencyCancel();
        }
    }

    private void log(String msg) {
        if (verbose) {
            System.err.println("[coordinator] " + msg);
        }
    }

    private static ThreadFactory daemon(final String name) {
        return new ThreadFactory() {
            private int n = 0;

            @Override
            public synchronized Thread newThread(Runnable r) {
                Thread t = new Thread(r, name + "-" + (++n));
                t.setDaemon(true);
                return t;
            }
        };
    }

    /** Short description of the root cause of an error. */
    static String describe(Throwable t) {
        if (t == null) {
            return "unknown error";
        }
        Throwable c = t;
        while (c.getCause() != null && c.getCause() != c) {
            c = c.getCause();
        }
        String m = c.getMessage();
        return c.getClass().getSimpleName() + (m == null ? "" : ": " + m);
    }

    private static final class Slot {
        final ServerConfig.Endpoint ep;
        final long start;
        final long end;
        volatile SearchServer stub;
        final AtomicBoolean done = new AtomicBoolean();
        volatile boolean processed;
        volatile boolean cancelRequested;
        volatile String state = "NOT_STARTED";
        volatile String reason;
        volatile ServerResult result;
        volatile ServerResult lateResult;
        volatile long cancelAckAtNanos = -1;
        volatile long cancelStopNanos = -1;
        volatile int heartbeatFailures;

        Slot(ServerConfig.Endpoint ep, long start, long end) {
            this.ep = ep;
            this.start = start;
            this.end = end;
        }
    }

    private static final class Attempt {
        final Slot slot;
        final ServerResult result;
        final Throwable error;

        Attempt(Slot slot, ServerResult result, Throwable error) {
            this.slot = slot;
            this.result = result;
            this.error = error;
        }
    }

    private final class Run {
        final String hash;
        final int length;
        final int serverCount;
        final int threads;
        final long timeoutSeconds;

        final long t0 = System.nanoTime();
        final String searchId = java.util.UUID.randomUUID().toString();
        final List<Slot> slots = new ArrayList<>();
        final List<Slot> reachable = new ArrayList<>();
        final List<Slot> broadcast = new ArrayList<>();
        final ExecutorService pool = Executors.newCachedThreadPool(daemon("rmi-call"));
        final ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor(daemon("heartbeat"));
        final BlockingQueue<Attempt> events = new LinkedBlockingQueue<>();
        final long graceNanos = cfg.cancelGraceSeconds * NANOS;

        Slot winner;
        long foundAt = -1;
        long dispatchAt = -1;
        long deadline;
        long decisionAt;
        long drainDoneAt = -1;
        boolean timedOut;
        boolean interrupted;

        Run(String hash, int length, int serverCount, int threads, long timeoutSeconds) {
            this.hash = hash;
            this.length = length;
            this.serverCount = serverCount;
            this.threads = threads;
            this.timeoutSeconds = timeoutSeconds;
        }

        void shutdown() {
            heartbeat.shutdownNow();
            pool.shutdownNow();
        }

        /** Runs the steps of one search in order. */
        SearchOutcome execute() {
            long total = SearchSpace.total(length);
            long[][] ranges = Partitioner.split(0, total, serverCount);
            for (int i = 0; i < serverCount; i++) {
                slots.add(new Slot(cfg.servers.get(i), ranges[i][0], ranges[i][1]));
            }
            log("search " + searchId + ": " + total + " candidates over " + serverCount + " server(s), "
                    + threads + " thread(s) each");

            preflight();

            boolean anyUnreachable = reachable.size() < slots.size();
            if (reachable.isEmpty() || (anyUnreachable && abortIfUnreachableAtStart)) {
                for (Slot s : reachable) {
                    s.state = "NOT_STARTED";
                    s.reason = "search not started because another server was unreachable";
                }
                decisionAt = System.nanoTime();
                return outcome("Search not started: a selected server was unreachable at startup.");
            }

            dispatch();
            startHeartbeat();
            searchLoop();

            if (winner != null) {
                finishAfterFound();
            } else if (timedOut || interrupted) {
                finishAfterTimeout();
            }
            cleanupFailedServers();
            return outcome(null);
        }

        /** Connects to and pings every server within one shared time limit. */
        void preflight() {
            Map<Slot, Future<SearchServer>> futures = new LinkedHashMap<>();
            for (final Slot s : slots) {
                futures.put(s, pool.submit(new Callable<SearchServer>() {
                    @Override
                    public SearchServer call() throws Exception {
                        Registry reg = LocateRegistry.getRegistry(s.ep.host, s.ep.port);
                        SearchServer stub = (SearchServer) reg.lookup(cfg.registryName);
                        stub.ping();
                        return stub;
                    }
                }));
            }
            long limit = System.nanoTime() + cfg.pingTimeoutSeconds * NANOS;
            for (Map.Entry<Slot, Future<SearchServer>> e : futures.entrySet()) {
                Slot s = e.getKey();
                Future<SearchServer> f = e.getValue();
                try {
                    s.stub = f.get(Math.max(1L, limit - System.nanoTime()), TimeUnit.NANOSECONDS);
                    reachable.add(s);
                } catch (TimeoutException ex) {
                    f.cancel(true);
                    s.state = "UNREACHABLE";
                    s.reason = "no response within " + cfg.pingTimeoutSeconds + " s";
                } catch (ExecutionException ex) {
                    s.state = "UNREACHABLE";
                    s.reason = describe(ex.getCause());
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    s.state = "UNREACHABLE";
                    s.reason = "interrupted while connecting";
                }
                if (!reachable.contains(s)) {
                    s.done.set(true);
                    s.processed = true;
                    log("server " + s.ep.id + " (" + s.ep + ") unreachable: " + s.reason);
                }
            }
        }

        /** Starts one blocking execute() per server, each on its own thread. */
        void dispatch() {
            dispatchAt = System.nanoTime();
            deadline = dispatchAt + timeoutSeconds * NANOS;
            for (final Slot s : reachable) {
                s.state = "RUNNING";
                final SearchTask task = new SearchTask(searchId, hash, length, s.start, s.end, s.ep.id, threads);
                log("dispatch to server " + s.ep.id + ": [" + s.start + ", " + s.end + ")");
                pool.submit(new Runnable() {
                    @Override
                    public void run() {
                        Attempt a;
                        try {
                            a = new Attempt(s, s.stub.execute(task), null);
                        } catch (Throwable t) {
                            a = new Attempt(s, null, t);
                        }
                        if (s.done.compareAndSet(false, true)) {
                            events.add(a);
                        } else if (a.result != null) {
                            s.lateResult = a.result;
                        }
                    }
                });
            }
        }

        /** Pings running servers regularly. */
        void startHeartbeat() {
            heartbeat.scheduleWithFixedDelay(new Runnable() {
                @Override
                public void run() {
                    try {
                        beat();
                    } catch (Throwable ignored) {
                    }
                }
            }, cfg.heartbeatIntervalSeconds, cfg.heartbeatIntervalSeconds, TimeUnit.SECONDS);
        }

        /** A server that misses too many pings in a row is declared lost. */
        void beat() {
            Map<Slot, Future<Boolean>> pings = new LinkedHashMap<>();
            for (final Slot s : reachable) {
                if (s.done.get()) {
                    continue;
                }
                pings.put(s, pool.submit(new Callable<Boolean>() {
                    @Override
                    public Boolean call() throws Exception {
                        return s.stub.ping();
                    }
                }));
            }
            long limit = System.nanoTime() + cfg.pingTimeoutSeconds * NANOS;
            for (Map.Entry<Slot, Future<Boolean>> e : pings.entrySet()) {
                Slot s = e.getKey();
                boolean ok = false;
                try {
                    ok = Boolean.TRUE.equals(e.getValue().get(Math.max(1L, limit - System.nanoTime()), TimeUnit.NANOSECONDS));
                } catch (Exception ex) {
                    e.getValue().cancel(true);
                }
                if (ok) {
                    s.heartbeatFailures = 0;
                } else if (++s.heartbeatFailures >= cfg.heartbeatMaxFailures && !s.done.get()) {
                    if (s.done.compareAndSet(false, true)) {
                        log("server " + s.ep.id + " stopped answering heartbeats");
                        events.add(new Attempt(s, null, new java.io.IOException(
                                "lost contact: no heartbeat answer " + s.heartbeatFailures + " times in a row")));
                    }
                }
            }
        }

        boolean anyUnprocessed() {
            for (Slot s : reachable) {
                if (!s.processed) {
                    return true;
                }
            }
            return false;
        }

        /** Waits until a match, all servers finish, or the timeout. */
        void searchLoop() {
            try {
                while (winner == null && anyUnprocessed()) {
                    long remaining = deadline - System.nanoTime();
                    if (remaining <= 0) {
                        timedOut = true;
                        break;
                    }
                    Attempt a = events.poll(Math.min(remaining, 200_000_000L), TimeUnit.NANOSECONDS);
                    if (a != null) {
                        handle(a);
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                interrupted = true;
            }
            decisionAt = System.nanoTime();
        }

        /** Records one server's final result or error; the first match wins. */
        void handle(Attempt a) {
            Slot s = a.slot;
            long now = System.nanoTime();
            s.processed = true;
            if (a.error != null) {
                s.state = "FAILED";
                String why = describe(a.error);
                s.reason = s.reason == null ? why : why + "; " + s.reason;
                log("server " + s.ep.id + " failed: " + s.reason);
                return;
            }
            ServerResult r = a.result;
            s.result = r;
            switch (r.status) {
                case FOUND:
                    if (winner == null) {
                        winner = s;
                        foundAt = now;
                        s.state = "FOUND";
                        log("FOUND by server " + s.ep.id + " thread " + r.threadId);
                    } else {
                        s.state = "FOUND_IGNORED";
                        s.reason = "second match ignored: the first result wins";
                    }
                    break;
                case EXHAUSTED:
                    s.state = "EXHAUSTED";
                    break;
                case CANCELLED:
                    s.state = "CANCELLED";
                    if (!s.cancelRequested) {
                        s.reason = "server reported CANCELLED but no cancel was sent";
                    }
                    break;
                default:
                    s.state = "FAILED";
                    s.reason = r.message == null ? "server reported FAILED" : r.message;
                    break;
            }
        }

        /** Cancels the servers still running and collects their final counts. */
        void finishAfterFound() {
            List<Slot> running = new ArrayList<>();
            for (Slot s : reachable) {
                if (!s.done.get()) {
                    running.add(s);
                }
            }
            broadcast.addAll(running);
            cancelAll(running, true);
            drain(foundAt + graceNanos);
        }

        /** Cancels everything still running after a timeout or interrupt. */
        void finishAfterTimeout() {
            drainQueue();
            List<Slot> running = new ArrayList<>();
            for (Slot s : reachable) {
                if (!s.processed && s.done.compareAndSet(false, true)) {
                    s.state = interrupted ? "ABORTED" : "TIMED_OUT";
                    s.reason = interrupted ? "search interrupted"
                            : "no result within " + timeoutSeconds + " s";
                    s.processed = true;
                    running.add(s);
                }
            }
            log((interrupted ? "interrupted" : "timeout") + ": cancelling " + running.size() + " server(s)");
            cancelAll(running, false);
            long until = System.nanoTime() + Math.min(graceNanos, NANOS);
            for (Slot s : running) {
                while (s.lateResult == null && System.nanoTime() < until) {
                    try {
                        Thread.sleep(20);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            drainDoneAt = System.nanoTime();
        }

        void drainQueue() {
            Attempt a;
            while ((a = events.poll()) != null) {
                handle(a);
            }
        }

        /** Collects the remaining results until the deadline. */
        void drain(long untilNanos) {
            try {
                while (anyUnprocessed()) {
                    long rem = untilNanos - System.nanoTime();
                    if (rem <= 0) {
                        break;
                    }
                    Attempt a = events.poll(Math.min(rem, 100_000_000L), TimeUnit.NANOSECONDS);
                    if (a != null) {
                        handle(a);
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            drainQueue();
            for (Slot s : reachable) {
                if (!s.processed) {
                    if (s.done.compareAndSet(false, true)) {
                        s.state = "TIMED_OUT";
                        s.reason = "no final result within " + cfg.cancelGraceSeconds + " s after the cancel";
                    }
                    s.processed = true;
                }
            }
            drainDoneAt = System.nanoTime();
        }

        /** Sends cancel to all targets in parallel; each ack time is stamped when its own call returns. */
        void cancelAll(List<Slot> targets, boolean markCancelRequested) {
            Map<Slot, Future<CancelAck>> futures = new LinkedHashMap<>();
            for (final Slot s : targets) {
                if (s.stub == null) {
                    continue;
                }
                if (markCancelRequested) {
                    s.cancelRequested = true;
                }
                futures.put(s, pool.submit(new Callable<CancelAck>() {
                    @Override
                    public CancelAck call() throws Exception {
                        CancelAck ack = s.stub.cancel(searchId);
                        s.cancelAckAtNanos = System.nanoTime() - t0;
                        return ack;
                    }
                }));
            }
            long limit = System.nanoTime() + graceNanos;
            for (Map.Entry<Slot, Future<CancelAck>> e : futures.entrySet()) {
                Slot s = e.getKey();
                try {
                    CancelAck ack = e.getValue().get(Math.max(1L, limit - System.nanoTime()), TimeUnit.NANOSECONDS);
                    s.cancelStopNanos = ack.stopNanos;
                } catch (TimeoutException ex) {
                    e.getValue().cancel(true);
                    s.reason = append(s.reason, "cancel not acknowledged within " + cfg.cancelGraceSeconds + " s");
                } catch (ExecutionException ex) {
                    s.reason = append(s.reason, "cancel failed: " + describe(ex.getCause()));
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }

        /** Best-effort cancel on failed servers so no task is left running. */
        void cleanupFailedServers() {
            List<Slot> targets = new ArrayList<>();
            for (Slot s : reachable) {
                if ("FAILED".equals(s.state) && s.cancelAckAtNanos < 0 && !s.cancelRequested) {
                    targets.add(s);
                }
            }
            if (!targets.isEmpty()) {
                log("clean-up cancel to " + targets.size() + " failed server(s)");
                cancelAll(targets, false);
            }
        }

        /** Cancels whatever is still running. */
        void emergencyCancel() {
            List<Slot> targets = new ArrayList<>();
            for (Slot s : reachable) {
                if (s.stub != null && !s.processed) {
                    targets.add(s);
                }
            }
            try {
                cancelAll(targets, true);
            } catch (RuntimeException ignored) {
            }
        }

        /** Builds the final result from the servers' states. */
        SearchOutcome outcome(String startMessage) {
            SearchOutcome o = new SearchOutcome();
            o.searchId = searchId;
            o.hash = hash;
            o.passwordLength = length;
            o.serverCount = serverCount;
            o.threadsPerServer = threads;
            o.setupNanos = (dispatchAt >= 0 ? dispatchAt : decisionAt) - t0;

            List<ServerReport> reports = new ArrayList<>();
            for (Slot s : slots) {
                ServerResult r = s.result != null ? s.result : s.lateResult;
                long stop = s.cancelStopNanos >= 0 ? s.cancelStopNanos : (r != null ? r.cancelStopNanos : -1);
                reports.add(new ServerReport(s.ep.id, s.ep.toString(), s.start, s.end, s.state, s.reason, r,
                        s.cancelAckAtNanos, stop));
            }
            o.reports = reports;

            if (winner != null) {
                o.status = FinalStatus.FOUND;
                o.password = winner.result.password;
                o.winnerServerId = winner.ep.id;
                o.winnerThreadId = winner.result.threadId;
                o.endToEndNanos = foundAt - t0;
                long lastAck = -1;
                for (Slot s : broadcast) {
                    if (s.cancelAckAtNanos >= 0) {
                        lastAck = Math.max(lastAck, s.cancelAckAtNanos);
                    } else {
                        o.allCancelAcked = false;
                    }
                }
                if (broadcast.isEmpty()) {
                    o.terminationDelayNanos = 0;
                } else if (lastAck >= 0) {
                    o.terminationDelayNanos = lastAck - o.endToEndNanos;
                }
                o.terminationCompleteNanos = drainDoneAt >= 0 ? drainDoneAt - t0 : -1;
                return o;
            }

            o.endToEndNanos = decisionAt - t0;
            if (timedOut || interrupted) {
                o.terminationCompleteNanos = drainDoneAt >= 0 ? drainDoneAt - t0 : -1;
            }
            boolean allExhausted = true;
            StringBuilder why = new StringBuilder();
            for (Slot s : slots) {
                if (!"EXHAUSTED".equals(s.state)) {
                    allExhausted = false;
                    if (why.length() > 0) {
                        why.append("; ");
                    }
                    why.append("Server-").append(s.ep.id).append(" (").append(s.ep).append("): ").append(s.state);
                    if (s.reason != null) {
                        why.append(" - ").append(s.reason);
                    }
                }
            }
            if (allExhausted) {
                o.status = FinalStatus.EXHAUSTED;
            } else {
                o.status = FinalStatus.INCOMPLETE;
                o.message = (startMessage != null ? startMessage + " " : "") + why;
            }
            return o;
        }
    }

    private static String append(String old, String more) {
        return old == null ? more : old + "; " + more;
    }
}
