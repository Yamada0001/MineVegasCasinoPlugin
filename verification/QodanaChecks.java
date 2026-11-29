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
                int row = cell / width - (methodName.equals("blackjackCell") ? 0 : 1);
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

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
}
