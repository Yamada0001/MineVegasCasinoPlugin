package com.minevegascasino.plugin.games.arcade;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGame;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGames;
import com.minevegascasino.plugin.games.shared.GameResults;
import com.minevegascasino.plugin.games.shared.GameTask;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.Payouts;
import com.minevegascasino.plugin.util.Sched;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

/** One region-owned round. Fixed outcomes, payments and refunds have separate lifetimes. */
public final class ArcadeRound implements GameTask, Runnable {
    private final ArcadeService service;
    private final ArcadeService.Table table;
    private final MineVegasCasinoPlugin plugin;
    private final UUID id = UUID.randomUUID();
    private final List<ArcadePayments.Seat> humans;
    private final List<String> names;
    private final Set<UUID> participants;
    private final Set<UUID> offline = new HashSet<>();
    private final ArcadeConfig settings;
    private final boolean multiplayer;
    private final ArcadeGame game;
    private final ArcadePayments payments;
    private final boolean[] validated;
    private final double factor;
    private Sched.Handle timer = Sched.NONE;
    private long ticks;
    private long deadline;
    private long turn = -1;
    private boolean funding = true;
    private boolean paymentCallInProgress;
    private boolean abortRequested;
    private boolean closed;
    private boolean accounted;
    private List<Long> paid;

    ArcadeRound(ArcadeService service, ArcadeService.Table table, List<ArcadePayments.Seat> humans,
                boolean multiplayer, int selection, ArcadeConfig settings, long seed) {
        this.service = service; this.table = table; this.plugin = service.plugin();
        this.humans = List.copyOf(humans); this.settings = settings; this.multiplayer = multiplayer;
        this.factor = table.ref.machine().payoutFactor(this.humans.isEmpty() ? null : this.humans.getFirst().id());
        this.participants = Set.copyOf(humans.stream().map(ArcadePayments.Seat::id).toList());
        this.names = new ArrayList<>(humans.stream().map(ArcadePayments.Seat::name).toList());
        if (!multiplayer && table.type.competitive()) this.names.add(Lang.text("game.arcade.computer"));
        this.game = ArcadeGames.create(table.type, this.names.size(), seed, settings.rules(), selection);
        this.payments = new ArcadePayments(humans, table.bet);
        this.validated = new boolean[humans.size()];
        this.paid = java.util.Collections.nCopies(humans.size(), 0L);
        checkedMaximum(table.type, table.bet, settings, this.factor);
    }

    public UUID id() { return this.id; }
    public ArcadeConfig settings() { return this.settings; }
    @Override public Machine machine() { return this.table.ref.machine(); }
    @Override public UUID playerId() { return this.humans.getFirst().id(); }
    @Override public Set<UUID> participantIds() { return this.participants; }
    public boolean completed() { return !this.funding && this.game.outcome() != null && this.closed
        && this.payments.state() == ArcadePayments.State.CLOSED; }

    void begin() {
        this.syncVisual();
        this.timer = Sched.timerAt(this.plugin, this.machine().at(), this, 5, 5);
        if (this.timer == Sched.NONE) throw new IllegalStateException("Game timer was not scheduled");
        for (int index = 0; index < this.humans.size(); index++) {
            int seat = index;
            Player player = Bukkit.getPlayer(this.humans.get(index).id());
            if (player == null) { this.confirm(seat, false); return; }
            Sched.player(this.plugin, player, () -> {
                boolean valid = this.table.ref.isCurrent(this.plugin.machines()) && player.isOnline()
                    && player.hasPermission("minevegascasino.use")
                    && !this.plugin.machines().tooFarToUse(player, this.machine());
                this.service.dispatch(this.table.ref, () -> this.confirm(seat, valid));
            });
        }
        this.service.refresh(this.table);
    }

    private synchronized void confirm(int index, boolean valid) {
        if (this.closed || !this.funding || this.validated[index]) return;
        this.validated[index] = true;
        if (!valid) { this.abort(); return; }
        for (boolean response : this.validated) if (!response) return;
        for (ArcadePayments.Seat human : this.humans) if (Bukkit.getPlayer(human.id()) == null) { this.abort(); return; }
        if (!this.table.ref.isCurrent(this.plugin.machines())) { this.abort(); return; }
        boolean funded;
        this.paymentCallInProgress = true;
        try { funded = this.payments.fund(this.gateway()); }
        finally { this.paymentCallInProgress = false; }
        if (!funded || this.abortRequested || !this.table.ref.isCurrent(this.plugin.machines())) {
            this.humans.forEach(human -> this.service.message(human.id(), "charge-failed", this.table.bet));
            this.abort(); return;
        }
        this.funding = false;
        this.resetDeadline();
        this.sound("block.iron_trapdoor.open", 0.6F, 1.3F);
        this.afterMove();
    }

