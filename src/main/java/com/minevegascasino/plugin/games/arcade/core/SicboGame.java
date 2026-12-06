package com.minevegascasino.plugin.games.arcade.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class SicboGame extends AbstractGame {
    private final Rules rules;
    private final int selection;
    private final int[] dice = new int[3];

    SicboGame(long seed, Rules rules, int selection) {
        super(1, seed);
        if (selection < 0 || selection > 2) {
            throw new IllegalArgumentException("Sicbo selection must be 0 (small), 1 (big), or 2 (triple)");
        }
        this.rules = rules;
        this.selection = selection;
    }

    static int multiplier(int selection, int first, int second, int third, Rules rules) {
        boolean triple = first == second && second == third;
        int sum = first + second + third;
        if (selection == 2) {
            return triple ? rules.sicboTriplePay() : 0;
        }
        boolean wins = !triple && (selection == 0 ? sum >= 4 && sum <= 10 : sum >= 11 && sum <= 17);
        return wins ? rules.sicboNormalPay() : 0;
    }

    @Override
    Set<Action> actions(int viewer) {
        return viewer == 0 ? Set.of(Action.ROLL) : Set.of();
    }

    @Override
    void apply(int seat, Action action, int choice) {
        for (int index = 0; index < dice.length; index++) {
            dice[index] = die(0);
            scores[0] += dice[index];
        }
        int payout = multiplier(selection, dice[0], dice[1], dice[2], rules);
        finish(payout > 0 ? List.of(0) : List.of(), Prize.multiple(payout), payout > 0 ? "win" : "loss");
    }

    @Override
    void onTimeout() {
        apply(0, Action.ROLL, 0);
    }

    @Override
    Move chooseComputerMove(int seat) {
        return new Move(Action.ROLL, 0);
    }

    @Override
    List<Cell> cells(int viewer) {
        List<Cell> result = new ArrayList<>(3);
        for (int index = 0; index < dice.length; index++) {
            result.add(new Cell(index, over() ? Integer.toString(dice[index]) : "?", over(), false));
        }
        return result;
    }

    @Override
    Map<String, Long> numbers() {
        return Map.of("selection", (long) selection, "sum", (long) scores[0],
                "normalPay", (long) rules.sicboNormalPay(), "triplePay", (long) rules.sicboTriplePay());
    }
}
