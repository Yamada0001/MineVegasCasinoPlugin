package com.minevegascasino.plugin.games.shared;

import com.minevegascasino.plugin.games.slot.Odds;
import com.minevegascasino.plugin.machine.Machine;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.entity.Player;

/** Reproducible state-machine and boundary properties against the packaged classes. */
public final class ResultPropertyChecks {
    public static void main(String[] args) throws Exception {
        Random random = new Random(0xC45110);
        checkPayments();
        GameResults results = new GameResults();
        var ids = List.of(new UUID(0, 1), new UUID(0, 2), new UUID(0, 3));
        checkExpiry(results, ids.getFirst());
        record Entry(long ticket, Consumer<Player> result) {}
        var model = ids.stream().map(id -> new ArrayDeque<Entry>()).toList();
        for (int i = 0; i < 20_000; i++) {
            int index = random.nextInt(ids.size());
            var id = ids.get(index);
            var queue = model.get(index);
            switch (random.nextInt(10)) {
                case 0 -> { results.clear(); model.forEach(ArrayDeque::clear); }
                case 1, 2, 3 -> {
                    var next = queue.poll();
                    require(results.poll(id) == (next == null ? null : next.result()), "wrong, repeated or out-of-order delivery", i);
                    if (next != null) require(!results.pending(id, next.ticket()), "delivered result retained", i);
                }
                case 4, 5 -> {
                    var expired = queue.peekLast();
                    if (expired != null) { results.expire(id, expired.ticket()); queue.removeLast(); }
                }
                default -> {
                    int token = i;
                    Consumer<Player> result = player -> { throw new AssertionError(token); };
                    queue.addLast(new Entry(results.enqueue(id, result), result));
                }
            }
        }
        for (int trial = 0; trial < 512; trial++) {
            int size = 1 + random.nextInt(24);
            int[] weights = new int[size];
            double[] pair = new double[size], triple = new double[size];
            for (int reel = 0; reel < size; reel++) {
                weights[reel] = random.nextInt(31);
                pair[reel] = random.nextInt(501) / 7.0;
                triple[reel] = random.nextInt(501) / 11.0;
            }
            weights[0]++;
            var odds = new Odds(weights, pair, triple);
            require(Double.doubleToLongBits(odds.rtpByEnumeration()) == Double.doubleToLongBits(cubic(odds, true)), "RTP bit equivalence", trial);
            require(Double.doubleToLongBits(odds.hitRateByEnumeration()) == Double.doubleToLongBits(cubic(odds, false)), "hit-rate bit equivalence", trial);
        }
        if (args.length > 0 && args[0].equals("benchmark")) benchmark();
        var arcade = Class.forName("com.minevegascasino.plugin.games.arcade.ArcadeRound");
        var broadcast = arcade.getDeclaredMethod("shouldBroadcast", long.class, long.class, double.class, long.class);
        broadcast.setAccessible(true);
        for (int i = 0; i < 10_000; i++) {
            long bet = random.nextInt(101) - 1L, payout = random.nextInt(1_001);
            long minPayout = random.nextInt(1_001);
            int quarters = random.nextInt(41);
            boolean expected = bet > 0 && payout > bet && quarters > 0
                && 4 * payout >= bet * quarters && payout >= minPayout;
            require((boolean) broadcast.invoke(null, payout, bet, quarters / 4.0, minPayout) == expected, "jackpot threshold", i);
        }
        for (Machine.Kind kind : Machine.Kind.values()) for (int i = 0; i < 128; i++) {
            Machine machine = new Machine(kind, "source", "world", 0, 64, 0, 0);
            Machine copy = new Machine(kind, "target", "world", 0, 64, 0, 0);
            double baseline = 1 + random.nextInt(10), special = 11 + random.nextInt(10);
            machine.payoutFactor(baseline);
            machine.playerFactor(ids.getFirst(), special);
            machine.copyPlayerFactorsTo(copy);
            require(machine.payoutFactor(ids.getFirst()) == special && machine.payoutFactor(ids.getLast()) == baseline, "factor isolation", i);
            machine.clearPlayerFactor(ids.getFirst());
            require(machine.payoutFactor(ids.getFirst()) == baseline && copy.payoutFactor(ids.getFirst()) == special, "clear/copy isolation", i);
        }
        System.out.println("ResultPropertyChecks: 10,000 animation payments, 20,000 queue transitions, 10,000 jackpot cases, payout override isolation, and 512 odds vectors passed");
    }

