/** Checks that Partitioner covers the whole space with no gap or overlap for every server/thread combination. */
public class PartTest {
    public static void main(String[] a) {
        long checked = 0, bad = 0;
        for (int len = 2; len <= 6; len++) {
            long total = SearchSpace.total(len);
            for (int s = 1; s <= 2; s++) {
                long[][] sv = Partitioner.split(0, total, s);
                for (int t = 1; t <= 10; t++) {
                    long expectStart = 0, covered = 0;
                    for (int i = 0; i < s; i++) {
                        long[][] th = Partitioner.split(sv[i][0], sv[i][1], t);
                        for (int j = 0; j < t; j++) {
                            if (th[j][0] != expectStart || th[j][1] < th[j][0]) bad++;
                            expectStart = th[j][1];
                            covered += th[j][1] - th[j][0];
                        }
                    }
                    if (expectStart != total || covered != total) bad++;
                    checked++;
                }
            }
        }
        long[][] ex = Partitioner.split(0, 9025, 4);
        System.out.println("combinations checked: " + checked + ", errors: " + bad);
        System.out.print("A1 Figure 2 example (9025 over 4):");
        for (long[] r : ex) System.out.print(" [" + r[0] + "-" + (r[1] - 1) + "]");
        System.out.println();
    }
}
