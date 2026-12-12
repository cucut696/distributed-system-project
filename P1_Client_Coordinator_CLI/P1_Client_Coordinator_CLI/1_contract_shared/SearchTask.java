import java.io.Serializable;

/** One server's share of a search. */
public final class SearchTask implements Serializable {
    private static final long serialVersionUID = 1L;

    public final String searchId;
    public final String hash;
    public final int passwordLength;
    public final long startIndex;  // inclusive
    public final long endIndex;  // exclusive
    public final int serverId;
    public final int threadCount;

    public SearchTask(String searchId, String hash, int passwordLength,
                      long startIndex, long endIndex, int serverId, int threadCount) {
        this.searchId = searchId;
        this.hash = hash;
        this.passwordLength = passwordLength;
        this.startIndex = startIndex;
        this.endIndex = endIndex;
        this.serverId = serverId;
        this.threadCount = threadCount;
    }

    public long size() {
        return endIndex - startIndex;
    }
}
