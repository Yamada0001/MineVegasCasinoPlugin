package com.minevegascasino.plugin.games.arcade.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class MemoryGame extends AbstractGame {
    private final Rules rules;
    private final int[] deck;
    private final int[] publicMemory;
    private final boolean[] matched;
    private final boolean[] faceUp;
    private int first = -1;
    private int attempts;
    private int pairsFound;

    MemoryGame(int seats, long seed, Rules rules) {
        super(seats, seed);
        this.rules = rules;
        deck = new int[rules.memoryPairs() * 2];
        publicMemory = new int[deck.length];
        matched = new boolean[deck.length];
        faceUp = new boolean[deck.length];
        Arrays.fill(publicMemory, -1);
        for (int index = 0; index < deck.length; index++) {
            deck[index] = index / 2;
        }
        shuffle(deck);
        currentSeat = boardRandom.nextInt(seats);
    }

    @Override
    Set<Action> actions(int viewer) {
        return viewer == currentSeat ? Set.of(Action.REVEAL) : Set.of();
    }

    @Override
    boolean validChoice(int seat, Action action, int choice) {
        return choice >= 0 && choice < deck.length && !matched[choice] && choice != first;
    }

    private void hideUnmatched() {
        for (int index = 0; index < deck.length; index++) {
            if (!matched[index]) {
                faceUp[index] = false;
            }
        }
    }

    @Override
    void apply(int seat, Action action, int choice) {
        if (first == -1) {
            hideUnmatched();
        }
        faceUp[choice] = true;
        publicMemory[choice] = deck[choice];
        if (first == -1) {
            first = choice;
            return;
        }
        if (deck[first] == deck[choice]) {
            matched[first] = true;
            matched[choice] = true;
            pairsFound++;
            scores[seat]++;
        }
        first = -1;
        finishAttempt();
    }

    private void finishAttempt() {
        attempts++;
        turn++;
        if (pairsFound == rules.memoryPairs() || attempts >= rules.memoryAttemptLimit()) {
            finishByScores(pairsFound == rules.memoryPairs() ? "all_pairs" : "attempt_limit");
        } else {
            currentSeat = (currentSeat + 1) % seats;
        }
    }

    @Override
    void onTimeout() {
        hideUnmatched();
        first = -1;
        finishAttempt();
    }

    @Override
    Move chooseComputerMove(int seat) {
        // publicMemory is updated only when a card is exposed to every viewer.
        if (first >= 0) {
            for (int index = 0; index < deck.length; index++) {
                if (index != first && !matched[index] && publicMemory[index] == publicMemory[first]) {
                    return new Move(Action.REVEAL, index);
                }
            }
        } else {
            for (int left = 0; left < deck.length; left++) {
                if (matched[left] || publicMemory[left] < 0) {
                    continue;
                }
                for (int right = left + 1; right < deck.length; right++) {
                    if (!matched[right] && publicMemory[left] == publicMemory[right]) {
                        return new Move(Action.REVEAL, left);
                    }
                }
            }
        }
        for (int index = 0; index < deck.length; index++) {
            if (!matched[index] && index != first && publicMemory[index] < 0) {
                return new Move(Action.REVEAL, index);
            }
        }
        for (int index = 0; index < deck.length; index++) {
            if (!matched[index] && index != first) {
                return new Move(Action.REVEAL, index);
            }
        }
        throw new IllegalStateException("Unfinished memory game has no legal card");
    }

    @Override
    List<Cell> cells(int viewer) {
        List<Cell> result = new ArrayList<>(deck.length);
        for (int index = 0; index < deck.length; index++) {
            result.add(new Cell(index, faceUp[index] ? "PAIR_" + deck[index] : "?", faceUp[index], matched[index]));
        }
        return result;
    }

    @Override
    Map<String, Long> numbers() {
        return Map.of("attempts", (long) attempts, "maxAttempts", (long) rules.memoryAttemptLimit(),
                "pairs", (long) rules.memoryPairs(), "pairsFound", (long) pairsFound, "first", (long) first);
    }
}
