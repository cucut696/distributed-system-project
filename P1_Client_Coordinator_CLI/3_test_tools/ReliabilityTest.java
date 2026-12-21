import java.io.File;
import java.io.FileWriter;

/**
 * Member 5(Nuraliya) - Reliability and Error Handling Test
 *
 * Tests whether the Coordinator correctly handles
 * an unavailable RMI server during startup.
 */
public class ReliabilityTest {

    private static final int UNAVAILABLE_PORT = 12991;

    public static void main(String[] args) throws Exception {

        System.out.println("=== Server Unavailability Test ===\n");

        File configFile = File.createTempFile(
                "reliability_test_", ".properties");

        try {
            try (FileWriter writer = new FileWriter(configFile)) {

                writer.write("server.1=127.0.0.1:" 
                        + UNAVAILABLE_PORT + "\n");

                writer.write("ping.timeout.seconds=2\n");
                writer.write("cancel.grace.seconds=5\n");
                writer.write("heartbeat.interval.seconds=1\n");
                writer.write("heartbeat.max.failures=3\n");
            }

            System.out.println("Test configuration created.");
            System.out.println("Unavailable server port: "
                    + UNAVAILABLE_PORT);
                    
             // Load the temporary server configuration
            ServerConfig config = ServerConfig.load(
                    configFile.getAbsolutePath());

            // Stop the search if the selected server is unavailable
            Coordinator coordinator = new Coordinator(
                    config, true, true);

            // Run a test search
            String testHash = "00000000000000000000000000000000";

            SearchOutcome outcome = coordinator.search(
                    testHash, 4, 1, 1, 10);

            System.out.println("\n--- Test Results ---");
            System.out.println("Final status: " + outcome.status);
            System.out.println("Message: " + outcome.message);

            // Verify that unavailable server is NOT reported as EXHAUSTED
            if (outcome.status != FinalStatus.INCOMPLETE) {
                throw new AssertionError(
                        "Expected INCOMPLETE but got " + outcome.status);
            }

            System.out.println(
                    "\nTEST PASSED: Unavailable server handled correctly.");

        } finally {
            configFile.deleteOnExit();
        }
    }
}