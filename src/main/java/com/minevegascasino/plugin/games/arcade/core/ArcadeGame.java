package com.minevegascasino.plugin.games.arcade.core;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Deterministic, money-free game state machine. Seat numbers are zero based. */
public interface ArcadeGame {
    enum Type {
        SICBO(false), MINES(false), SCRATCH(false), PRESSDICE(true), MEMORY(true), VOYAGE(true);

        private final boolean competitive;

        Type(boolean competitive) {
            this.competitive = competitive;
        }

        public boolean competitive() {
            return competitive;
        }
    }

    enum Action { ROLL, BANK, REVEAL, CASH_OUT, SAFE, RISK, DOCK }

    record Cell(int index, String symbol, boolean revealed, boolean matched) {
        public Cell {
            Objects.requireNonNull(symbol, "symbol");
        }
    }

    record Snapshot(long version, long turn, int currentSeat, int round, boolean over,
                    List<Integer> scores, List<Cell> cells, Set<Action> actions,
                    Map<String, Long> numbers, Set<Integer> pendingSeats) {
        public Snapshot {
            scores = List.copyOf(scores);
            cells = List.copyOf(cells);
            actions = Set.copyOf(actions);
            numbers = Map.copyOf(numbers);
            pendingSeats = Set.copyOf(pendingSeats);
        }
    }

    /** Exact gross payout multiplier, including any returned stake. */
    record Prize(BigInteger numerator, BigInteger denominator, boolean refund) {
        public Prize {
            Objects.requireNonNull(numerator, "numerator");
            Objects.requireNonNull(denominator, "denominator");
            if (numerator.signum() < 0 || denominator.signum() <= 0) {
                throw new IllegalArgumentException("Invalid prize fraction");
            }
            BigInteger divisor = numerator.gcd(denominator);
            numerator = numerator.divide(divisor);
            denominator = denominator.divide(divisor);
            if (refund && !numerator.equals(denominator)) {
                throw new IllegalArgumentException("A refund must return exactly the stake");
            }
        }

        public long basePay(long bet) {
            if (bet < 0) {
                throw new IllegalArgumentException("Negative bet");
            }
            return BigInteger.valueOf(bet).multiply(numerator).divide(denominator).longValueExact();
        }

        public static Prize zero() {
            return new Prize(BigInteger.ZERO, BigInteger.ONE, false);
        }

        public static Prize multiple(long multiplier) {
            return new Prize(BigInteger.valueOf(multiplier), BigInteger.ONE, false);
        }
    }

    record Outcome(List<Integer> winners, Prize prize, List<Integer> scores, String reason) {
        public Outcome {
            winners = List.copyOf(winners);
            Objects.requireNonNull(prize, "prize");
            scores = List.copyOf(scores);
            Objects.requireNonNull(reason, "reason");
        }
    }

    Snapshot snapshot(int viewer);

    /** Invalid, stale, duplicate and out-of-turn actions return false without mutation. */
    boolean act(int seat, long expectedVersion, Action action, int choice);

    /** A stale timeout is ignored. Each accepted timeout makes bounded progress. */
    void timeout(long expectedVersion);

    /** Uses public information; the adapter decides which seats are computers. */
    boolean computerMove(int seat, long expectedVersion);

    /** Null until completion; afterwards the same immutable outcome is returned. */
    Outcome outcome();
}
