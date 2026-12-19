// File: 3_test_tools/PartitionVerificationTest.java
// Siti Aisah (Workload Partitioning Verification)

public class PartitionVerificationTest {

    public static void main(String[] args) {
        System.out.println("=== Partition Coverage & Overlap Verification ===\n");

        // Test 1: Uneven single-level division (10 items across 3 parts)
        verifySplit(0, 10, 3, "Uneven Single-Level Split (10 / 3)");

        // Test 2: Edge case where requested parts exceed total search space
        verifySplit(0, 2, 5, "Edge Case: Parts > Total Items (2 / 5)");

        // Test 3: Two-level split simulating 2 servers with uneven thread counts
        // (4-char search space with 62-char alphabet = 62^4 = 14,776,336)
        long total4Char = 14_776_336L;
        verifyTwoLevelSplit(0, total4Char, 2, 3, "Two-Level Split: 2 Servers x 3 Threads (4-char)");
        verifyTwoLevelSplit(0, total4Char, 2, 7, "Two-Level Split: 2 Servers x 7 Threads (4-char)");

        System.out.println("ALL TESTS PASSED: Complete coverage verified with no gaps or overlaps.");
    }

    private static void verifySplit(long start, long end, int parts, String label) {
        long[][] ranges = Partitioner.split(start, end, parts);
        long expectedStart = start;
        long totalCovered = 0;

        System.out.println("Test: " + label);
        for (int i = 0; i < ranges.length; i++) {
            long s = ranges[i][0];
            long e = ranges[i][1];
            long size = e - s;
            System.out.println("  Part " + i + ": [" + s + ", " + e + ") (size=" + size + ")");

            if (s != expectedStart) {
                throw new AssertionError("Gap/overlap at part " + i + ": expected " + expectedStart + ", got " + s);
            }
            expectedStart = e;
            totalCovered += size;
        }

        if (expectedStart != end || totalCovered != (end - start)) {
            throw new AssertionError("Coverage mismatch: expected " + (end - start) + ", got " + totalCovered);
        }
        System.out.println("  -> PASS (total=" + totalCovered + ")\n");
    }

    // Verifies Search Space -> Servers -> Worker Threads partitioning
    private static void verifyTwoLevelSplit(long start, long end, int servers, int threadsPerServer, String label) {
        System.out.println("Test: " + label);
        long[][] serverRanges = Partitioner.split(start, end, servers);
        long grandTotal = 0;
        long expectedGlobalStart = start;

        for (int s = 0; s < serverRanges.length; s++) {
            long sStart = serverRanges[s][0];
            long sEnd = serverRanges[s][1];
            System.out.println("  Server " + s + ": [" + sStart + ", " + sEnd + ") (size=" + (sEnd - sStart) + ")");

            if (sStart != expectedGlobalStart) {
                throw new AssertionError("Server gap/overlap at server " + s);
            }

            long[][] threadRanges = Partitioner.split(sStart, sEnd, threadsPerServer);
            long expectedThreadStart = sStart;
            for (int t = 0; t < threadRanges.length; t++) {
                long tStart = threadRanges[t][0];
                long tEnd = threadRanges[t][1];
                if (tStart != expectedThreadStart) {
                    throw new AssertionError("Thread gap/overlap at server " + s + ", thread " + t);
                }
                expectedThreadStart = tEnd;
                grandTotal += (tEnd - tStart);
            }
            expectedGlobalStart = sEnd;
        }

        if (grandTotal != (end - start)) {
            throw new AssertionError("Two-level coverage mismatch: expected " + (end - start) + ", got " + grandTotal);
        }
        System.out.println("  -> PASS (total=" + grandTotal + ")\n");
    }
}