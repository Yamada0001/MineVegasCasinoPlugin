package com.minevegascasino.plugin.games.arcade;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Pure Java, in-memory payment ownership for one arcade game.
 *
 * <p>Each gateway operation is attempted at most once during this object's lifetime. A false result
 * or a runtime exception is recorded as failure, never retried or presumed to have moved money.
 * In particular, a failed charge is not blindly refunded: its provider-side outcome may be unknown.
 * Receipts are for reconciliation, not a durable transaction journal or crash recovery guarantee.
 * Player identity and human-player eligibility must be checked by the calling server adapter.
 */
public final class ArcadePayments {
    public static final long MAX_EXACT_AMOUNT = 9_007_199_254_740_991L;
    private static final BigInteger MAX_AMOUNT = BigInteger.valueOf(MAX_EXACT_AMOUNT);
    private static final BigInteger HUNDRED = BigInteger.valueOf(100);

    public record Seat(UUID id, String name) {
        public Seat {
            Objects.requireNonNull(id, "Seat id");
            Objects.requireNonNull(name, "Seat name");
            if (name.isBlank()) throw new IllegalArgumentException("Seat name must not be blank");
        }
    }

    public interface Gateway {
        boolean take(UUID id, long amount);
        boolean give(UUID id, long amount);
    }

    public enum Operation { CHARGE, REFUND, PAYOUT }

    public enum State { NEW, FUNDING, FUNDED, RESULT_FIXED, CLOSED, CANCELLED }

    public record Receipt(UUID id, long amount, Operation operation, boolean success) {
        public Receipt {
            Objects.requireNonNull(id, "Receipt id");
            checkedAmount(amount);
            Objects.requireNonNull(operation, "Receipt operation");
        }
    }

    private final List<Seat> seats;
    private final long stake;
    private final boolean[] charged;
    private final List<Receipt> receipts = new ArrayList<>();
    private State state = State.NEW;
    private boolean fullyFunded;
    private boolean cancellationRequested;
    private List<Long> returns;

    public ArcadePayments(List<Seat> seats, long stake) {
        Objects.requireNonNull(seats, "Seats");
        checkSeatCount(seats.size());
        this.seats = List.copyOf(seats);
        Set<UUID> ids = new HashSet<>();
        for (Seat seat : this.seats) {
            if (!ids.add(seat.id())) throw new IllegalArgumentException("Duplicate seat id");
        }
        this.stake = checkedAmount(stake);
        if (stake == 0) throw new IllegalArgumentException("Stake must be positive");
        this.charged = new boolean[this.seats.size()];
    }

    /**
     * Attempts to charge every seat once. Failure or reentrant cancellation compensates only
     * confirmed successful charges, without retrying failed refunds. No cancelled game can restart.
     */
    public synchronized boolean fund(Gateway gateway) {
        Objects.requireNonNull(gateway, "Gateway");
        if (state != State.NEW) return fullyFunded && state != State.CANCELLED;
        // Reserve ownership before calling provider code, which can call back into this object.
        state = State.FUNDING;
        for (int index = 0; index < seats.size(); index++) {
            boolean success = attempt(gateway, seats.get(index).id(), stake, Operation.CHARGE);
            charged[index] = success;
            if (!success || cancellationRequested) {
                state = State.CANCELLED;
                refund(gateway);
                return false;
            }
        }
        fullyFunded = true;
        state = State.FUNDED;
        return true;
    }

    /** Fixes the terminal returns, including any returned principal, before any payout is attempted. */
    public synchronized void fix(List<Long> returns) {
        Objects.requireNonNull(returns, "Returns");
        if (state == State.RESULT_FIXED || state == State.CLOSED) {
            if (this.returns.equals(returns)) return;
            throw new IllegalStateException("The result is already fixed");
        }
        if (state != State.FUNDED) throw new IllegalStateException("The game is not funded");
        List<Long> fixed = List.copyOf(returns);
        if (fixed.size() != seats.size()) throw new IllegalArgumentException("One return per seat is required");
        for (long amount : fixed) checkedAmount(amount);
        this.returns = fixed;
        state = State.RESULT_FIXED;
    }

    /** Attempts each positive fixed return once; failures remain recorded and are not retried. */
    public synchronized void settle(Gateway gateway) {
        Objects.requireNonNull(gateway, "Gateway");
        if (state == State.CLOSED || state == State.CANCELLED) return;
        if (state != State.RESULT_FIXED) throw new IllegalStateException("No terminal result is fixed");
        // Closing first also prevents a provider callback from switching payouts into refunds.
        state = State.CLOSED;
        for (int index = 0; index < seats.size(); index++) {
            long amount = returns.get(index);
            if (amount > 0) attempt(gateway, seats.get(index).id(), amount, Operation.PAYOUT);
        }
    }

