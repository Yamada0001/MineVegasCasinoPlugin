package com.minevegascasino.plugin.games.arcade;

import com.minevegascasino.plugin.games.arcade.ArcadePayments.Gateway;
import com.minevegascasino.plugin.games.arcade.ArcadePayments.Operation;
import com.minevegascasino.plugin.games.arcade.ArcadePayments.Receipt;
import com.minevegascasino.plugin.games.arcade.ArcadePayments.Seat;
import com.minevegascasino.plugin.games.arcade.ArcadePayments.State;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Standalone pure Java checks; no Bukkit, Vault, Maven, or assertion-enable flag is required. */
public final class ArcadePaymentChecks {
    private static int checks;

    private ArcadePaymentChecks() { }

    public static void main(String[] args) {
        checkValidation();
        checkFundingFailures();
        checkFundingExceptions();
        checkFailedRefunds();
        checkCancellation();
        checkResultValidation();
        checkSettlementFailures();
        checkReentrantCancellation();
        checkReentrantSettlement();
        checkSplitPot();
        checkProtocols();
        System.out.println("Arcade payment checks passed: " + checks);
    }

    private static void checkValidation() {
        expect(IllegalArgumentException.class, () -> new ArcadePayments(List.of(), 1), "no seats");
        expect(IllegalArgumentException.class, () -> new ArcadePayments(seats(5), 1), "too many seats");
        Seat first = seats(1).getFirst();
        expect(IllegalArgumentException.class,
            () -> new ArcadePayments(List.of(first, new Seat(first.id(), "Alias")), 1), "duplicate UUID");
        expect(NullPointerException.class, () -> new Seat(null, "Player"), "null UUID");
        expect(NullPointerException.class, () -> new Seat(first.id(), null), "null name");
        expect(IllegalArgumentException.class, () -> new Seat(first.id(), " \t"), "blank name");
        expect(NullPointerException.class, () -> new ArcadePayments(null, 1), "null seats");
        expect(NullPointerException.class,
            () -> new ArcadePayments(Arrays.asList(first, null), 1), "null seat");
        for (long stake : new long[]{-1, 0, ArcadePayments.MAX_EXACT_AMOUNT + 1, Long.MAX_VALUE}) {
            expect(IllegalArgumentException.class, () -> new ArcadePayments(seats(1), stake), "invalid stake");
        }
        check(ArcadePayments.checkedAmount(0) == 0, "zero return is valid");
        check(ArcadePayments.checkedAmount(ArcadePayments.MAX_EXACT_AMOUNT) == ArcadePayments.MAX_EXACT_AMOUNT,
            "maximum exact amount");
        check(ArcadePayments.checkedAmount(BigInteger.valueOf(ArcadePayments.MAX_EXACT_AMOUNT))
            == ArcadePayments.MAX_EXACT_AMOUNT, "maximum big integer amount");
        expect(IllegalArgumentException.class, () -> ArcadePayments.checkedAmount(-1), "negative amount");
        expect(IllegalArgumentException.class,
            () -> ArcadePayments.checkedAmount(BigInteger.ONE.shiftLeft(53)), "inexact boundary");
        expect(IllegalArgumentException.class,
            () -> ArcadePayments.checkedAmount(BigInteger.ONE.shiftLeft(100)), "huge positive amount");
        expect(IllegalArgumentException.class,
            () -> ArcadePayments.checkedAmount(BigInteger.ONE.negate()), "negative big integer");
        expect(NullPointerException.class,
            () -> ArcadePayments.checkedAmount((BigInteger) null), "null amount");

        List<Seat> mutableSeats = new ArrayList<>(seats(2));
        ArcadePayments payments = new ArcadePayments(mutableSeats, 7);
        List<Receipt> emptySnapshot = payments.receipts();
        mutableSeats.clear();
        check(payments.state() == State.NEW && !payments.funded(), "initial state");
        expect(UnsupportedOperationException.class, emptySnapshot::clear, "receipts are immutable");
        RecordingGateway gateway = new RecordingGateway();
        check(payments.fund(gateway) && gateway.takeCalls == 2, "seats are copied");
        check(emptySnapshot.isEmpty() && payments.receipts().size() == 2, "receipt snapshot is detached");
        for (Call call : gateway.calls) check(call.amount() == 7 && call.take(), "positive integral charges");
    }

