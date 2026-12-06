package com.minevegascasino.plugin.games.arcade.core;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class MinesGame extends AbstractGame {
    private static final int SIZE = 25;
    private final Rules rules;
    private final boolean[] mines = new boolean[SIZE];
    private final boolean[] revealed = new boolean[SIZE];
    private int safe;

    MinesGame(long seed, Rules rules) {
        super(1, seed);
        this.rules = rules;
        int[] positions = new int[SIZE];
        for (int index = 0; index < SIZE; index++) {
            positions[index] = index;
        }
        shuffle(positions);
        for (int index = 0; index < rules.minesCount(); index++) {
            mines[positions[index]] = true;
        }
    }

    static BigInteger combinations(int n, int k) {
        if (n < 0 || k < 0 || k > n) {
            return BigInteger.ZERO;
        }
        BigInteger result = BigInteger.ONE;
        for (int index = 1; index <= Math.min(k, n - k); index++) {
            result = result.multiply(BigInteger.valueOf(n - index + 1)).divide(BigInteger.valueOf(index));
        }
        return result;
    }

    static Prize prizeFor(int count, Rules rules) {
        if (count == 0) {
            return Prize.zero();
        }
        BigInteger numerator = BigInteger.valueOf(rules.minesReturnPercent()).multiply(combinations(SIZE, count));
        BigInteger denominator = BigInteger.valueOf(100).multiply(combinations(SIZE - rules.minesCount(), count));
        return new Prize(numerator, denominator, false);
    }

    @Override
    Set<Action> actions(int viewer) {
        return safe > 0 ? Set.of(Action.REVEAL, Action.CASH_OUT) : Set.of(Action.REVEAL);
    }

    @Override
    boolean validChoice(int seat, Action action, int choice) {
        return action == Action.REVEAL ? choice >= 0 && choice < SIZE && !revealed[choice]
                : super.validChoice(seat, action, choice);
    }

    @Override
    void apply(int seat, Action action, int choice) {
        if (action == Action.CASH_OUT) {
            cashOut("cash_out");
            return;
        }
        revealed[choice] = true;
        if (mines[choice]) {
            finish(List.of(), Prize.zero(), "mine");
        } else {
            safe++;
            scores[0] = safe;
            if (safe == rules.minesMaxReveals()) {
                cashOut("reveal_limit");
            }
        }
    }

    private void cashOut(String reason) {
        finish(List.of(0), prizeFor(safe, rules), reason);
    }

    private int firstHidden() {
        for (int index = 0; index < SIZE; index++) {
            if (!revealed[index]) {
                return index;
            }
        }
        throw new IllegalStateException("No hidden cells in an unfinished game");
    }

    @Override
    void onTimeout() {
        if (safe > 0) {
            cashOut("timeout_cash_out");
        } else {
            apply(0, Action.REVEAL, firstHidden());
            if (!over()) {
                cashOut("timeout_cash_out");
            }
        }
    }

    @Override
    Move chooseComputerMove(int seat) {
        return safe > 0 ? new Move(Action.CASH_OUT, 0) : new Move(Action.REVEAL, firstHidden());
    }

    @Override
    List<Cell> cells(int viewer) {
        List<Cell> result = new ArrayList<>(SIZE);
        for (int index = 0; index < SIZE; index++) {
            boolean visible = revealed[index] || over();
            result.add(new Cell(index, visible ? mines[index] ? "MINE" : "SAFE" : "?", visible, false));
        }
        return result;
    }

    @Override
    Map<String, Long> numbers() {
        Prize prize = prizeFor(safe, rules);
        return Map.of("safe", (long) safe, "mines", (long) rules.minesCount(),
                "maxReveals", (long) rules.minesMaxReveals(),
                "returnPercent", (long) rules.minesReturnPercent(),
                "prizeNumerator", prize.numerator().longValueExact(),
                "prizeDenominator", prize.denominator().longValueExact());
    }
}
