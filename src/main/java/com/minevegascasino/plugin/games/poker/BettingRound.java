package com.minevegascasino.plugin.games.poker;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/** Pure no-all-in betting state. Quotes never mutate; commit only after a successful debit. */
public final class BettingRound {
    public static final long MAX_STREET_BET = 1_000_000_000_000L;
    private final long unit;
    private final long[] paid;
    private final boolean[] folded;
    private final Set<Integer> pending = new LinkedHashSet<>();
    private long target;
    private long minimumRaise;
    private int current = -1;
    private long version;

    public BettingRound(int players, long unit) {
        if (players < 2 || players > 3 || unit < 1 || unit > Integer.MAX_VALUE) throw new IllegalArgumentException("Invalid poker setup");
        this.unit = unit;
        this.paid = new long[players];
        this.folded = new boolean[players];
        startStreet();
    }

    public void startStreet() {
        Arrays.fill(this.paid, 0L);
        this.target = 0;
        this.minimumRaise = this.unit;
        this.pending.clear();
        for (int index = 0; index < this.folded.length; index++) if (!this.folded[index]) this.pending.add(index);
        this.current = -1;
        advance();
    }

    public int current() { return this.current; }
    public long version() { return this.version; }
    public long target() { return this.target; }
    public long minimumRaise() { return this.minimumRaise; }
    public long paid(int index) { return this.paid[index]; }
    public boolean folded(int index) { return this.folded[index]; }
    public boolean complete() { return this.current < 0; }
    public int alive() { int count = 0; for (boolean value : this.folded) if (!value) count++; return count; }
    public boolean acting(int index, long token) { return index >= 0 && index == this.current && token == this.version && !this.folded[index]; }

    public long callCost(int index) {
        requireTurn(index);
        return this.target - this.paid[index];
    }

    public long raiseCost(int index, long increment) {
        requireTurn(index);
        if (increment < this.minimumRaise || increment > MAX_STREET_BET - this.target) throw new IllegalArgumentException("Raise outside limits");
        return Math.addExact(callCost(index), increment);
    }

    public void call(int index) {
        requireTurn(index);
        this.paid[index] = this.target;
        this.pending.remove(index);
        advance();
    }

    public void raise(int index, long increment) {
        raiseCost(index, increment);
        this.target += increment;
        this.minimumRaise = increment;
        this.paid[index] = this.target;
        this.pending.clear();
        for (int player = 0; player < this.folded.length; player++) if (player != index && !this.folded[player]) this.pending.add(player);
        advance();
    }

    public void fold(int index) {
        if (index < 0 || index >= this.folded.length || this.folded[index]) return;
        this.folded[index] = true;
        this.pending.remove(index);
        if (alive() <= 1 || this.current == index) advance();
    }

    private void requireTurn(int index) {
        if (!acting(index, this.version)) throw new IllegalStateException("Not the current poker player");
    }

    private void advance() {
        this.version++;
        if (alive() <= 1 || this.pending.isEmpty()) { this.current = -1; return; }
        for (int offset = 1; offset <= this.folded.length; offset++) {
            int next = Math.floorMod(this.current + offset, this.folded.length);
            if (this.pending.contains(next)) { this.current = next; return; }
        }
        this.current = -1;
    }
}