    private static void checkFundingFailures() {
        for (int failedSeat = 1; failedSeat <= 4; failedSeat++) {
            ArcadePayments payments = new ArcadePayments(seats(4), 11);
            RecordingGateway gateway = new RecordingGateway();
            gateway.failTakeAt = failedSeat;
            check(!payments.fund(gateway), "funding failure returns false");
            check(payments.state() == State.CANCELLED && !payments.funded(), "funding failure cancels");
            check(gateway.takeCalls == failedSeat && gateway.giveCalls == failedSeat - 1,
                "only confirmed prior charges are compensated");
            List<Receipt> receipts = payments.receipts();
            check(receipts.size() == 2 * failedSeat - 1, "one receipt per attempted operation");
            for (int index = 0; index < failedSeat; index++) {
                Receipt charge = receipts.get(index);
                check(charge.id().equals(seats(4).get(index).id()) && charge.amount() == 11
                    && charge.operation() == Operation.CHARGE && charge.success() == (index < failedSeat - 1),
                    "charge receipt preserves seat and result");
            }
            for (int index = 0; index < failedSeat - 1; index++) {
                Receipt refund = receipts.get(failedSeat + index);
                check(refund.id().equals(seats(4).get(index).id()) && refund.amount() == 11
                    && refund.operation() == Operation.REFUND && refund.success(), "confirmed debit refunded once");
            }
            int attempts = gateway.calls.size();
            payments.cancel(gateway);
            payments.settle(gateway);
            check(!payments.fund(gateway) && gateway.calls.size() == attempts, "failed game never retries");
            expect(IllegalStateException.class, () -> payments.fix(List.of(0L, 0L, 0L, 0L)),
                "failed funding cannot fix a result");
        }
    }

    private static void checkFundingExceptions() {
        for (int failedSeat = 1; failedSeat <= 4; failedSeat++) {
            ArcadePayments payments = new ArcadePayments(seats(4), 13);
            RecordingGateway gateway = new RecordingGateway();
            gateway.throwTakeAt = failedSeat;
            check(!payments.fund(gateway), "provider charge exception is not success");
            check(gateway.takeCalls == failedSeat && gateway.giveCalls == failedSeat - 1,
                "provider charge exception is not blindly refunded");
            Receipt failed = payments.receipts().get(failedSeat - 1);
            check(failed.operation() == Operation.CHARGE && !failed.success(), "charge exception receipt");
            payments.cancel(gateway);
            check(!payments.fund(gateway) && gateway.giveCalls == failedSeat - 1, "charge exception not retried");
        }
    }

    private static void checkFailedRefunds() {
        for (boolean throwException : new boolean[]{false, true}) {
            ArcadePayments payments = new ArcadePayments(seats(4), 17);
            RecordingGateway gateway = new RecordingGateway();
            gateway.failTakeAt = 4;
            if (throwException) gateway.throwGiveAt = 2;
            else gateway.failGiveAt = 2;
            check(!payments.fund(gateway), "partial funding fails despite refund failure");
            List<Receipt> refunds = operations(payments, Operation.REFUND);
            check(refunds.size() == 3 && refunds.get(0).success() && !refunds.get(1).success()
                && refunds.get(2).success(), "failed refund remains auditable and does not stop others");
            payments.cancel(gateway);
            payments.settle(gateway);
            check(gateway.giveCalls == 3, "failed automatic refund never retries");

            ArcadePayments funded = new ArcadePayments(seats(3), 17);
            RecordingGateway fundedGateway = new RecordingGateway();
            check(funded.fund(fundedGateway), "fully funded refund fixture");
            if (throwException) fundedGateway.throwGiveAt = 2;
            else fundedGateway.failGiveAt = 2;
            funded.cancel(fundedGateway);
            funded.cancel(fundedGateway);
            check(fundedGateway.giveCalls == 3 && !operations(funded, Operation.REFUND).get(1).success(),
                "failed explicit refund is also attempted once");
        }
    }

