/** Stand-in for Person 3's partitioner; keep the same signature. */
public final class Partitioner {

    private Partitioner() { }

    /** Splits [start, end) into 'parts' ranges {start, endExclusive}; the remainder goes to the first ranges. */
    public static long[][] split(long start, long end, int parts) {
        if (parts < 1) {
            throw new IllegalArgumentException("parts must be >= 1");
        }
        if (end < start) {
            throw new IllegalArgumentException("end must be >= start");
        }
        long total = end - start;
        long base = total / parts;
        long rem = total % parts;
        long[][] out = new long[parts][2];
        for (int i = 0; i < parts; i++) {
            long s = start + i * base + Math.min(i, rem);
            long size = base + (i < rem ? 1 : 0);
            out[i][0] = s;
            out[i][1] = s + size;
        }
        return out;
    }
}
