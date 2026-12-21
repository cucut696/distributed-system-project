import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.time.Instant;
import java.util.Locale;

/** Command line client. Exit codes: 0 found, 1 exhausted, 3 incomplete, 2 bad input. */
public final class SearchClient {

    private static final String USAGE =
            "Usage: java SearchClient <md5-hash> <password-length> <servers> <threads-per-server> [options]\n"
            + "  md5-hash             32 hexadecimal characters\n"
            + "  password-length      " + SearchSpace.MIN_LENGTH + " to " + SearchSpace.MAX_LENGTH + "\n"
            + "  servers              1 or 2\n"
            + "  threads-per-server   1 to 10\n"
            + "Options:\n"
            + "  --config <file>            server list and timeouts (default: servers.properties)\n"
            + "  --timeout <seconds>        stop waiting after this long and report INCOMPLETE (default: from config)\n"
            + "  --continue-if-unreachable  search with the reachable servers if one is down at startup\n"
            + "  --csv <file>               append raw results, one row per server, for the experiments\n"
            + "  --config-id <text>         label stored in the CSV (for example A, B or C)\n"
            + "  --rep <n>                  repetition number stored in the CSV\n"
            + "  --warmup                   mark this run as a warm-up run in the CSV\n"
            + "  --verbose                  print coordinator events to stderr\n";

    private static final class Args {
        String hash;
        int length;
        int servers;
        int threads;
        String configFile = "servers.properties";
        Long timeout;
        boolean continueIfUnreachable;
        String csv;
        String configId = "";
        int rep = 1;
        boolean warmup;
        boolean verbose;
    }

    public static void main(String[] argv) {
        System.exit(run(argv));
    }

    /** Validates input, runs the search, prints the result and returns the exit code. */
    static int run(String[] argv) {
        Args a;
        try {
            a = parse(argv);
        } catch (IllegalArgumentException e) {
            System.err.println("ERROR: " + e.getMessage());
            System.err.println();
            System.err.print(USAGE);
            return 2;
        }

        ServerConfig cfg;
        try {
            cfg = ServerConfig.load(a.configFile);
        } catch (IOException e) {
            System.err.println("ERROR: cannot read config file '" + a.configFile + "': " + e.getMessage());
            return 2;
        } catch (IllegalArgumentException e) {
            System.err.println("ERROR: " + e.getMessage());
            return 2;
        }
        if (a.servers > cfg.servers.size()) {
            System.err.println("ERROR: " + a.servers + " servers requested but '" + a.configFile
                    + "' only defines " + cfg.servers.size());
            return 2;
        }
        long timeout = a.timeout != null ? a.timeout : cfg.timeoutSeconds;

        printHeader(a, cfg, timeout);

        final Coordinator coordinator = new Coordinator(cfg, !a.continueIfUnreachable, a.verbose);
        Thread hook = new Thread(new Runnable() {
            @Override
            public void run() {
              System.out.println();
              System.out.println("----------------------------------------------");
              System.out.println("CANCELLATION REQUESTED (Ctrl+C)");
              System.out.println("Status: INCOMPLETE");
              System.out.println("The search was interrupted and is NOT a 'not found' result.");

              try {
                  coordinator.cancelCurrent();
                  System.out.println("Cancellation cleanup completed or attempted.");
               } catch (Exception e) {
                  System.out.println("Warning: cancellation cleanup encountered an error: "
                    + e.getMessage());
               }

               System.out.println("----------------------------------------------");
            }
         }, "cancel-on-exit");
         
        Runtime.getRuntime().addShutdownHook(hook);

        SearchOutcome o = coordinator.search(a.hash, a.length, a.servers, a.threads, timeout);

        try {
            Runtime.getRuntime().removeShutdownHook(hook);
        } catch (IllegalStateException ignored) {
        }

        printResult(o);
        if (a.csv != null) {
            try {
                writeCsv(a, o);
                System.out.println("Raw results appended to " + a.csv);
            } catch (IOException e) {
                System.err.println("WARNING: could not write CSV '" + a.csv + "': " + e.getMessage());
            }
        }
        switch (o.status) {
            case FOUND:
                return 0;
            case EXHAUSTED:
                return 1;
            default:
                return 3;
        }
    }