    private static void checkCancellation() {
        RecordingGateway gateway = new RecordingGateway();
        ArcadePayments untouched = new ArcadePayments(seats(1), 19);
        untouched.cancel(gateway);
        untouched.cancel(gateway);
        untouched.settle(gateway);
        check(untouched.state() == State.CANCELLED && !untouched.funded() && !untouched.fund(gateway)
            && gateway.calls.isEmpty(), "cancellation before funding is final and free");

        for (int count = 1; count <= 4; count++) {
            ArcadePayments payments = new ArcadePayments(seats(count), 19);
            RecordingGateway fundedGateway = new RecordingGateway();
            check(payments.fund(fundedGateway) && payments.fund(fundedGateway), "funding is idempotent");
            payments.cancel(fundedGateway);
            payments.cancel(fundedGateway);
            payments.settle(fundedGateway);
            check(payments.state() == State.CANCELLED && payments.funded() && !payments.fund(fundedGateway),
                "funded flag preserves completed history without permitting restart");
            check(fundedGateway.takeCalls == count && fundedGateway.giveCalls == count,
                "fully funded cancellation refunds each seat once");
            check(operations(payments, Operation.PAYOUT).isEmpty(), "cancellation never invents payout");
        }
    }

    private static void checkResultValidation() {
        ArcadePayments payments = new ArcadePayments(seats(2), 23);
        RecordingGateway gateway = new RecordingGateway();
        expect(IllegalStateException.class, () -> payments.fix(List.of(0L, 0L)), "fix before funding rejected");
        expect(IllegalStateException.class, () -> payments.settle(gateway), "settle before fix rejected");
        check(payments.fund(gateway), "result validation fixture funded");
        expect(IllegalStateException.class, () -> payments.settle(gateway), "funded is not result fixed");
        expect(IllegalArgumentException.class, () -> payments.fix(List.of(0L)), "missing seat return");
        expect(IllegalArgumentException.class, () -> payments.fix(List.of(0L, -1L)), "negative return");
        expect(IllegalArgumentException.class,
            () -> payments.fix(List.of(0L, ArcadePayments.MAX_EXACT_AMOUNT + 1)), "inexact return");
        expect(NullPointerException.class, () -> payments.fix(Arrays.asList(0L, null)), "null return");
        check(payments.state() == State.FUNDED && gateway.giveCalls == 0, "invalid fix leaves funded state intact");
        List<Long> mutableReturns = new ArrayList<>(List.of(41L, 0L));
        payments.fix(mutableReturns);
        mutableReturns.set(0, 9L);
        check(payments.state() == State.RESULT_FIXED, "result fixed transition");
        payments.fix(List.of(41L, 0L));
        expect(IllegalStateException.class, () -> payments.fix(List.of(42L, 0L)), "conflicting second result rejected");
        check(payments.fund(gateway) && gateway.takeCalls == 2, "fixed result cannot charge again");
        payments.cancel(gateway);
        payments.settle(gateway);
        payments.cancel(gateway);
        payments.fix(List.of(41L, 0L));
        check(payments.state() == State.CLOSED && payments.funded(), "cancel after result closes by settlement");
        check(gateway.giveCalls == 1 && gateway.calls.getLast().amount() == 41,
            "copied positive return paid without extra principal or zero payment");
        check(operations(payments, Operation.REFUND).isEmpty(), "fixed result cancellation never refunds principal");
        expect(IllegalStateException.class, () -> payments.fix(List.of(0L, 0L)), "closed result cannot change");

        ArcadePayments zero = new ArcadePayments(seats(1), 1);
        RecordingGateway zeroGateway = new RecordingGateway();
        check(zero.fund(zeroGateway), "zero payout fixture funded");
        zero.fix(List.of(0L));
        zero.settle(zeroGateway);
        check(zero.state() == State.CLOSED && zeroGateway.giveCalls == 0 && zero.receipts().size() == 1,
            "zero payout closes without a gateway attempt");
    }

