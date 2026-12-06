package com.minevegascasino.plugin.games.arcade.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class VoyageGame extends AbstractGame {
    private final Rules rules;
    private final int[] progress;
    private final int[] locked;
    private final boolean[] active;
    private final boolean[] reached;
    private final Action[] choices;
    private final Action[] lastActions;
    private final int[] lastDice;

    VoyageGame(int seats, long seed, Rules rules) {
        super(seats, seed);
        this.rules = rules;
        progress = new int[seats];
        locked = new int[seats];
        active = new boolean[seats];
        reached = new boolean[seats];
        choices = new Action[seats];
        lastActions = new Action[seats];
        lastDice = new int[seats];
        Arrays.fill(active, true);
        currentSeat = -1;
    }

    @Override
    Set<Action> actions(int viewer) {
        return active[viewer] && choices[viewer] == null ? Set.of(Action.SAFE, Action.RISK, Action.DOCK) : Set.of();
    }

    @Override
    void apply(int seat, Action action, int choice) {
        choices[seat] = action;
        if (pendingSeats().isEmpty()) {
            resolveRound();
        }
    }

    private void dock(int seat) {
        locked[seat] = scores[seat];
        active[seat] = false;
    }

    private void resolveRound() {
        for (int seat = 0; seat < seats; seat++) {
            lastActions[seat] = choices[seat];
            lastDice[seat] = 0;
            if (!active[seat]) {
                continue;
            }
            Action action = choices[seat];
            if (action == Action.DOCK) {
                dock(seat);
            } else if (action == Action.SAFE) {
                progress[seat]++;
                scores[seat]++;
            } else if (action == Action.RISK) {
                lastDice[seat] = die(seat);
                if (lastDice[seat] == 1) {
                    progress[seat] = Math.max(0, progress[seat] - 1);
                    scores[seat] = 0;
                } else {
                    progress[seat] += 2;
                    scores[seat] += 3;
                }
            } else {
                throw new IllegalStateException("Active seat has no choice");
            }
            if (progress[seat] >= rules.voyageLength()) {
                progress[seat] = rules.voyageLength();
                reached[seat] = true;
                dock(seat);
            }
        }
        Arrays.fill(choices, null);
        turn++;
        boolean anyActive = false;
        for (boolean sailing : active) {
            anyActive |= sailing;
        }
        if (!anyActive || round == rules.voyageRounds()) {
            for (int seat = 0; seat < seats; seat++) {
                if (active[seat]) {
                    dock(seat);
                }
            }
            finishVoyage();
        } else {
            round++;
        }
    }

    private int compareSeats(int left, int right) {
        int comparison = Boolean.compare(reached[left], reached[right]);
        if (comparison == 0) {
            comparison = Integer.compare(locked[left], locked[right]);
        }
        return comparison == 0 ? Integer.compare(progress[left], progress[right]) : comparison;
    }

    private void finishVoyage() {
        List<Integer> winners = new ArrayList<>();
        int best = 0;
        for (int seat = 0; seat < seats; seat++) {
            int comparison = compareSeats(seat, best);
            if (comparison > 0) {
                winners.clear();
                best = seat;
            }
            if (comparison >= 0) {
                winners.add(seat);
            }
        }
        finish(winners, Prize.zero(), "voyage_complete");
    }

    @Override
    void onTimeout() {
        for (int seat = 0; seat < seats; seat++) {
            if (active[seat] && choices[seat] == null) {
                choices[seat] = Action.DOCK;
            }
        }
        resolveRound();
    }

    @Override
    Move chooseComputerMove(int seat) {
        if (rules.voyageLength() - progress[seat] <= 2) {
            return new Move(Action.SAFE, 0);
        }
        boolean preserve = scores[seat] >= 6 && (round >= rules.voyageRounds() - 1
                || progress[seat] < rules.voyageLength() / 2);
        return new Move(preserve ? Action.DOCK : Action.RISK, 0);
    }

    @Override
    Set<Integer> pendingSeats() {
        Set<Integer> pending = new LinkedHashSet<>();
        if (!over()) {
            for (int seat = 0; seat < seats; seat++) {
                if (active[seat] && choices[seat] == null) {
                    pending.add(seat);
                }
            }
        }
        return pending;
    }

    @Override
    Map<String, Long> numbers() {
        Map<String, Long> values = new LinkedHashMap<>();
        values.put("length", (long) rules.voyageLength());
        values.put("rounds", (long) rules.voyageRounds());
        for (int seat = 0; seat < seats; seat++) {
            String prefix = "seat" + seat;
            values.put(prefix + "Progress", (long) progress[seat]);
            values.put(prefix + "Treasure", (long) scores[seat]);
            values.put(prefix + "Locked", (long) locked[seat]);
            values.put(prefix + "Active", active[seat] ? 1L : 0L);
            values.put(prefix + "Reached", reached[seat] ? 1L : 0L);
            // Only the PREVIOUS resolved round is public, never current submissions.
            values.put(prefix + "LastAction", lastActions[seat] == null ? -1L : (long) lastActions[seat].ordinal());
            values.put(prefix + "LastDie", (long) lastDice[seat]);
        }
        return values;
    }
}