    private ArcadePayments.Gateway gateway() {
        return new ArcadePayments.Gateway() {
            @Override public boolean take(UUID player, long amount) {
                var account = Bukkit.getOfflinePlayer(player);
                return ArcadeRound.this.plugin.eco().has(account, amount) && ArcadeRound.this.plugin.eco().take(account, amount);
            }
            @Override public boolean give(UUID player, long amount) {
                return ArcadeRound.this.plugin.eco().give(Bukkit.getOfflinePlayer(player), amount);
            }
        };
    }

    @Override public synchronized void run() {
        if (this.closed) return;
        try {
            this.ticks += 5;
            if (!this.table.ref.isCurrent(this.plugin.machines()) || !this.plugin.taskActive(this)) { this.abort(); return; }
            this.syncVisual();
            if (this.funding) {
                if (this.ticks >= 200) this.abort();
                return;
            }
            ArcadeGame.Snapshot snapshot = this.game.snapshot(-1);
            if (snapshot.over()) { this.end(false); return; }
            boolean moved = false;
            if (this.table.type == ArcadeGame.Type.VOYAGE) {
                for (int seat : snapshot.pendingSeats()) {
                    if (seat >= this.humans.size()) { moved = this.game.computerMove(seat, snapshot.version()); break; }
                    if (this.isOffline(seat)) {
                        moved = this.game.act(seat, snapshot.version(), ArcadeGame.Action.DOCK, 0); break;
                    }
                }
            } else if (snapshot.currentSeat() >= this.humans.size() && this.table.type.competitive()) {
                moved = this.game.computerMove(snapshot.currentSeat(), snapshot.version());
            } else if (snapshot.currentSeat() >= 0 && this.isOffline(snapshot.currentSeat())) {
                this.game.timeout(snapshot.version()); moved = true;
            }
            if (!moved && this.ticks >= this.deadline) { this.game.timeout(snapshot.version()); moved = true; }
            if (moved) this.afterMove();
        } catch (RuntimeException ex) {
            this.plugin.getLogger().log(Level.SEVERE, "New game failed: " + this.machine().name + " round " + this.id, ex);
            this.abort();
        }
    }

    private boolean isOffline(int seat) {
        return seat < this.humans.size() && (this.offline.contains(this.humans.get(seat).id())
            || Bukkit.getPlayer(this.humans.get(seat).id()) == null);
    }

    synchronized void offline(UUID player) { if (this.participants.contains(player)) this.offline.add(player); }

    synchronized void online(UUID player) { this.offline.remove(player); }

    synchronized void act(UUID actor, long expectedVersion, ArcadeGui.Button button) {
        if (this.closed || this.funding || !this.table.ref.isCurrent(this.plugin.machines()) || !this.plugin.taskActive(this)) return;
        int seat = -1;
        for (int index = 0; index < this.humans.size(); index++) if (this.humans.get(index).id().equals(actor)) seat = index;
        if (seat < 0) return;
        ArcadeGame.Action action;
        try { action = ArcadeGame.Action.valueOf(button.action().toUpperCase(Locale.ROOT).replace('-', '_')); }
        catch (IllegalArgumentException ex) { return; }
        try {
            if (this.game.act(seat, expectedVersion, action, button.argument())) this.afterMove();
            else this.service.show(this.table, actor, true);
        } catch (RuntimeException ex) {
            this.plugin.getLogger().log(Level.SEVERE, "Invalid game transition: " + this.id, ex);
            this.abort();
        }
    }

    private void resetDeadline() {
        this.turn = this.game.snapshot(-1).turn();
        this.deadline = this.ticks + this.settings.turnSeconds() * 20L;
    }

    /** Region-safe world sound shared by all arcade games; missing worlds fail silently. */
    private void sound(String sound, float volume, float pitch) {
        try {
            World world = Bukkit.getWorld(this.machine().worldName);
            if (world == null) return;
            Location at = this.machine().center(world);
            world.playSound(at, sound, volume, pitch);
        } catch (RuntimeException | LinkageError | AssertionError registryUnavailable) {
            // Headless verification environments lack the sound registry; a missing cue stays cosmetic.
        }
    }