    private static void checkSettlementFailures() {
        for (boolean throwException : new boolean[]{false, true}) {
            ArcadePayments payments = new ArcadePayments(seats(3), 29);
            RecordingGateway gateway = new RecordingGateway();
            check(payments.fund(gateway), "payout failure fixture funded");
            payments.fix(List.of(40L, 41L, 42L));
            if (throwException) gateway.throwGiveAt = 2;
            else gateway.failGiveAt = 2;
            payments.settle(gateway);
            payments.cancel(gateway);
            payments.settle(gateway);
            check(gateway.giveCalls == 3 && gateway.takeCalls == 3, "failed payout not retried and others continue");
            List<Receipt> payouts = operations(payments, Operation.PAYOUT);
            check(payouts.size() == 3 && payouts.get(0).success() && !payouts.get(1).success()
                && payouts.get(2).success(), "partial winner success and failure receipts");
            check(payouts.get(0).amount() == 40 && payouts.get(1).amount() == 41 && payouts.get(2).amount() == 42,
                "fixed return amounts retained despite provider failure");
            check(operations(payments, Operation.REFUND).isEmpty(),
                "winner one paid and winner two failed does not cause principal refunds");
        }
    }

    private static void checkReentrantCancellation() {
        for (int cancelledSeat = 1; cancelledSeat <= 4; cancelledSeat++) {
            ArcadePayments payments = new ArcadePayments(seats(4), 31);
            RecordingGateway gateway = new RecordingGateway();
            int trigger = cancelledSeat;
            gateway.onTake = call -> {
                check(payments.state() == State.FUNDING, "funding reserved before provider callback");
                check(!payments.fund(gateway), "nested fund cannot charge");
                expect(IllegalStateException.class, () -> payments.fix(List.of(0L, 0L, 0L, 0L)),
                    "provider cannot fix during funding");
                expect(IllegalStateException.class, () -> payments.settle(gateway),
                    "provider cannot settle during funding");
                if (gateway.takeCalls == trigger) {
                    payments.cancel(gateway);
                    payments.cancel(gateway);
                }
            };
            gateway.onGive = call -> {
                check(payments.state() == State.CANCELLED, "refund reserved before callback");
                payments.cancel(gateway);
                payments.settle(gateway);
                check(!payments.fund(gateway), "nested cancelled game cannot restart");
            };
            check(!payments.fund(gateway), "reentrant cancellation aborts funding");
            check(gateway.takeCalls == cancelledSeat && gateway.giveCalls == cancelledSeat,
                "current confirmed charge refunded but subsequent seats never charged");
            check(payments.state() == State.CANCELLED && !payments.funded(), "aborted funding is never successful");
            check(operations(payments, Operation.REFUND).size() == cancelledSeat, "no double refund on reentry");
        }

        ArcadePayments failed = new ArcadePayments(seats(3), 31);
        RecordingGateway failedGateway = new RecordingGateway();
        failedGateway.failTakeAt = 2;
        failedGateway.onTake = call -> {
            if (failedGateway.takeCalls == 2) failed.cancel(failedGateway);
        };
        check(!failed.fund(failedGateway) && failedGateway.takeCalls == 2 && failedGateway.giveCalls == 1,
            "reentrant cancel does not refund a simultaneously failed charge");

        ArcadePayments funded = new ArcadePayments(seats(4), 31);
        RecordingGateway refundGateway = new RecordingGateway();
        check(funded.fund(refundGateway), "reentrant explicit refund fixture funded");
        refundGateway.onGive = call -> {
            funded.cancel(refundGateway);
            funded.settle(refundGateway);
            check(!funded.fund(refundGateway), "refund callback cannot restart game");
        };
        funded.cancel(refundGateway);
        check(refundGateway.giveCalls == 4, "explicit cancellation is also safe from double refund");
    }

