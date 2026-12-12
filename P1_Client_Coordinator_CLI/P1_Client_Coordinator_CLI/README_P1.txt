PERSON 1 - CLIENT, COORDINATOR AND CLI
=======================================
Needs JDK 17 or newer (tested with JDK 21). Run every command from THIS folder.

FOLDERS
  1_contract_shared/   Agreed by Persons 1, 2 and 3. Everyone must use identical copies.
                         SearchServer, SearchTask, ServerResult, CancelAck, ServerStatus,
                         SearchSpace (Assignment 1 charset, index order, MD5 helper),
                         Partitioner (Person 3 owns it; this is a stand-in with the same signature)
  2_person1_client/    Person 1's own code.
                         SearchClient (CLI, output, CSV), Coordinator (parallel dispatch, cancel,
                         timing, failure handling), ServerConfig, SearchOutcome, ServerReport, FinalStatus
  3_test_tools/        Not part of the final application.
                         DummyServer (stand-in for Person 2's server: --delay-us N slows it,
                         --crash-after-ms N kills it), PartTest (partition coverage check),
                         OrderTest (checks the enumeration order with the 4-character hash)
  servers.properties   Server addresses, ports and timeouts (no hard-coded values in the code)

BUILD
  Windows:  compile.bat          Linux/macOS:  ./compile.sh
  (classes go into the out folder)

TRY IT WITHOUT THE REAL SERVER
  Terminal 1:  java -cp out DummyServer 1099
  Terminal 2:  java -cp out DummyServer 1100
  Terminal 3:  java -cp out SearchClient 77aaa4dcce557f10d97b3ed037de33fb 3 2 4

  Assignment 1 hashes (passwords verified with this code):
    2-char  263a6fee6029b304bd1cf5ce0a782c6b   X&
    3-char  77aaa4dcce557f10d97b3ed037de33fb   =hA
    4-char  9d64f0e38b080d131c1a27140df4e13b   KJ3q

RUN
  java -cp out SearchClient <md5-hash> <password-length 2-6> <servers 1-2> <threads-per-server 1-10> [options]
  Options: --config <file>  --timeout <sec>  --continue-if-unreachable  --csv <file>
           --config-id <A|B|C>  --rep <n>  --warmup  --verbose
  Exit codes: 0 FOUND, 1 EXHAUSTED, 3 INCOMPLETE, 2 bad input.
  The default timeout is 7200 s; the 6-character case may need a larger --timeout.

TESTS
  java -cp out PartTest        (expect: errors: 0)
  java -cp out OrderTest       (expect: FOUND "KJ3q" ... inside Worker-4's range)

WHAT PERSON 2'S REAL SERVER MUST DO (same interface as DummyServer)
  - Bind an instance of SearchServer in an RMI registry under the name "SearchServer".
  - execute(task) blocks until: match found (FOUND), range finished (EXHAUSTED), or cancelled (CANCELLED).
  - Split the task range across task.threadCount threads with Partitioner.split.
  - Return per-thread candidate counts (including work done while stopping), local elapsed time
    (System.nanoTime, durations only) and cancelStopNanos.
  - cancel(searchId): safe to call twice; return only after all threads have stopped.
  - ping(): return true.
  - Configuration C: start each server with -Djava.rmi.server.hostname=<its own IP>.

DECISIONS TO CONFIRM WITH THE TEAM
  1. End-to-end time starts at the beginning of the request and includes connect + ping;
     the setup part is also printed separately so it can be subtracted.
  2. If a selected server is unreachable at startup the search is NOT started (INCOMPLETE).
     --continue-if-unreachable searches with the reachable servers instead.
  3. Password length is limited to 2-6, the same as Assignment 1.
  4. One CSV row is written per server per run (--csv); Person 4 may change the columns.
