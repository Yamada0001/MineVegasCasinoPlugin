package com.minevegascasino.plugin.games.arcade;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.config.SlotConfig.CurrencyIcon;
import com.minevegascasino.plugin.data.RankGui;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGame;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.util.Sched;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;

/** Owns tables on their machine region; player views are immutable scheduled messages. */
public final class ArcadeService implements Listener {
    private final MineVegasCasinoPlugin plugin;
    private final Map<Machine, Table> tables = new ConcurrentHashMap<>();
    private final ViewTickets views = new ViewTickets();
    private final SecureRandom seeds = new SecureRandom();
    private volatile ArcadeConfig config;

    static final class Table {
        final MachineRef ref;
        final UUID id = UUID.randomUUID();
        final ArcadeGame.Type type;
        final Map<UUID, String> members = new LinkedHashMap<>();
        final Set<UUID> ready = new LinkedHashSet<>();
        final Set<UUID> viewers = ConcurrentHashMap.newKeySet();
        int bet;
        long version;
        volatile ArcadeRound round;
        Table(Machine machine, int bet) {
            this.ref = MachineRef.capture(machine);
            this.type = ArcadeGame.Type.valueOf(machine.kind.name());
            this.bet = bet;
        }
    }

    public record RoundView(UUID id, ArcadeGame.Snapshot snapshot, List<String> names,
                            List<Long> payouts, boolean funding, String result) {}
    public record View(MachineRef ref, UUID tableId, long version, ArcadeGame.Type type, int bet,
                       int selection, List<Integer> tiers, List<ArcadePayments.Seat> seats,
                       Set<UUID> ready, UUID host, ArcadeConfig config, RoundView round,
                       CurrencyIcon currencyIcon, boolean participant,
                       Map<Integer, CurrencyIcon> betIcons, List<CurrencyIcon> sicboIcons) {
        public View {
            tiers = List.copyOf(tiers);
            seats = List.copyOf(seats);
            ready = Set.copyOf(ready);
            java.util.Objects.requireNonNull(currencyIcon, "currencyIcon");
            betIcons = Map.copyOf(betIcons);
            sicboIcons = List.copyOf(sicboIcons);
            if (sicboIcons.size() != 3) throw new IllegalArgumentException("Three Sicbo option icons required");
        }
    }

    public ArcadeService(MineVegasCasinoPlugin plugin) {
        this.plugin = plugin;
        this.reload();
    }

    MineVegasCasinoPlugin plugin() { return this.plugin; }
    ArcadeConfig config() { return this.config; }
    public ArcadeVisualSettings visualSettings() { return this.config.visuals(); }
    long nextSeed() { return this.seeds.nextLong(); }

    public void reload() {
        try {
            this.config = ArcadeConfig.load(this.plugin);
        } catch (RuntimeException ex) {
            this.config = new ArcadeConfig(false, 30, 200, 80, com.minevegascasino.plugin.games.arcade.core.Rules.defaults());
            this.plugin.getLogger().log(Level.SEVERE, "New games disabled: invalid games.yml", ex);
        }
    }

    public static boolean supports(Machine.Kind kind) {
        return kind.arcade();
    }

    boolean dispatch(MachineRef ref, Runnable action) {
        if (!ref.isCurrent(this.plugin.machines())) return false;
        var location = ref.machine().at();
        if (location == null) return false;
        return Sched.runAt(this.plugin, location, () -> {
            if (ref.isCurrent(this.plugin.machines())) action.run();
        }) != Sched.NONE;
    }

    /** Reconnect hook: reopen the live table view for a returning participant. */
    public void resume(Player player, Machine machine) {
        Table table = this.tables.get(machine);
        if (table == null) return;
        ArcadeRound round = table.round;
        UUID id = player.getUniqueId();
        if (round == null || !round.participantIds().contains(id)) return;
        this.dispatch(table.ref, () -> {
            if (table.round == round && Bukkit.getPlayer(id) == player) {
                round.online(id);
                this.show(table, id, false);
            }
        });
    }

    public void open(Player player, Machine machine) {
        if (!this.allowed(player, machine)) return;
        MachineRef ref = MachineRef.capture(machine);
        this.dispatch(ref, () -> {
            Table table = this.tables.computeIfAbsent(machine, key -> new Table(key, this.plugin.betOf(player)));
            if (!table.ref.isCurrent(this.plugin.machines())) return;
            this.show(table, player.getUniqueId(), false);
        });
    }