    /**
     * Before a result is fixed, refunds each confirmed charge once. Afterwards this is settlement,
     * not settlement plus a principal refund. A cancellation inside take is deferred until its
     * receipt is known, so it cannot miss a newly confirmed debit or refund an uncertain debit.
     */
    public synchronized void cancel(Gateway gateway) {
        Objects.requireNonNull(gateway, "Gateway");
        switch (state) {
            case NEW -> state = State.CANCELLED;
            case FUNDING -> cancellationRequested = true;
            case FUNDED -> {
                state = State.CANCELLED;
                refund(gateway);
            }
            case RESULT_FIXED -> settle(gateway);
            case CLOSED, CANCELLED -> { }
        }
    }

    public synchronized State state() {
        return state;
    }

    /** Whether the full funding phase completed successfully, even after later settlement/cancellation. */
    public synchronized boolean funded() {
        return fullyFunded;
    }

    /** An immutable snapshot of completed gateway attempts, including failed compensation attempts. */
    public synchronized List<Receipt> receipts() {
        return List.copyOf(receipts);
    }

    /**
     * Splits floor(stake * seats * returnPercent / 100) among distinct winning seat indices.
     * Priority must be this game's permutation of all seat indices; its winning seats receive
     * remainder units in that order. Intermediate totals may exceed a single exact Vault amount,
     * but every individual return must fit it. The returned list is immutable and seat-indexed.
     */
    public static List<Long> splitPot(long stake, int seats, int returnPercent,
                                      List<Integer> winners, List<Integer> priority) {
        checkedAmount(stake);
        if (stake == 0) throw new IllegalArgumentException("Stake must be positive");
        checkSeatCount(seats);
        if (returnPercent < 0 || returnPercent > 100) {
            throw new IllegalArgumentException("Return percentage must be between 0 and 100");
        }
        Set<Integer> uniqueWinners = new LinkedHashSet<>(Objects.requireNonNull(winners, "Winners"));
        if (uniqueWinners.isEmpty()) throw new IllegalArgumentException("At least one winner is required");
        for (Integer winner : uniqueWinners) checkIndex(winner, seats);
        List<Integer> ordered = List.copyOf(Objects.requireNonNull(priority, "Priority"));
        if (ordered.size() != seats || new HashSet<>(ordered).size() != seats) {
            throw new IllegalArgumentException("Priority must contain each seat exactly once");
        }
        for (Integer index : ordered) checkIndex(index, seats);
        BigInteger pool = BigInteger.valueOf(stake).multiply(BigInteger.valueOf(seats))
            .multiply(BigInteger.valueOf(returnPercent)).divide(HUNDRED);
        BigInteger[] divided = pool.divideAndRemainder(BigInteger.valueOf(uniqueWinners.size()));
        int remainder = divided[1].intValueExact();
        List<Long> amounts = new ArrayList<>(seats);
        for (int index = 0; index < seats; index++) amounts.add(0L);
        for (int index : ordered) {
            if (!uniqueWinners.contains(index)) continue;
            BigInteger amount = divided[0];
            if (remainder > 0) {
                amount = amount.add(BigInteger.ONE);
                remainder--;
            }
            amounts.set(index, checkedAmount(amount));
        }
        return List.copyOf(amounts);
    }

    /** Accepts only nonnegative integers exactly representable by Vault's double-valued boundary. */
    public static long checkedAmount(BigInteger amount) {
        Objects.requireNonNull(amount, "Amount");
        if (amount.signum() < 0 || amount.compareTo(MAX_AMOUNT) > 0) {
            throw new IllegalArgumentException("Amount is outside the exact Vault integer range");
        }
        return amount.longValueExact();
    }

    public static long checkedAmount(long amount) {
        if (amount < 0 || amount > MAX_EXACT_AMOUNT) {
            throw new IllegalArgumentException("Amount is outside the exact Vault integer range");
        }
        return amount;
    }

    private void refund(Gateway gateway) {
        for (int index = 0; index < seats.size(); index++) {
            if (charged[index]) attempt(gateway, seats.get(index).id(), stake, Operation.REFUND);
        }
    }

    private boolean attempt(Gateway gateway, UUID id, long amount, Operation operation) {
        boolean success;
        try {
            success = operation == Operation.CHARGE ? gateway.take(id, amount) : gateway.give(id, amount);
        } catch (RuntimeException exception) {
            success = false;
        }
        receipts.add(new Receipt(id, amount, operation, success));
        return success;
    }

    private static void checkSeatCount(int seats) {
        if (seats < 1 || seats > 4) throw new IllegalArgumentException("One to four seats are required");
    }

    private static void checkIndex(Integer index, int seats) {
        if (index == null || index < 0 || index >= seats) {
            throw new IllegalArgumentException("Invalid seat index");
        }
    }
}
