import java.io.Serializable;

/** What a server returns when its part ends; durations only, never timestamps (clocks differ between machines). */
public final class ServerResult implements Serializable {
    private static final long serialVersionUID = 1L;

    public final String searchId;
    public final int serverId;
    public final ServerStatus status;
    public final String password;
    public final int threadId;
    public final long[] candidatesPerThread;
    public final long localElapsedNanos;
    public final long cancelStopNanos;  // -1 if never cancelled
    public final String message;

    public ServerResult(String searchId, int serverId, ServerStatus status, String password, int threadId,
                        long[] candidatesPerThread, long localElapsedNanos, long cancelStopNanos, String message) {
        this.searchId = searchId;
        this.serverId = serverId;
        this.status = status;
        this.password = password;
        this.threadId = threadId;
        this.candidatesPerThread = candidatesPerThread;
        this.localElapsedNanos = localElapsedNanos;
        this.cancelStopNanos = cancelStopNanos;
        this.message = message;
    }

    public long totalCandidates() {
        long sum = 0;
        if (candidatesPerThread != null) {
            for (long c : candidatesPerThread) {
                sum += c;
            }
        }
        return sum;
    }
}