    /** Parses and validates the command line. */
    private static Args parse(String[] argv) {
        Args a = new Args();
        String[] pos = new String[4];
        int n = 0;
        for (int i = 0; i < argv.length; i++) {
            String s = argv[i];
            if (s.startsWith("--")) {
                switch (s) {
                    case "--config":
                        a.configFile = value(argv, ++i, s);
                        break;
                    case "--timeout":
                        a.timeout = wholeNumber(value(argv, ++i, s), "--timeout", 1, Integer.MAX_VALUE);
                        break;
                    case "--csv":
                        a.csv = value(argv, ++i, s);
                        break;
                    case "--config-id":
                        a.configId = value(argv, ++i, s);
                        break;
                    case "--rep":
                        a.rep = (int) wholeNumber(value(argv, ++i, s), "--rep", 1, Integer.MAX_VALUE);
                        break;
                    case "--warmup":
                        a.warmup = true;
                        break;
                    case "--continue-if-unreachable":
                        a.continueIfUnreachable = true;
                        break;
                    case "--verbose":
                        a.verbose = true;
                        break;
                    default:
                        throw new IllegalArgumentException("Unknown option '" + s + "'");
                }
            } else {
                if (n >= pos.length) {
                    throw new IllegalArgumentException("Too many arguments (expected exactly 4 before the options)");
                }
                pos[n++] = s;
            }
        }
        if (n != 4) {
            throw new IllegalArgumentException("Expected 4 arguments (hash, password length, servers, threads per server) but got " + n);
        }
        if (!SearchSpace.isValidHash(pos[0])) {
            throw new IllegalArgumentException("Hash must be exactly 32 hexadecimal characters (0-9, a-f) but got '" + pos[0] + "'");
        }
        a.hash = pos[0];
        a.length = (int) wholeNumber(pos[1], "Password length", SearchSpace.MIN_LENGTH, SearchSpace.MAX_LENGTH);
        a.servers = (int) wholeNumber(pos[2], "Number of servers", 1, 2);
        a.threads = (int) wholeNumber(pos[3], "Threads per server", 1, 10);
        return a;
    }

    private static String value(String[] argv, int i, String option) {
        if (i >= argv.length) {
            throw new IllegalArgumentException("Option " + option + " needs a value");
        }
        return argv[i];
    }