    private static void checkExpiry(GameResults results, UUID id) {
        Consumer<Player> same = player -> {};
        long first = results.enqueue(id, same);
        long second = results.enqueue(id, same);
        results.expire(id, second);
        require(results.pending(id, first) && !results.pending(id, second), "expiry removed wrong occurrence", 0);
        require(results.poll(id) == same && !results.pending(id, first), "inline delivery still scheduled", 1);
        long beforeClear = results.enqueue(id, same);
        results.clear();
        long current = results.enqueue(id, same);
        results.expire(id, first);
        results.expire(id, beforeClear);
        require(results.pending(id, current) && results.poll(id) == same && results.poll(id) == null, "stale expiry", 2);
    }

    private static void checkPayments() {
        Machine concurrent = new Machine(Machine.Kind.SICBO, "totals", "world", 0, 64, 0, 0);
        java.util.stream.IntStream.range(0, 40_000).parallel().forEach(index -> {
            concurrent.recordRound(7, 11);
            var snapshot = concurrent.totals();
            require(snapshot.moneyIn() == 7 * snapshot.spins() && snapshot.moneyOut() == 11 * snapshot.spins(), "Torn totals", index);
        });
        require(concurrent.totals().spins() == 40_000, "Lost concurrent rounds", 0);
        Random random = new Random(0xD3F0517);
        Machine machine = new Machine(Machine.Kind.SLOT, "test", "world", 0, 64, 0, 0);
        long in = 0, out = 0;
        for (int i = 0; i < 10_000; i++) {
            int bet = 1 + random.nextInt(100);
            long due = i % 5 == 0 ? 0 : 1 + random.nextInt(1000);
            boolean accepted = random.nextBoolean();
            int[] calls = {0};
            var payment = GameResults.account(machine, bet, due, amount -> {
                if (amount != due) throw new AssertionError("deposit amount changed");
                calls[0]++;
                return accepted;
            });
            long paid = accepted ? due : 0;
            in += bet;
            out += paid;
            require(calls[0] == (due > 0 ? 1 : 0), "unexpected deposit count", i);
            require(payment.paid() == paid && payment.failed() == (due > 0 && !accepted), "ledger amount/status", i);
            require(machine.totals().moneyIn() == in && machine.totals().moneyOut() == out && machine.totals().spins() == i + 1, "machine totals", i);
            int quarters = random.nextInt(41);
            long minimum = random.nextInt(1001);
            boolean expected = paid > 0 && quarters > 0 && 4 * paid >= bet * quarters && paid >= minimum;
            require(payment.shouldBroadcast((double) due / bet, quarters / 4.0, minimum) == expected, "animation jackpot", i);
            require(payment.shouldBroadcast(2.5, 2.5, due) == (paid > 0), "slot multiplier or exact threshold", i);
        }
    }

    private static double cubic(Odds odds, boolean weighted) {
        double total = 0;
        for (int first = 0; first < odds.size(); first++) {
            for (int middle = 0; middle < odds.size(); middle++) {
                for (int last = 0; last < odds.size(); last++) {
                    double pay = odds.multiplier(first, middle, last);
                    if (pay != 0.0) {
                        double p = odds.probability(first) * odds.probability(middle) * odds.probability(last);
                        total += weighted ? p * pay : p;
                    }
                }
            }
        }
        return total;
    }

    private static volatile double sink;

    private static void benchmark() {
        for (int n : new int[]{16, 64, 256, 512}) {
            int[] weights = new int[n];
            double[] pair = new double[n], triple = new double[n];
            for (int i = 0; i < n; i++) { weights[i] = 1 + i % 17; pair[i] = i % 5; triple[i] = i % 19; }
            var odds = new Odds(weights, pair, triple);
            int repeats = Math.max(2, 4_000_000 / (n * n * n));
            sample(odds, false, repeats); sample(odds, true, repeats * 32);
            double[] old = new double[5], optimized = new double[5];
            for (int i = 0; i < 5; i++) { old[i] = sample(odds, false, repeats); optimized[i] = sample(odds, true, repeats * 32); }
            java.util.Arrays.sort(old); java.util.Arrays.sort(optimized);
            System.out.printf(java.util.Locale.ROOT, "n=%d cubic %.0f ns/op quadratic %.0f ns/op ratio %.2fx%n", n, old[2], optimized[2], old[2] / optimized[2]);
        }
    }

    private static double sample(Odds odds, boolean optimized, int repeats) {
        long start = System.nanoTime();
        for (int i = 0; i < repeats; i++) sink = optimized ? odds.rtpByEnumeration() : cubic(odds, true);
        return (System.nanoTime() - start) / (double) repeats;
    }

    private static void require(boolean condition, String property, int step) {
        if (!condition) throw new AssertionError(property + " at fixed-seed case " + step);
    }
}
