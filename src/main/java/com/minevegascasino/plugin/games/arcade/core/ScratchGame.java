package com.minevegascasino.plugin.games.arcade.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ScratchGame extends AbstractGame {
    private static final int SIZE = 9;
    private final int multiplier;
    private final String[] symbols = new String[SIZE];
    private final boolean[] revealed = new boolean[SIZE];
    private int revealCount;

    ScratchGame(long seed) {
        super(1, seed);
        multiplier = multiplierForTicket(boardRandom.nextInt(1000));
        int[] positions = new int[SIZE];
        for (int index = 0; index < SIZE; index++) {
            positions[index] = index;
            symbols[index] = "FILLER_" + index;
        }
        shuffle(positions);
        if (multiplier > 0) {
            for (int index = 0; index < 3; index++) {
                symbols[positions[index]] = "PRIZE_" + multiplier;
            }
        }
    }

    static int multiplierForTicket(int ticket) {
        if (ticket < 0 || ticket >= 1000) {
            throw new IllegalArgumentException("Ticket must be 0..999");
        }
        if (ticket < 600) { return 0; }
        if (ticket < 850) { return 1; }
        if (ticket < 950) { return 2; }
        if (ticket < 990) { return 5; }
        if (ticket < 999) { return 20; }
        return 100;
    }

    @Override
    Set<Action> actions(int viewer) {
        return Set.of(Action.REVEAL);
    }

    @Override
    boolean validChoice(int seat, Action action, int choice) {
        return choice >= 0 && choice < SIZE && !revealed[choice];
    }

    @Override
    void apply(int seat, Action action, int choice) {
        revealed[choice] = true;
        revealCount++;
        if (revealCount == SIZE) {
            complete();
        }
    }

    private void complete() {
        scores[0] = multiplier;
        finish(multiplier > 0 ? List.of(0) : List.of(), Prize.multiple(multiplier), "scratched");
    }

    @Override
    void onTimeout() {
        Arrays.fill(revealed, true);
        revealCount = SIZE;
        complete();
    }

    @Override
    Move chooseComputerMove(int seat) {
        for (int index = 0; index < SIZE; index++) {
            if (!revealed[index]) {
                return new Move(Action.REVEAL, index);
            }
        }
        throw new IllegalStateException("No remaining scratch cells");
    }

    @Override
    List<Cell> cells(int viewer) {
        List<Cell> result = new ArrayList<>(SIZE);
        for (int index = 0; index < SIZE; index++) {
            result.add(new Cell(index, revealed[index] ? symbols[index] : "?", revealed[index], false));
        }
        return result;
    }

    @Override
    Map<String, Long> numbers() {
        return Map.of("revealed", (long) revealCount, "multiplier", over() ? (long) multiplier : -1L);
    }
}