    private void syncVisual() {
        try {
            this.plugin.machines().syncArcade(this.table.ref, this.id, this.game.snapshot(-1), this.funding);
        } catch (RuntimeException ex) {
            this.plugin.getLogger().log(Level.WARNING, "Arcade rendering failed independently of payments: " + this.id, ex);
        }
    }

    private void finishVisual(boolean cancelled) {
        try { this.plugin.machines().finishArcade(this.table.ref, this.id, cancelled); }
        catch (RuntimeException ex) {
            this.plugin.getLogger().log(Level.WARNING, "Arcade visual retention failed: " + this.id, ex);
        }
    }

    private void afterMove() {
        this.syncVisual();
        this.playMoveSound();
        if (this.game.outcome() != null) { this.end(false); return; }
        if (this.game.snapshot(-1).turn() != this.turn) this.resetDeadline();
        this.service.refresh(this.table);
    }

    /** Discreet per-move feedback: reveal clicks, dice rolls, and reveal of a round end. */
    private void playMoveSound() {
        switch (this.table.type) {
            case SICBO -> this.sound("block.note_block.hat", 0.4F, 1.2F);
            case MINES -> this.sound("ui.button.click", 0.4F, 1.4F);
            case SCRATCH -> this.sound("block.honey_block.place", 0.5F, 1.5F);
            case PRESSDICE -> this.sound("block.note_block.xylophone", 0.6F, 1.1F);
            case MEMORY -> this.sound("ui.button.click", 0.35F, 1.8F);
            case VOYAGE -> this.sound("entity.boat.paddle_water", 0.5F, 1.2F);
        }
    }

    private void playOutcomeSound() {
        boolean anyWin = false;
        ArcadeGame.Outcome outcome = this.game.outcome();
        if (outcome != null) {
            if (this.table.type.competitive()) {
                anyWin = outcome.winners().contains(0) && (this.multiplayer || outcome.winners().size() == 1);
            } else {
                anyWin = outcome.prize().numerator().signum() > 0;
            }
        }
        if (anyWin) this.sound("entity.player.levelup", 0.9F, 1.15F);
        else this.sound("block.note_block.bell", 0.8F, 0.8F);
        // Personal cue only for participants, quiet enough not to stack in multiplayer.
        for (ArcadePayments.Seat seat : this.humans) this.service.cue(Bukkit.getPlayer(seat.id()), "ui.toast.in", 0.25F, 1.2F);
    }

    synchronized ArcadeService.RoundView view(UUID viewer) {
        int seat = -1;
        for (int index = 0; index < this.humans.size(); index++) if (this.humans.get(index).id().equals(viewer)) seat = index;
        ArcadeGame.Snapshot snapshot = this.game.snapshot(seat);
        return new ArcadeService.RoundView(this.id, snapshot, List.copyOf(this.names),
            List.copyOf(this.paid), this.funding, this.resultDescription(seat, snapshot));
    }

    private String resultDescription(int viewerSeat, ArcadeGame.Snapshot snapshot) {
        if (this.funding) return Lang.text("game.arcade.feedback.funding");
        ArcadeGame.Outcome outcome = this.game.outcome();
        if (outcome != null) {
            if (!this.table.type.competitive()) return Lang.text(outcome.prize().numerator().signum() > 0 ? "game.arcade.win" : "game.arcade.loss", this.names.getFirst());
            String winners = outcome.winners().stream().map(this.names::get).collect(java.util.stream.Collectors.joining(" / "));
            // Spectators receive names, never a personal win/loss. A multiplayer split is
            // not a stake refund, so the neutral draw wording carries no payout promise.
            if (viewerSeat < 0) return Lang.text("game.arcade.outcome.winners", winners);
            if (!outcome.winners().contains(viewerSeat)) return Lang.text("game.arcade.outcome.lost", winners);
            return Lang.text(outcome.winners().size() > 1 ? "game.arcade.outcome.draw" : "game.arcade.outcome.won");
        }
        if (this.table.type == ArcadeGame.Type.VOYAGE) {
            if (snapshot.pendingSeats().contains(viewerSeat)) return Lang.text("game.arcade.feedback.your-turn");
            boolean onlyComputers = !snapshot.pendingSeats().isEmpty()
                && snapshot.pendingSeats().stream().allMatch(seat -> seat >= this.humans.size());
            if (onlyComputers) {
                boolean submitted = viewerSeat >= 0 && snapshot.numbers().getOrDefault("seat" + viewerSeat + "Active", 0L) > 0;
                return Lang.text(submitted ? "game.arcade.feedback.waiting-computer" : "game.arcade.feedback.computer-turn");
            }
            String pending = snapshot.pendingSeats().stream().sorted().map(this.names::get).collect(java.util.stream.Collectors.joining(" / "));
            return Lang.text("game.arcade.feedback.choosing", pending);
        }
        if (snapshot.currentSeat() >= this.humans.size()) return Lang.text("game.arcade.feedback.computer-turn");
        if (snapshot.currentSeat() == viewerSeat && viewerSeat >= 0) return Lang.text("game.arcade.feedback.your-turn");
        return snapshot.currentSeat() >= 0 && snapshot.currentSeat() < this.names.size()
            ? Lang.text("game.arcade.feedback.player-turn", this.names.get(snapshot.currentSeat())) : Lang.text("game.arcade.waiting");
    }