    private static void checkReentrantSettlement() {
        for (boolean cancelFirst : new boolean[]{false, true}) {
            ArcadePayments payments = new ArcadePayments(seats(4), 37);
            RecordingGateway gateway = new RecordingGateway();
            check(payments.fund(gateway), "reentrant payout fixture funded");
            List<Long> returns = List.of(51L, 52L, 0L, 53L);
            payments.fix(returns);
            gateway.onGive = call -> {
                check(payments.state() == State.CLOSED, "settlement reserved before callback");
                payments.cancel(gateway);
                payments.settle(gateway);
                payments.fix(returns);
                check(payments.fund(gateway), "nested funded lookup never charges again");
            };
            if (cancelFirst) payments.cancel(gateway);
            else payments.settle(gateway);
            check(gateway.takeCalls == 4 && gateway.giveCalls == 3 && payments.receipts().size() == 7,
                "reentrant settlement makes exactly one attempt per positive recipient");
            check(operations(payments, Operation.REFUND).isEmpty(), "reentrant cancel cannot add principal");
        }
    }

    private static void checkSplitPot() {
        check(ArcadePayments.splitPot(101, 4, 80, List.of(0, 2, 2), List.of(3, 2, 1, 0))
            .equals(List.of(161L, 0L, 162L, 0L)), "deduplicate winners and award remainder by priority");
        check(ArcadePayments.splitPot(1, 4, 100, List.of(0, 1, 2), List.of(3, 2, 0, 1))
            .equals(List.of(1L, 1L, 2L, 0L)), "nonwinning priority entries are skipped");
        check(ArcadePayments.splitPot(1, 4, 75, List.of(0, 1, 2, 3), List.of(3, 1, 0, 2))
            .equals(List.of(1L, 1L, 0L, 1L)), "multiple remainder units follow full game priority");
        check(ArcadePayments.splitPot(17, 1, 80, List.of(0), List.of(0)).equals(List.of(13L)),
            "floor actual pool percentage rather than rounding");
        check(ArcadePayments.splitPot(1, 4, 0, List.of(1), List.of(0, 1, 2, 3))
            .equals(List.of(0L, 0L, 0L, 0L)), "zero percentage yields zero returns");
        List<Long> immutable = ArcadePayments.splitPot(2, 2, 100, List.of(0, 1), List.of(0, 1));
        expect(UnsupportedOperationException.class, () -> immutable.set(0, 0L), "split payouts immutable");

        long max = ArcadePayments.MAX_EXACT_AMOUNT;
        List<Long> maxSplit = ArcadePayments.splitPot(max, 4, 100, List.of(0, 1, 2, 3), List.of(3, 2, 1, 0));
        check(maxSplit.equals(List.of(max, max, max, max)), "total pot may exceed per-operation exact boundary");
        expect(IllegalArgumentException.class,
            () -> ArcadePayments.splitPot(max, 4, 100, List.of(0), List.of(0, 1, 2, 3)),
            "oversized individual payout rejected before provider conversion");
        check(ArcadePayments.splitPot(max, 4, 25, List.of(1), List.of(0, 1, 2, 3))
            .equals(List.of(0L, max, 0L, 0L)), "boundary pool arithmetic remains exact");
        long remainderOverflowStake = BigInteger.valueOf(max).multiply(BigInteger.TWO)
            .add(BigInteger.ONE).divide(BigInteger.valueOf(3)).longValueExact();
        expect(IllegalArgumentException.class,
            () -> ArcadePayments.splitPot(remainderOverflowStake, 3, 100, List.of(0, 1), List.of(1, 2, 0)),
            "remainder unit cannot push an otherwise exact base award over the boundary");
        expect(IllegalArgumentException.class,
            () -> ArcadePayments.splitPot(Long.MAX_VALUE, 4, 100, List.of(0), List.of(0, 1, 2, 3)),
            "overflowing input rejected");
        expect(IllegalArgumentException.class,
            () -> ArcadePayments.splitPot(0, 1, 100, List.of(0), List.of(0)), "zero stake rejected");
        expect(IllegalArgumentException.class,
            () -> ArcadePayments.splitPot(1, 0, 100, List.of(0), List.of()), "zero seats rejected");
        expect(IllegalArgumentException.class,
            () -> ArcadePayments.splitPot(1, 5, 100, List.of(0), List.of(0, 1, 2, 3, 4)), "five seats rejected");
        for (int percent : new int[]{-1, 101}) {
            expect(IllegalArgumentException.class,
                () -> ArcadePayments.splitPot(1, 1, percent, List.of(0), List.of(0)), "invalid percent");
        }
        expect(IllegalArgumentException.class,
            () -> ArcadePayments.splitPot(1, 2, 100, List.of(), List.of(0, 1)), "empty winners rejected");
        for (List<Integer> winners : List.of(List.of(-1), List.of(2), Arrays.asList(0, null))) {
            expect(IllegalArgumentException.class,
                () -> ArcadePayments.splitPot(1, 2, 100, winners, List.of(0, 1)), "invalid winning index");
        }
        for (List<Integer> priority : List.of(List.of(0), List.of(0, 0), List.of(0, 2), List.of(-1, 1))) {
            expect(IllegalArgumentException.class,
                () -> ArcadePayments.splitPot(1, 2, 100, List.of(0), priority), "invalid priority permutation");
        }

        for (int count = 1; count <= 4; count++) {
            List<Integer> priority = new ArrayList<>();
            for (int index = count - 1; index >= 0; index--) priority.add(index);
            for (int mask = 1; mask < (1 << count); mask++) {
                List<Integer> winners = new ArrayList<>();
                for (int index = 0; index < count; index++) {
                    if ((mask & (1 << index)) != 0) winners.add(index);
                }
                for (int percent : new int[]{0, 1, 33, 50, 80, 99, 100}) {
                    for (long stake : new long[]{1, 2, 31, 101, max / 4}) {
                        List<Long> amounts = ArcadePayments.splitPot(stake, count, percent, winners, priority);
                        BigInteger sum = BigInteger.ZERO;
                        long min = Long.MAX_VALUE;
                        long largest = Long.MIN_VALUE;
                        for (int index = 0; index < count; index++) {
                            long amount = amounts.get(index);
                            check(amount >= 0 && amount <= max, "split result remains an exact nonnegative amount");
                            sum = sum.add(BigInteger.valueOf(amount));
                            if (winners.contains(index)) {
                                min = Math.min(min, amount);
                                largest = Math.max(largest, amount);
                            } else check(amount == 0, "nonwinner receives no payout");
                        }
                        BigInteger expected = BigInteger.valueOf(stake).multiply(BigInteger.valueOf(count))
                            .multiply(BigInteger.valueOf(percent)).divide(BigInteger.valueOf(100));
                        check(sum.equals(expected), "split pot conservation across seat masks, stakes and percentages");
                        check(largest - min <= 1, "tied winners differ by at most one unit");
                    }
                }
            }
        }
    }