    private static long wholeNumber(String text, String what, long min, long max) {
        long v;
        try {
            v = Long.parseLong(text.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(what + " must be a whole number but got '" + text + "'");
        }
        if (v < min || v > max) {
            String range = max == Integer.MAX_VALUE ? "at least " + min : "between " + min + " and " + max;
            throw new IllegalArgumentException(what + " must be " + range + " but got " + v);
        }
        return v;
    }

    private static String secs(long nanos) {
        return String.format(Locale.ROOT, "%.4f", nanos / 1e9);
    }

    /** Prints the search settings and each server's assigned range. */
    private static void printHeader(Args a, ServerConfig cfg, long timeout) {
        long total = SearchSpace.total(a.length);
        long[][] ranges = Partitioner.split(0, total, a.servers);
        System.out.println("==============================================");
        System.out.println("     DISTRIBUTED MD5 PASSWORD SEARCH");
        System.out.println("==============================================");
        System.out.println("Target MD5 hash   : " + a.hash);
        System.out.println("Password length   : " + a.length);
        System.out.println("Servers           : " + a.servers);
        System.out.println("Threads per server: " + a.threads + " (total " + (a.servers * a.threads) + ")");
        System.out.println("Search space      : " + total + " candidates (indexes 0 - " + (total - 1) + ")");
        System.out.println("Timeout           : " + timeout + " seconds");
        System.out.println("----------------------------------------------");
        for (int i = 0; i < a.servers; i++) {
            System.out.println("Server-" + cfg.servers.get(i).id + " (" + cfg.servers.get(i) + ") assigned: "
                    + ranges[i][0] + " - " + (ranges[i][1] - 1));
        }
        System.out.println("----------------------------------------------");
        System.out.println("Searching... (Ctrl+C cancels the search on all servers)");
    }

    /** Prints the status, timings and the per-server table. */
    private static void printResult(SearchOutcome o) {
        System.out.println("----------------------------------------------");
        switch (o.status) {
            case FOUND:
                System.out.println("Status            : FOUND");
                System.out.println("Password found    : \"" + o.password + "\"");
                System.out.println("Found by          : Server-" + o.winnerServerId + ", Thread-" + o.winnerThreadId);
                break;
            case EXHAUSTED:
                System.out.println("Status            : EXHAUSTED (all " + SearchSpace.total(o.passwordLength)
                        + " candidates searched, no match)");
                break;
            default:
                System.out.println("Status            : INCOMPLETE (the search did NOT finish; this is not a \"not found\" result)");
                System.out.println("Reason            : " + o.message);
                break;
        }
        System.out.println("End-to-end time   : " + secs(o.endToEndNanos) + " seconds");
        System.out.println("  of which setup  : " + secs(o.setupNanos) + " seconds (connect + ping)");
        if (o.status == FinalStatus.FOUND) {
            System.out.println("Termination delay : "
                    + (o.terminationDelayNanos < 0 ? "n/a (no server acknowledged the cancel)" : secs(o.terminationDelayNanos) + " seconds")
                    + " (match received -> last cancel acknowledged)"
                    + (o.allCancelAcked ? "" : " [a server that did not acknowledge is left out]"));
        }
        if (o.terminationCompleteNanos >= 0) {
            System.out.println("All results in at : " + secs(o.terminationCompleteNanos) + " seconds after the request");
        }
        System.out.println("Candidates tested : " + o.totalCandidates());
        System.out.println("----------------------------------------------");
        System.out.println(String.format(Locale.ROOT, "%-8s %-21s %-13s %-27s %14s %12s %12s",
                "Server", "Endpoint", "State", "Assigned (inclusive)", "Candidates", "Local (s)", "Stop (s)"));
        for (ServerReport r : o.reports) {
            String local = r.result == null ? "-" : secs(r.result.localElapsedNanos);
            String stop = r.cancelStopNanos >= 0 ? secs(r.cancelStopNanos) : "-";
            System.out.println(String.format(Locale.ROOT, "%-8s %-21s %-13s %-27s %14d %12s %12s",
                    "Server-" + r.serverId, r.endpoint, r.state,
                    r.assignedStart + " - " + (r.assignedEnd - 1), r.candidates(), local, stop));
            if (r.reason != null) {
                System.out.println("         note: " + r.reason);
            }
            if (r.result != null && r.result.candidatesPerThread != null) {
                StringBuilder sb = new StringBuilder("         per thread:");
                for (int t = 0; t < r.result.candidatesPerThread.length; t++) {
                    sb.append(" T").append(t + 1).append('=').append(r.result.candidatesPerThread[t]);
                }
                System.out.println(sb);
            }
        }
        System.out.println("==============================================");
    }

    private static final String CSV_HEADER =
            "timestamp_utc,config_id,password_length,hash,servers,threads_per_server,total_threads,repetition,warmup,"
            + "final_status,end_to_end_s,setup_s,termination_delay_s,all_results_in_s,total_candidates,"
            + "found_password,found_by_server,found_by_thread,"
            + "server_id,server_endpoint,server_state,assigned_start,assigned_end_exclusive,assigned_count,"
            + "candidates_evaluated,local_elapsed_s,cancel_stop_s,cancel_ack_at_s,note";

    private static String q(String s) {
        if (s == null) {
            return "";
        }
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    private static String sec(long nanos) {
        return nanos < 0 ? "" : String.format(Locale.ROOT, "%.6f", nanos / 1e9);
    }

    /** Appends one row per server to the CSV file. */
    private static void writeCsv(Args a, SearchOutcome o) throws IOException {
        File f = new File(a.csv);
        boolean needHeader = !f.exists() || f.length() == 0;
        try (PrintWriter w = new PrintWriter(new FileWriter(f, true))) {
            if (needHeader) {
                w.println(CSV_HEADER);
            }
            String stamp = Instant.now().toString();
            for (ServerReport r : o.reports) {
                w.println(String.join(",",
                        stamp, q(a.configId), String.valueOf(a.length), a.hash, String.valueOf(a.servers),
                        String.valueOf(a.threads), String.valueOf(a.servers * a.threads), String.valueOf(a.rep),
                        String.valueOf(a.warmup), o.status.name(), sec(o.endToEndNanos), sec(o.setupNanos),
                        sec(o.terminationDelayNanos), sec(o.terminationCompleteNanos),
                        String.valueOf(o.totalCandidates()),
                        q(o.password), o.winnerServerId == 0 ? "" : String.valueOf(o.winnerServerId),
                        o.winnerThreadId == 0 ? "" : String.valueOf(o.winnerThreadId),
                        String.valueOf(r.serverId), q(r.endpoint), r.state,
                        String.valueOf(r.assignedStart), String.valueOf(r.assignedEnd),
                        String.valueOf(r.assignedCount()), String.valueOf(r.candidates()),
                        r.result == null ? "" : sec(r.result.localElapsedNanos),
                        sec(r.cancelStopNanos), sec(r.cancelAckAtNanos), q(r.reason)));
            }
        }
    }
}