    private boolean allowed(Player player, Machine machine) {
        if (!this.plugin.machines().isCurrent(machine)) { this.message(player, "deleted"); return false; }
        Table existing = this.tables.get(machine);
        if (!this.config.enabled() && (existing == null || existing.round == null)) {
            this.message(player, "disabled"); return false;
        }
        if (!player.hasPermission("minevegascasino.use")) { this.message(player, "denied"); return false; }
        if (this.plugin.machines().tooFarToUse(player, machine)) { this.message(player, "too-far"); return false; }
        return true;
    }

    void message(Player player, String key, Object... values) {
        Sched.player(this.plugin, player, () -> this.plugin.msg().send(player, Lang.text("game.arcade." + key, values)));
    }

    void message(UUID id, String key, Object... values) { this.message(Bukkit.getPlayer(id), key, values); }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void interact(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Machine machine = this.plugin.machines().machineOf(event.getRightClicked());
        if (machine == null || !supports(machine.kind)) return;
        event.setCancelled(true);
        this.open(event.getPlayer(), machine);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof ArcadeGui.Holder holder)
            || !(event.getWhoClicked() instanceof Player player)) return;
        boolean wasCancelled = event.isCancelled();
        event.setCancelled(true);
        if (wasCancelled || event.getClickedInventory() != event.getView().getTopInventory()
            || event.getClick() != ClickType.LEFT && event.getClick() != ClickType.RIGHT) return;
        ArcadeGui.Button button = holder.button(event.getRawSlot());
        if (button == null) return;
        if (button.action().equals("close")) { player.closeInventory(); return; }
        View view = holder.view();
        if (!view.ref().isCurrent(this.plugin.machines()) || !this.allowed(player, view.ref().machine())) {
            player.closeInventory();
            return;
        }
        if (button.action().equals("rank")) {
            Sched.playerLater(this.plugin, player, () -> {
                if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder() == holder
                    && view.ref().isCurrent(this.plugin.machines()) && this.allowed(player, view.ref().machine())) {
                    RankGui.open(this.plugin, player, view.ref().machine());
                }
            }, 1L);
            return;
        }
        if (!this.dispatch(view.ref(), () -> this.action(player.getUniqueId(), view, button))) {
            player.closeInventory();
            this.message(player, "deleted");
        } else {
            this.cue(player, "ui.button.click", 0.5F, 1.6F);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void drag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof ArcadeGui.Holder) event.setCancelled(true);
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        this.views.forgetViewer(id);
        for (Table table : this.tables.values()) {
            table.viewers.remove(id);
            this.dispatch(table.ref, () -> {
                if (table.round != null) table.round.offline(id);
                else if (table.members.remove(id) != null) {
                    table.ready.remove(id); table.version++; this.refresh(table);
                }
            });
        }
    }

    private void action(UUID actor, View view, ArcadeGui.Button button) {
        Table table = this.tables.get(view.ref().machine());
        if (table == null || !table.id.equals(view.tableId()) || !table.ref.isCurrent(this.plugin.machines())) return;
        Player player = Bukkit.getPlayer(actor);
        if (player == null) return;
        if (table.round != null) {
            if (view.round() == null || !table.round.id().equals(view.round().id())) { this.show(table, actor, true); return; }
            table.round.act(actor, view.round().snapshot().version(), button);
            return;
        }
        if (button.action().equals("back")) { this.show(table, actor, true); return; }
        if (view.version() != table.version) { this.message(player, "stale"); this.show(table, actor, true); return; }
        switch (button.action()) {
            case "select" -> {
                if (table.type != ArcadeGame.Type.SICBO || button.argument() < 0 || button.argument() > 2) return;
                this.plugin.setSicboPick(player, button.argument());
                this.show(table, actor, true);
                this.cue(player, "ui.button.click", 0.5F, 1.3F);
            }
            case "bet" -> {
                if (!table.members.isEmpty()) { this.message(player, "bet-locked"); return; }
                if (!this.plugin.cfg().tiers.contains(button.argument())) return;
                table.bet = button.argument(); table.version++;
                int selectedBet = table.bet;
                Sched.player(this.plugin, player, () -> this.plugin.setBet(player, selectedBet));
                this.refresh(table);
            }
            case "solo" -> {
                if (!table.members.isEmpty()) { this.message(player, "busy"); return; }
                int selection = this.selection(table, player);
                if (selection < 0) { this.message(player, "sicbo-pick"); return; }
                if (selection != view.selection()) { this.show(table, actor, true); return; }
                this.start(table, List.of(new ArcadePayments.Seat(actor, player.getName())), false, selection);
            }
            case "join" -> {
                if (!table.type.competitive() || table.members.size() >= 4 || this.plugin.isSpinning(player)) { this.message(player, "busy"); return; }
                // A joiner must ready up themselves; existing members keep their confirmed state.
                if (table.members.putIfAbsent(actor, player.getName()) == null) table.version++;
                this.refresh(table);
            }
            case "ready" -> {
                if (!table.members.containsKey(actor)) return;
                if (!table.ready.add(actor)) table.ready.remove(actor);
                this.cue(player, "block.note_block.bell", 0.6F, table.ready.contains(actor) ? 1.4F : 0.9F);
                table.version++; this.refresh(table);
            }
            case "leave" -> {
                if (table.members.remove(actor) != null) {
                    table.ready.remove(actor); table.version++; this.refresh(table);
                }
            }
            case "multi" -> {
                if (table.members.isEmpty() || !table.members.keySet().iterator().next().equals(actor)) return;
                if (!table.type.competitive()) return;
                if (table.members.size() < 2 || !table.ready.containsAll(table.members.keySet())) { this.message(player, "all-ready"); return; }
                List<ArcadePayments.Seat> seats = new ArrayList<>();
                table.members.forEach((id, name) -> seats.add(new ArcadePayments.Seat(id, name)));
                Collections.shuffle(seats, new java.util.Random(this.nextSeed()));
                this.start(table, seats, true, view.selection());
            }
            default -> { }
        }
    }

    private void start(Table table, List<ArcadePayments.Seat> seats, boolean multiplayer, int selection) {
        if (!table.ref.isCurrent(this.plugin.machines()) || table.ref.machine().busy || !this.config.enabled()) return;
        ArcadeRound round;
        try {
            round = new ArcadeRound(this, table, seats, multiplayer, selection, this.config, this.nextSeed());
        } catch (IllegalArgumentException | ArithmeticException ex) {
            seats.forEach(seat -> this.message(seat.id(), "invalid-stake"));
            return;
        }
        Set<UUID> ids = new LinkedHashSet<>();
        seats.forEach(seat -> ids.add(seat.id()));
        if (!this.plugin.reservePlayers(table.ref.machine(), ids)) { seats.forEach(seat -> this.message(seat.id(), "busy")); return; }
        table.ref.machine().busy = true;
        table.round = round; table.version++;
        this.announceStart(table);
        try {
            this.plugin.track(round);
            round.begin();
        } catch (RuntimeException ex) {
            this.plugin.getLogger().log(Level.SEVERE, "Cannot start new game", ex);
            try { round.abort(); }
            finally { this.plugin.releasePlayers(table.ref.machine(), ids); }
        }
    }

    void refresh(Table table) {
        for (UUID viewer : table.viewers) this.show(table, viewer, true);
    }

    private int selection(Table table, Player player) {
        if (table.type != ArcadeGame.Type.SICBO) return 0;
        return this.plugin.hasSicboPick(player) ? this.plugin.sicboPickOf(player) : -1;
    }

    void cue(Player player, String sound, float volume, float pitch) {
        try {
            Sched.player(this.plugin, player, () -> {
                try { player.playSound(player.getLocation(), sound, volume, pitch); }
                catch (RuntimeException | LinkageError | AssertionError ignored) { /* Cosmetic only. */ }
            });
        } catch (RuntimeException | LinkageError | AssertionError ignored) { /* No scheduler during shutdown. */ }
    }

    private void announceStart(Table table) {
        try {
            var at = table.ref.machine().at();
            if (at == null || at.getWorld() == null) return;
            at.getWorld().playSound(at, "entity.experience_orb.pickup", 0.7F, 1.2F);
            if (!table.members.isEmpty()) {
                this.cue(Bukkit.getPlayer(table.members.keySet().iterator().next()), "entity.experience_orb.pickup", 0.5F, 1.6F);
            }
        } catch (RuntimeException | LinkageError | AssertionError ignored) { /* Never strand a reserved table. */ }
    }

    void show(Table table, UUID viewer, boolean onlyIfViewing) {
        this.render(table, viewer, onlyIfViewing, table.round);
    }

    private void render(Table table, UUID viewer, boolean onlyIfViewing, ArcadeRound round) {
        Player player = Bukkit.getPlayer(viewer);
        if (player == null) { table.viewers.remove(viewer); return; }
        if (!table.ref.isCurrent(this.plugin.machines())) return;
        // Include pending explicit opens: a newer snapshot may supersede the requested one.
        if (!onlyIfViewing) table.viewers.add(viewer);
        List<ArcadePayments.Seat> seats = new ArrayList<>();
        table.members.forEach((id, name) -> seats.add(new ArcadePayments.Seat(id, name)));
        UUID host = table.members.isEmpty() ? null : table.members.keySet().iterator().next();
        View view = new View(table.ref, table.id, table.version, table.type, table.bet, this.selection(table, player),
            List.copyOf(this.plugin.cfg().tiers), List.copyOf(seats), Set.copyOf(table.ready), host,
            round == null ? this.config : round.settings(), round == null ? null : round.view(viewer),
            this.plugin.cfg().currencyIcon, round != null && round.participantIds().contains(viewer),
            this.plugin.cfg().betIcons, this.plugin.cfg().sicboIcons);
        ViewTickets.Ticket ticket = this.views.issue(viewer, table.id, !onlyIfViewing);
        Sched.player(this.plugin, player, () -> {
            if (table.ref.isCurrent(this.plugin.machines()) && this.views.current(ticket)) {
                boolean requested = this.views.requested(ticket);
                if (!onlyIfViewing && !requested) return;
                if (!requested && !ArcadeGui.viewing(player, view.tableId())) {
                    table.viewers.remove(viewer);
                    return;
                }
                // Vault access belongs to the player's scheduler, not the table's region.
                double balance = this.plugin.eco().balance(player);
                List<String> rankLore = view.round() == null && this.plugin.cfg().rankEnabled
                    ? RankGui.entryLore(this.plugin, view.ref().machine()) : List.of();
                ArcadeGui.open(player, view, !requested, balance, rankLore);
                if (requested) {
                    table.viewers.add(viewer);
                    this.views.rendered(ticket);
                }
            }
        });
    }

    void finished(Table table, ArcadeRound round) {
        if (table.round != round) return;
        // Cancel queued board opens before delivering results, including instant rounds that never drew a board.
        this.views.forgetTable(table.id);
        table.round = null; table.members.clear(); table.ready.clear(); table.version++;
        long version = table.version;
        boolean completed = round.completed();
        Set<UUID> viewers = Set.copyOf(table.viewers);
        table.viewers.clear();
        if (completed) round.notifyParticipants();
        for (UUID viewer : viewers) {
            if (completed && round.participantIds().contains(viewer)) continue;
            Player player = Bukkit.getPlayer(viewer);
            if (player != null) Sched.player(this.plugin, player, () -> closeFinished(player, table.id, round.id(), version));
        }
        if (!table.ref.isCurrent(this.plugin.machines())) this.tables.remove(table.ref.machine(), table);
    }

    static boolean belongsToFinishedRound(View view, UUID tableId, UUID roundId, long version) {
        return view.tableId().equals(tableId) && (view.round() != null
            ? view.round().id().equals(roundId) : view.version() < version);
    }

    static void closeFinished(Player player, UUID tableId, UUID roundId, long version) {
        if (player.getOpenInventory().getTopInventory().getHolder() instanceof ArcadeGui.Holder holder
            && belongsToFinishedRound(holder.view(), tableId, roundId, version)) player.closeInventory();
    }

    public void abort(Machine machine) {
        Table table = this.tables.remove(machine);
        if (table == null) return;
        this.views.forgetTable(table.id);
        if (table.round != null) table.round.abort();
        table.members.clear(); table.ready.clear(); table.viewers.clear();
    }

    public void clear() {
        for (Machine machine : List.copyOf(this.tables.keySet())) this.abort(machine);
    }
}
