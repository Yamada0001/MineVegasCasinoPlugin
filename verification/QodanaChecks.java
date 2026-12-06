import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.function.Consumer;
import org.joml.Vector3f;

/** Pure regression checks for SARIF-driven changes, not a Qodana engine replacement. */
public final class QodanaChecks {
    private static int checks;
    public static void main(String[] args) throws Exception {
        rngSequences();
        clampSpecialValues();
        boardCoordinates();
        pendingIdentity();
        plinkoPlanCompatibility();
        System.out.println("QodanaChecks: " + checks + " semantic regression checks passed");
    }

    private static void rngSequences() throws Exception {
        for (String name : new String[]{"games.blackjack.BlackjackTable", "games.derby.RacePlan", "games.plinko.PlinkoPlan", "games.slot.SpinPlan", "games.wheel.WheelPlan"}) {
            Class<?> type = Class.forName("com.minevegascasino.plugin." + name + "$Rng");
            Constructor<?> constructor = type.getDeclaredConstructor(long.class);
            constructor.setAccessible(true);
            Method next = type.getDeclaredMethod("nextLong");
            next.setAccessible(true);
            for (long seed : new long[]{0, 1, -1, Long.MIN_VALUE, Long.MAX_VALUE}) {
                Object rng = constructor.newInstance(seed);
                long state = seed;
                for (int i = 0; i < 100; i++) {
                    // Original algorithm, including deliberate two's-complement overflow.
                    long expected = state += -7046029254386353131L;
                    expected = (expected ^ expected >>> 30) * -4658895280553007687L;
                    expected = (expected ^ expected >>> 27) * -7723592293110705685L;
                    expected ^= expected >>> 31;
                    check((long) next.invoke(rng) == expected, "RNG sequence changed: " + name);
                }
            }
        }
    }

    private static void clampSpecialValues() throws Exception {
        for (String name : new String[]{"games.blackjack.BlackjackTask", "games.poker.PokerTask", "games.poker.PokerRound", "games.roulette.RoulettePlan"}) {
            Method clamp = Class.forName("com.minevegascasino.plugin." + name).getDeclaredMethod("clamp", double.class);
            clamp.setAccessible(true);
            for (double value : new double[]{Double.NaN, Double.NEGATIVE_INFINITY, -1, -0.0, 0.0, 0.5, 1, 2, Double.POSITIVE_INFINITY}) {
                double original = value < 0.0 ? 0.0 : value > 1.0 ? 1.0 : value;
                double actual = (double) clamp.invoke(null, value);
                check(Double.doubleToLongBits(actual) == Double.doubleToLongBits(original), "Clamp changed NaN or signed zero: " + name);
            }
        }
    }

    private static void boardCoordinates() throws Exception {
        Class<?> rig = Class.forName("com.minevegascasino.plugin.machine.Rig");
        for (String methodName : new String[]{"blackjackCell", "pokerCell", "plinkoCell", "wheelCell"}) {
            Method method = rig.getDeclaredMethod(methodName, int.class);
            method.setAccessible(true);
            for (int cell = 0; cell < 12; cell++) {
                Vector3f vector = (Vector3f) method.invoke(null, cell);
                int width = methodName.equals("blackjackCell") || methodName.equals("pokerCell") ? 4 : 3;
                // Wheel and plinko rows rise from the anchor block; blackjack/poker keep their table rows.
                int row = methodName.equals("plinkoCell") || methodName.equals("wheelCell")
                    ? cell / 3 : cell / width - (methodName.equals("blackjackCell") ? 0 : 1);
                check(vector.x == cell % width - 1, "Grid x changed");
                check((width == 4 ? vector.z : vector.y) == row, "Integer grid row was converted to fractional coordinates");
            }
        }
    }

