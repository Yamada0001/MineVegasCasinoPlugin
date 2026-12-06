package com.minevegascasino.plugin.games.arcade.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

abstract class AbstractGame implements ArcadeGame {
    final int seats;
    final int[] scores;
    final SplittableRandom boardRandom;
    private final SplittableRandom[] seatRandoms;
    long version;
    long turn = 1;
    int currentSeat;
    int round = 1;
    private Outcome result;

    AbstractGame(int seats, long seed) {
        this.seats = seats;
        scores = new int[seats];
        boardRandom = new SplittableRandom(mix(seed ^ 0xD1B54A32D192ED03L));
        seatRandoms = new SplittableRandom[seats];
        for (int seat = 0; seat < seats; seat++) {
            seatRandoms[seat] = new SplittableRandom(mix(seed + 0x9E3779B97F4A7C15L * (seat + 1)));
        }
    }

    private static long mix(long value) {
        long mixed = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
        return mixed ^ (mixed >>> 31);
    }

    final int die(int seat) {
        return seatRandoms[seat].nextInt(1, 7);
    }

    final void shuffle(int[] values) {
        for (int index = values.length - 1; index > 0; index--) {
            int swap = boardRandom.nextInt(index + 1);
            int temporary = values[index];
            values[index] = values[swap];
            values[swap] = temporary;
        }
    }

    final boolean over() {
        return result != null;
    }

    final List<Integer> scoreList() {
        List<Integer> list = new ArrayList<>(seats);
        for (int score : scores) {
            list.add(score);
        }
        return List.copyOf(list);
    }

    final void finish(List<Integer> winners, Prize prize, String reason) {
        if (result == null) {
            result = new Outcome(winners, prize, scoreList(), reason);
        }
    }

    final void finishByScores(String reason) {
        int best = Integer.MIN_VALUE;
        List<Integer> winners = new ArrayList<>();
        for (int seat = 0; seat < seats; seat++) {
            if (scores[seat] > best) {
                best = scores[seat];
                winners.clear();
            }
            if (scores[seat] == best) {
                winners.add(seat);
            }
        }
        finish(winners, Prize.zero(), reason);
    }

    @Override
    public final synchronized Snapshot snapshot(int viewer) {
        if (viewer < -1 || viewer >= seats) {
            throw new IllegalArgumentException("Invalid viewer");
        }
        Set<Action> available = viewer < 0 || over() ? Set.of() : actions(viewer);
        return new Snapshot(version, turn, currentSeat, round, over(), scoreList(),
                cells(viewer), available, numbers(), pendingSeats());
    }

    @Override
    public final synchronized boolean act(int seat, long expectedVersion, Action action, int choice) {
        if (over() || version != expectedVersion || seat < 0 || seat >= seats
                || action == null || !actions(seat).contains(action) || !validChoice(seat, action, choice)) {
            return false;
        }
        apply(seat, action, choice);
        version++;
        return true;
    }

    @Override
    public final synchronized void timeout(long expectedVersion) {
        if (!over() && version == expectedVersion) {
            onTimeout();
            version++;
        }
    }

    @Override
    public final synchronized boolean computerMove(int seat, long expectedVersion) {
        if (over() || version != expectedVersion || seat < 0 || seat >= seats || actions(seat).isEmpty()) {
            return false;
        }
        Move move = chooseComputerMove(seat);
        return act(seat, expectedVersion, move.action(), move.choice());
    }

    @Override
    public final synchronized Outcome outcome() {
        return result;
    }

    abstract Set<Action> actions(int viewer);
    abstract void apply(int seat, Action action, int choice);
    abstract void onTimeout();
    abstract Move chooseComputerMove(int seat);

    boolean validChoice(int seat, Action action, int choice) {
        return choice == -1 || choice == 0;
    }

    List<Cell> cells(int viewer) {
        return List.of();
    }

    Map<String, Long> numbers() {
        return Map.of();
    }

    Set<Integer> pendingSeats() {
        return over() || currentSeat < 0 ? Set.of() : Set.of(currentSeat);
    }

    record Move(Action action, int choice) { }
}