    // Replay every outgoing edge from each reachable quiescent state. Each mask specifies
    // the outcome of every possible charge, credit and positive/zero award at that seat.
    private static void checkProtocols() {
        int edges = 0;
        for (int n = 1; n <= 4; n++) {
            var humans = seats(n);
            for (int mask = 0; mask < (1 << (3 * n)); mask++) {
                int charged = 0;
                while (charged < n && (mask & (1 << charged)) != 0) charged++;
                var returns = new ArrayList<Long>();
                for (int seat = 0; seat < n; seat++) returns.add((mask & (1 << (2*n + seat))) != 0 ? 31L + seat : 0L);
                String[] prefixes = charged == n ? new String[]{"", "C", "F", "FC", "FR", "FRS", "FRC"} : new String[]{"", "C", "F"};
                for (String prefix : prefixes) for (char action : "FRSC".toCharArray()) {
                    String trace = prefix + action;
                    var payment = new ArcadePayments(humans, 7);
                    var calls = new ArrayList<Call>();
                    final int flags = mask, size = n;
                    Gateway gateway = new Gateway() {
                        private boolean record(UUID id, long amount, boolean take) {
                            calls.add(new Call(id, amount, take));
                            int bit = (int) id.getLeastSignificantBits() - 1 + (take ? 0 : size);
                            return (flags & (1 << bit)) != 0;
                        }
                        public boolean take(UUID id, long amount) { return record(id, amount, true); }
                        public boolean give(UUID id, long amount) { return record(id, amount, false); }
                    };
                    State expected = State.NEW;
                    boolean started = false, fixed = false;
                    for (char step : trace.toCharArray()) {
                        boolean rejected = switch (step) {
                            case 'R' -> expected == State.NEW || expected == State.CANCELLED;
                            case 'S' -> expected == State.NEW || expected == State.FUNDED;
                            default -> false;
                        };
                        try {
                            switch (step) {
                                case 'F' -> payment.fund(gateway);
                                case 'R' -> payment.fix(returns);
                                case 'S' -> payment.settle(gateway);
                                case 'C' -> payment.cancel(gateway);
                                default -> throw new AssertionError(step);
                            }
                            if (rejected) throw new AssertionError("illegal step accepted: " + trace);
                        } catch (IllegalStateException ex) {
                            if (!rejected) throw ex;
                        }
                        if (step == 'F' && expected == State.NEW) {
                            started = true;
                            expected = charged == n ? State.FUNDED : State.CANCELLED;
                        } else if (step == 'R' && expected == State.FUNDED) {
                            fixed = true; expected = State.RESULT_FIXED;
                        } else if ((step == 'C' || step == 'S') && fixed) expected = State.CLOSED;
                        else if (step == 'C') expected = State.CANCELLED;
                    }
                    var receipts = new ArrayList<Receipt>();
                    if (started) {
                        for (int i = 0; i < Math.min(charged + 1, n); i++) {
                            receipts.add(new Receipt(humans.get(i).id(), 7, Operation.CHARGE, i < charged));
                        }
                        for (int i = 0; i < charged; i++) {
                            long credit = expected == State.CANCELLED ? 7 : expected == State.CLOSED ? returns.get(i) : 0;
                            if (credit > 0) receipts.add(new Receipt(humans.get(i).id(), credit,
                                fixed ? Operation.PAYOUT : Operation.REFUND, (mask & (1 << (n + i))) != 0));
                        }
                    }
                    if (payment.state() != expected || !payment.receipts().equals(receipts)
                        || !calls.equals(receipts.stream().map(r -> new Call(r.id(), r.amount(), r.operation() == Operation.CHARGE)).toList())) {
                        throw new AssertionError("protocol mismatch n=" + n + " mask=" + mask + " trace=" + trace);
                    }
                    edges++;
                }
            }
        }
        System.out.println("Payment protocol: " + edges + " state/operation cases passed");
    }

