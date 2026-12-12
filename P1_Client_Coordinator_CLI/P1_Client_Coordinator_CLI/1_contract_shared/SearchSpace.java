import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Assignment 1 character set (ASCII 32-126) and index order, shared by client and servers. */
public final class SearchSpace {

    public static final int CHAR_MIN = 32;
    public static final int CHAR_COUNT = 95;
    public static final int MIN_LENGTH = 2;
    public static final int MAX_LENGTH = 6;

    private SearchSpace() { }

    /** Number of candidates: 95^length. */
    public static long total(int length) {
        long t = 1;
        for (int i = 0; i < length; i++) {
            t *= CHAR_COUNT;
        }
        return t;
    }

    /** Index to candidate; the last character is the least significant digit. */
    public static String candidate(long index, int length) {
        char[] pw = new char[length];
        for (int i = length - 1; i >= 0; i--) {
            pw[i] = (char) (CHAR_MIN + (index % CHAR_COUNT));
            index /= CHAR_COUNT;
        }
        return new String(pw);
    }

    /** True for exactly 32 hexadecimal characters. */
    public static boolean isValidHash(String hash) {
        return hash != null && hash.matches("[0-9a-fA-F]{32}");
    }

    /** Converts a hex string to bytes. */
    public static byte[] hexToBytes(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }

    /** MessageDigest is not thread-safe, so each thread needs its own. */
    public static MessageDigest newMd5() {
        try {
            return MessageDigest.getInstance("MD5");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 not available", e);
        }
    }

    /** MD5 of the candidate as US-ASCII bytes. */
    public static byte[] md5(MessageDigest md, String candidate) {
        return md.digest(candidate.getBytes(StandardCharsets.US_ASCII));
    }
}
