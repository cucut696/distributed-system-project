import java.io.Serializable;

/** Returned by cancel() once all worker threads have stopped. */
public final class CancelAck implements Serializable {
    private static final long serialVersionUID = 1L;

    public final String searchId;
    public final int serverId;
    public final boolean wasRunning;
    public final long stopNanos;

    public CancelAck(String searchId, int serverId, boolean wasRunning, long stopNanos) {
        this.searchId = searchId;
        this.serverId = serverId;
        this.wasRunning = wasRunning;
        this.stopNanos = stopNanos;
    }
}
