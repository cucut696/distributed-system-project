import java.rmi.Remote;
import java.rmi.RemoteException;

/** Remote interface every RMI search server implements; bound in the registry as BIND_NAME. */
public interface SearchServer extends Remote {

    String BIND_NAME = "SearchServer";

    /** Blocks until the range is searched, a match is found, or the search is cancelled. */
    ServerResult execute(SearchTask task) throws RemoteException;

    /** Stops the search; returns only after all worker threads have stopped. */
    CancelAck cancel(String searchId) throws RemoteException;

    /** Liveness check, also used as a heartbeat. */
    boolean ping() throws RemoteException;
}
