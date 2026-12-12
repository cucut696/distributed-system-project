import java.util.List;

/** The coordinator's answer for one search. */
public final class SearchOutcome {
    public String searchId;
    public String hash;
    public int passwordLength;
    public int serverCount;
    public int threadsPerServer;

    public FinalStatus status;
    public String password;
    public int winnerServerId;
    public int winnerThreadId;
    public String message;

    public long endToEndNanos;  // request start to final result
    public long setupNanos;  // connect + ping part of endToEndNanos
    public long terminationDelayNanos = -1;  // match received to last cancel acknowledged, -1 if n/a
    public long terminationCompleteNanos = -1;  // request start to all results collected, -1 if n/a
    public boolean allCancelAcked = true;

    public List<ServerReport> reports;

    public long totalCandidates() {
        long sum = 0;
        for (ServerReport r : reports) {
            sum += r.candidates();
        }
        return sum;
    }
}