    private static List<Receipt> operations(ArcadePayments payments, Operation operation) {
        return payments.receipts().stream().filter(receipt -> receipt.operation() == operation).toList();
    }

    private static List<Seat> seats(int count) {
        List<Seat> result = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            result.add(new Seat(new UUID(0, index + 1L), "Player" + index));
        }
        return List.copyOf(result);
    }

    private static void expect(Class<? extends Throwable> type, Runnable action, String scenario) {
        try {
            action.run();
        } catch (Throwable exception) {
            if (type.isInstance(exception)) {
                checks++;
                return;
            }
            throw new AssertionError(scenario + ": unexpected exception", exception);
        }
        throw new AssertionError(scenario + ": expected " + type.getSimpleName());
    }

    private static void check(boolean success, String scenario) {
        if (!success) throw new AssertionError(scenario);
        checks++;
    }

    private record Call(UUID id, long amount, boolean take) { }

    private static final class RecordingGateway implements Gateway {
        private final List<Call> calls = new ArrayList<>();
        private int takeCalls;
        private int giveCalls;
        private int failTakeAt = -1;
        private int throwTakeAt = -1;
        private int failGiveAt = -1;
        private int throwGiveAt = -1;
        private Consumer<Call> onTake = call -> { };
        private Consumer<Call> onGive = call -> { };

        @Override
        public boolean take(UUID id, long amount) {
            int ordinal = ++takeCalls;
            Call call = new Call(id, amount, true);
            calls.add(call);
            onTake.accept(call);
            if (ordinal == throwTakeAt) throw new IllegalStateException("Charge provider failure");
            return ordinal != failTakeAt;
        }

        @Override
        public boolean give(UUID id, long amount) {
            int ordinal = ++giveCalls;
            Call call = new Call(id, amount, false);
            calls.add(call);
            onGive.accept(call);
            if (ordinal == throwGiveAt) throw new IllegalStateException("Credit provider failure");
            return ordinal != failGiveAt;
        }
    }
}