    private List<Long> returns() {
        ArcadeGame.Outcome outcome = java.util.Objects.requireNonNull(this.game.outcome(), "Missing fixed game outcome");
        if (this.multiplayer) {
            List<Integer> priority = new ArrayList<>();
            for (int seat = 0; seat < this.humans.size(); seat++) priority.add(seat);
            return ArcadePayments.splitPot(this.table.bet, this.humans.size(), this.settings.multiplayerReturnPercent(), outcome.winners(), priority);
        }
        long amount;
        if (this.table.type.competitive()) {
            if (!outcome.winners().contains(0)) amount = 0;
            else if (outcome.winners().size() > 1) amount = this.table.bet;
            else amount = Payouts.scale(BigDecimal.valueOf(this.table.bet).multiply(BigDecimal.valueOf(this.settings.singleWinPercent()))
                .movePointLeft(2), this.factor);
        } else {
            long base = outcome.prize().basePay(this.table.bet);
            amount = outcome.prize().refund() ? base : Payouts.scale(base, this.factor);
        }
        return List.of(ArcadePayments.checkedAmount(amount));
    }

    @Override public synchronized void abort() { this.end(true); }

    private void end(boolean cancelled) {
        if (this.closed) return;
        if (this.paymentCallInProgress) {
            this.abortRequested = true;
            this.payments.cancel(this.gateway());
            return;
        }
        this.closed = true;
        Sched.cancel(this.timer);
        if (!cancelled && !this.funding && this.game.outcome() != null) {
            this.syncVisual();
            this.playOutcomeSound();
        }
        this.finishVisual(cancelled);
        try {
            if (!this.funding && this.game.outcome() != null) {
                this.payments.fix(this.returns());
                this.payments.settle(this.gateway());
                this.account();
            } else {
                this.payments.cancel(this.gateway());
            }
            this.reportReceipts();
        } catch (RuntimeException ex) {
            this.plugin.getLogger().log(Level.SEVERE, "Payment requires manual reconciliation: round " + this.id
                + " cancelled=" + cancelled + " state=" + this.payments.state(), ex);
            try {
                boolean fixed = this.payments.state() == ArcadePayments.State.RESULT_FIXED || this.payments.state() == ArcadePayments.State.CLOSED;
                this.payments.cancel(this.gateway());
                if (fixed) this.account();
                this.reportReceipts();
            } catch (RuntimeException compensationFailure) {
                this.plugin.getLogger().log(Level.SEVERE, "Compensation requires manual review: round " + this.id, compensationFailure);
            }
        } finally {
            this.machine().busy = false;
            this.plugin.untrack(this);
            this.service.finished(this.table, this);
        }
    }