    private static void pendingIdentity() throws Exception {
        Class<?> type = Class.forName("com.minevegascasino.plugin.util.ChatInput$Pending");
        Constructor<?> constructor = type.getDeclaredConstructor(Consumer.class, long.class);
        constructor.setAccessible(true);
        Object first = constructor.newInstance(null, 123L);
        Object second = constructor.newInstance(null, 123L);
        check(first.equals(first) && !first.equals(second), "Pending request CAS identity changed");
    }

    private static void plinkoPlanCompatibility() {
        for (long seed : new long[]{0, 1, -1, 42, Long.MIN_VALUE, Long.MAX_VALUE}) {
            for (int forced = -2; forced <= 10; forced++) {
                var plan = new com.minevegascasino.plugin.games.plinko.PlinkoPlan(seed, forced);
                long mixed = seed + -7046029254386353131L;
                mixed = (mixed ^ mixed >>> 30) * -4658895280553007687L;
                mixed = (mixed ^ mixed >>> 27) * -7723592293110705685L;
                mixed ^= mixed >>> 31;
                int expectedPath = forced >= 0 && forced < 9
                    ? (forced == 0 ? 0 : (1 << forced) - 1)
                    : (int)((mixed >>> 11) * 0x1.0p-53 * 256);
                check(plan.path() == expectedPath, "Plinko path/RNG changed");
                check(plan.pocket() == Integer.bitCount(expectedPath), "Plinko forced pocket changed");
                check(plan.landTick() == 55 && plan.resultTick() == 61 && plan.endTick() == 91,
                      "Plinko result timeline changed");
                for (int row = 0; row < 8; row++) {
                    check(plan.right(row) == ((expectedPath >> row & 1) != 0), "Plinko row direction changed");
                    check(plan.pinStruck(row) == 1 + Integer.bitCount(expectedPath & ((1 << row) - 1)), "Plinko pin changed");
                }
                for (int tick = -2; tick <= 95; tick++) {
                    double time = Math.max(0.0, tick);
                    double[] expected;
                    if (time >= 55) {
                        double elapsed = time - 55;
                        expected = new double[]{8.0 + 4.0 * Integer.bitCount(expectedPath),
                            12.6 + (elapsed < 4.0 ? 0.5 * Math.sin(Math.PI * elapsed / 4.0) : 0.0)};
                    } else {
                        int segment = 0;
                        while (segment < 8 && time >= (segment == 0 ? 5 : 5 + segment * 6)) segment++;
                        int start = segment == 0 ? 0 : 5 + (segment - 1) * 6;
                        int length = segment == 0 ? 5 : segment == 8 ? 8 : 6;
                        double progress = (time - start) / length;
                        double fromX = oldPlinkoX(expectedPath, segment);
                        double toX = oldPlinkoX(expectedPath, segment + 1);
                        double fromY = oldPlinkoY(segment);
                        double toY = oldPlinkoY(segment + 1);
                        double smooth = progress * progress * (3.0 - 2.0 * progress);
                        double wobble = Math.sin(Math.PI * progress) * (toX > fromX ? -0.55 : 0.55) * (1.0 - progress);
                        expected = new double[]{fromX + (toX - fromX) * smooth + wobble,
                            fromY + (toY - fromY) * (progress * progress)};
                    }
                    double[] actual = plan.at(tick);
                    check(Double.doubleToLongBits(actual[0]) == Double.doubleToLongBits(expected[0])
                          && Double.doubleToLongBits(actual[1]) == Double.doubleToLongBits(expected[1]),
                          "Plinko trajectory changed after record migration");
                }
            }
        }
    }

    private static double oldPlinkoX(int path, int point) {
        if (point <= 0) return 24.0;
        if (point >= 9) return 8.0 + Integer.bitCount(path) * 4.0;
        int row = point - 1;
        int pin = 1 + Integer.bitCount(path & ((1 << row) - 1));
        return 24.0 + (pin - (row + 2) / 2.0) * 4.0;
    }

    private static double oldPlinkoY(int point) {
        return point <= 0 ? 38.5 : point >= 9 ? 12.6 : 36.5 - (point - 1) * 3.0;
    }

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
}
