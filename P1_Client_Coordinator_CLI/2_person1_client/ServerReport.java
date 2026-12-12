/** Result for one server after a search. */
public final class ServerReport {
    public final int serverId;
    public final String endpoint;
    public final long assignedStart;
    public final long assignedEnd;
    public final String state;  // FOUND, EXHAUSTED, CANCELLED, FAILED, UNREACHABLE, TIMED_OUT, ABORTED, NOT_STARTED or FOUND_IGNORED
    public final String reason;
    public final ServerResult result;
    public final long cancelAckAtNanos;  // -1 if none
    public final long cancelStopNanos;  // -1 if unknown

    public ServerReport(int serverId, String endpoint, long assignedStart, long assignedEnd, String state,
                        String reason, ServerResult result, long cancelAckAtNanos, long cancelStopNanos) {
        this.serverId = serverId;
        this.endpoint = endpoint;
        this.assignedStart = assignedStart;
        this.assignedEnd = assignedEnd;
        this.state = state;
        this.reason = reason;
        this.result = result;
        this.cancelAckAtNanos = cancelAckAtNanos;
        this.cancelStopNanos = cancelStopNanos;
    }

    public long candidates() {
        return result == null ? 0 : result.totalCandidates();
    }

    public long assignedCount() {
        return assignedEnd - assignedStart;
    }
}
