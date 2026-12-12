import com.minevegascasino.plugin.games.slot.Odds;
import java.util.Arrays;
import java.util.Random;

/** Deterministic oracles use the input arrays, never Odds' own probability or payout helpers. */
public final class OddsProperties {
    private static final int MAX = Integer.MAX_VALUE;

    public static void main(String[] args) {
        reject();
        reject(0, 0);
        reject(1, -1, 2);
        reject(MAX, 1);
        reject(MAX, MAX, 3);
        Random source = new Random(0x51A70DDL);
        check(new int[]{1}, source);
        check(new int[]{0, 2, 0, 0, 1, 0}, source);
        check(new int[]{0, MAX, 0}, source);
        for (int size : new int[]{63, 64, 65, 257, 4096}) {
            int[] sparse = new int[size];
            sparse[1] = 1;
            sparse[size / 2] = MAX - 2;
            sparse[size - 2] = 1;
            check(sparse, source);
            sparse[size - 1] = 1;
            reject(sparse);
        }
        for (int trial = 0; trial < 512; trial++) {
            int[] weights = new int[1 + source.nextInt(trial % 2 == 0 ? 24 : 512)];
            for (int i = 0; i < weights.length; i++) weights[i] = source.nextInt(4);
            weights[source.nextInt(weights.length)]++;
            check(weights, source);
        }
        System.out.println("OddsProperties: 512 generated tables and boundary cases passed");
    }

    private static void reject(int... weights) {
        try {
            new Odds(weights, new double[weights.length], new double[weights.length]);
            throw new AssertionError("accepted invalid weights: " + Arrays.toString(weights));
        } catch (IllegalArgumentException expected) {
            // Invalid distributions must fail at construction, not on the first pick.
        }
    }

    private static void check(int[] weights, Random source) {
        int n = weights.length;
        int total = Math.toIntExact(Arrays.stream(weights).asLongStream().sum());
        double[] pair = new double[n], triple = new double[n];
        for (int i = 0; i < n; i++) {
            pair[i] = source.nextInt(5) / 3.0;
            triple[i] = source.nextInt(7) / 5.0;
        }
        Odds odds = new Odds(weights, pair, triple);
        if (odds.totalWeight() != total) throw new AssertionError("wrong total for n=" + n);
        Ticket ticket = new Ticket(total);
        int start = 0;
        for (int i = 0; i < n; i++) {
            if (odds.probability(i) != (double) weights[i] / total) throw new AssertionError("probability at " + i);
            int end = start + weights[i];
            if (weights[i] > 0) {
                // Exhaust ordinary distributions; probe both edges of every interval at MAX.
                if (total == MAX) {
                    ticket.verify(odds, start, i);
                    ticket.verify(odds, end - 1, i);
                } else {
                    for (int draw = start; draw < end; draw++) ticket.verify(odds, draw, i);
                }
            }
            start = end;
        }
        long seed = source.nextLong();
        Random actual = new Random(seed), oracle = new Random(seed);
        for (int spin = 0; spin < 64; spin++) {
            int[] reels = odds.spin(actual);
            if (reels.length != 3) throw new AssertionError("spin length");
            for (int reel : reels) {
                int remaining = oracle.nextInt(total);
                int index = 0;
                while (remaining >= weights[index]) remaining -= weights[index++];
                if (reel != index) throw new AssertionError("spin " + spin + ", seed=" + seed);
            }
        }
        if (oracle.nextLong() != actual.nextLong()) throw new AssertionError("random stream, seed=" + seed);
        if (n <= 24) checkEnumeration(odds, weights, pair, triple, total);
    }

    private static final class Ticket extends Random {
        private final int total;
        private int draw, calls;

        Ticket(int total) { super(0); this.total = total; }

        @Override public int nextInt(int bound) {
            if (bound != total) throw new AssertionError("wrong random bound: " + bound);
            calls++;
            return draw;
        }

        void verify(Odds odds, int value, int expected) {
            draw = value;
            calls = 0;
            int actual = odds.pick(this);
            if (actual != expected || calls != 1) {
                throw new AssertionError("draw=" + draw + ", expected=" + expected + ", actual=" + actual + ", calls=" + calls);
            }
        }
    }

    private static void checkEnumeration(Odds odds, int[] weights, double[] pair, double[] triple, int total) {
        double rtp = 0, hits = 0;
        for (int a = 0; a < weights.length; a++) {
            for (int b = 0; b < weights.length; b++) {
                for (int c = 0; c < weights.length; c++) {
                    double pay = a != b ? 0 : a == c ? triple[a] : pair[a];
                    if (pay == 0) continue;
                    double p = ((double) weights[a] / total) * ((double) weights[b] / total) * ((double) weights[c] / total);
                    rtp += p * pay;
                    hits += p;
                }
            }
        }
        for (int pass = 0; pass < 2; pass++) {
            if (Double.doubleToLongBits(odds.rtpByEnumeration()) != Double.doubleToLongBits(rtp)
                    || Double.doubleToLongBits(odds.hitRateByEnumeration()) != Double.doubleToLongBits(hits)) {
                throw new AssertionError("enumeration pass " + pass + ": " + Arrays.toString(weights));
            }
        }
    }
}
