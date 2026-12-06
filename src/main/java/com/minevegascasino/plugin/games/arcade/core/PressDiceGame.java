package com.minevegascasino.plugin.games.arcade.core;

import java.util.List;
import java.util.Map;
import java.util.Set;

final class PressDiceGame extends AbstractGame {
    private final Rules rules;
    private int roundTurns;
    private int turnScore;
    private int rolls;
    private int lastDie;
    private int lastRollSeat = -1;

    PressDiceGame(int seats, long seed, Rules rules) {
        super(seats, seed);
        this.rules = rules;
    }

    @Override
    Set<Action> actions(int viewer) {
        return viewer == currentSeat ? Set.of(Action.ROLL, Action.BANK) : Set.of();
    }

    @Override
    void apply(int seat, Action action, int choice) {
        if (action == Action.BANK) {
            bank();
            return;
        }
        lastDie = die(seat);
        lastRollSeat = seat;
        rolls++;
        if (lastDie == 1) {
            turnScore = 0;
            nextTurn();
        } else {
            turnScore += lastDie;
            if (rolls == rules.pressDiceMaxRolls()) {
                bank();
            }
        }
    }

    private void bank() {
        scores[currentSeat] += turnScore;
        nextTurn();
    }

    private void nextTurn() {
        turnScore = 0;
        rolls = 0;
        roundTurns++;
        turn++;
        if (roundTurns == seats) {
            if (round == rules.pressDiceRounds()) {
                finishByScores("round_limit");
                return;
            }
            round++;
            roundTurns = 0;
        }
        currentSeat = (round - 1 + roundTurns) % seats;
    }

    @Override
    void onTimeout() {
        bank();
    }

    @Override
    Move chooseComputerMove(int seat) {
        return new Move(turnScore >= 8 ? Action.BANK : Action.ROLL, 0);
    }

    @Override
    List<Cell> cells(int viewer) {
        return List.of(new Cell(0, lastDie == 0 ? "?" : Integer.toString(lastDie), lastDie != 0, false));
    }

    @Override
    Map<String, Long> numbers() {
        return Map.of("turnScore", (long) turnScore, "rolls", (long) rolls,
                "lastDie", (long) lastDie, "lastRollSeat", (long) lastRollSeat,
                "maxRolls", (long) rules.pressDiceMaxRolls(), "rounds", (long) rules.pressDiceRounds());
    }
}