    private void account() {
        if (this.accounted) return;
        this.accounted = true;
        List<Long> amounts = new ArrayList<>(java.util.Collections.nCopies(this.humans.size(), 0L));
        for (ArcadePayments.Receipt receipt : this.payments.receipts()) {
            if (receipt.operation() != ArcadePayments.Operation.PAYOUT || !receipt.success()) continue;
            for (int seat = 0; seat < this.humans.size(); seat++) if (this.humans.get(seat).id().equals(receipt.id())) amounts.set(seat, receipt.amount());
        }
        this.paid = List.copyOf(amounts);
        this.machine().recordRound((long) this.table.bet * this.humans.size(), amounts.stream().mapToLong(Long::longValue).sum());
        for (int seat = 0; seat < this.humans.size(); seat++) {
            ArcadePayments.Seat human = this.humans.get(seat);
            this.plugin.rank().add(this.machine(), human.id(), human.name(), this.table.bet);
            this.plugin.book(this.machine(), human.id(), human.name(), this.table.bet, this.paid.get(seat),
                this.table.type.name().toLowerCase(Locale.ROOT) + ":" + this.id);
        }
        this.plugin.requestSave();
        var thresholds = this.plugin.cfg();
        if (thresholds == null) return;
        for (int seat = 0; seat < this.humans.size(); seat++) {
            long payout = this.paid.get(seat);
            if (shouldBroadcast(payout, this.table.bet, thresholds.broadcastMin, thresholds.broadcastMinPay)) {
                try {
                    Sched.broadcast(this.plugin, Lang.text("game.arcade.broadcast", this.humans.get(seat).name(),
                        this.machine().name, Payouts.format((double) payout / this.table.bet), payout));
                } catch (RuntimeException ex) {
                    this.plugin.getLogger().log(Level.WARNING, "Arcade jackpot notification failed: " + this.id, ex);
                }
            }
        }
    }

    static boolean shouldBroadcast(long payout, long bet, double minimumMultiplier, long minimumPayout) {
        return bet > 0 && payout > bet && minimumMultiplier > 0.0
            && (double) payout / bet >= minimumMultiplier && payout >= minimumPayout;
    }

    void notifyParticipants() {
        UUID tableId = this.table.id;
        UUID roundId = this.id;
        long version = this.table.version;
        long bet = this.table.bet;
        var plugin = this.plugin;
        List<ArcadePayments.Receipt> receipts = this.payments.receipts();
        for (int seat = 0; seat < this.humans.size(); seat++) {
            UUID playerId = this.humans.get(seat).id();
            long paidOut = this.paid.get(seat);
            long unpaid = receipts.stream().filter(receipt -> receipt.operation() == ArcadePayments.Operation.PAYOUT
                && !receipt.success() && receipt.id().equals(playerId)).mapToLong(ArcadePayments.Receipt::amount).sum();
            plugin.gameResults().publish(plugin, playerId, player -> {
                ArcadeService.closeFinished(player, tableId, roundId, version);
                GameResults.showSettlement(plugin, player, bet, unpaid > 0 ? unpaid : paidOut, unpaid > 0);
            });
        }
    }

    private void reportReceipts() {
        for (ArcadePayments.Receipt receipt : this.payments.receipts()) {
            if (!receipt.success()) {
                this.plugin.getLogger().severe("Economy reconciliation required: round=" + this.id + " player=" + receipt.id()
                    + " operation=" + receipt.operation() + " amount=" + receipt.amount());
                this.service.message(receipt.id(), "payment-failed", receipt.amount());
            } else if (receipt.operation() == ArcadePayments.Operation.REFUND) {
                this.service.message(receipt.id(), "refunded", receipt.amount());
            } else if (receipt.operation() == ArcadePayments.Operation.PAYOUT) {
                this.service.message(receipt.id(), "paid", receipt.amount());
            }
        }
    }

    static void checkedMaximum(ArcadeGame.Type type, long bet, ArcadeConfig config, double factor) {
        ArcadePayments.checkedAmount(BigInteger.valueOf(bet).multiply(BigInteger.valueOf(4)));
        BigDecimal maximum = switch (type) {
            case SICBO -> BigDecimal.valueOf(bet).multiply(BigDecimal.valueOf(Math.max(config.rules().sicboNormalPay(), config.rules().sicboTriplePay())));
            case SCRATCH -> BigDecimal.valueOf(bet).multiply(BigDecimal.valueOf(100));
            case MINES -> {
                int count = config.rules().minesMaxReveals();
                BigInteger numerator = BigInteger.valueOf(bet).multiply(BigInteger.valueOf(config.rules().minesReturnPercent())).multiply(choose(25, count));
                BigInteger denominator = BigInteger.valueOf(100).multiply(choose(25 - config.rules().minesCount(), count));
                yield new BigDecimal(numerator.divide(denominator));
            }
            default -> BigDecimal.valueOf(bet).multiply(BigDecimal.valueOf(config.singleWinPercent())).movePointLeft(2);
        };
        ArcadePayments.checkedAmount(Payouts.scale(maximum, factor));
    }

    private static BigInteger choose(int count, int picked) {
        BigInteger result = BigInteger.ONE;
        for (int i = 1; i <= picked; i++) result = result.multiply(BigInteger.valueOf(count - i + 1L)).divide(BigInteger.valueOf(i));
        return result;
    }
}
