import java.util.Arrays;
/** Checks the Assignment 1 index order with the 4-character hash (password KJ3q). */
public class OrderTest {
    public static void main(String[] a) {
        byte[] target = SearchSpace.hexToBytes("9d64f0e38b080d131c1a27140df4e13b");
        java.security.MessageDigest md = SearchSpace.newMd5();
        for (long idx = 30543985L; idx < 40725312L; idx++) {
            String c = SearchSpace.candidate(idx, 4);
            if (Arrays.equals(SearchSpace.md5(md, c), target)) {
                System.out.println("order B (last char least significant): FOUND \"" + c + "\" at index " + idx + " -> inside Worker-4's range");
                return;
            }
        }
        System.out.println("not found in Worker-4's range with order B");
    }
}
