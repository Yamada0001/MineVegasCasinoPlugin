package com.minevegascasino.plugin.command;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.Payouts;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Per-player payout-factor editor inside the admin panel: pick a machine, then browse or
 * search players (online first, then known offline), set each player's personal factor,
 * clear it back to the machine default, or copy this machine's whole per-player table to
 * every other machine. All factor writes are validated by Payouts and persisted by the
 * machine manager's next save.
 */
public final class PlayerFactors implements Listener {
    private static final Map<UUID, Long> SESSIONS = new ConcurrentHashMap<>();
    private static final AtomicLong SEQUENCE = new AtomicLong();
    /** Search terms per admin; empty means the unfiltered list. */
    private static final Map<UUID, String> SEARCHES = new ConcurrentHashMap<>();
    private final MineVegasCasinoPlugin plugin;

    public PlayerFactors(MineVegasCasinoPlugin plugin) { this.plugin = plugin; }

    public static void invalidate() {
        SESSIONS.clear();
        SEARCHES.clear();
    }

    private static boolean current(Holder view) {
        return view != null && Long.valueOf(view.session).equals(SESSIONS.get(view.owner));
    }

    private static boolean permitted(Player player) {
        return player.isOnline() && player.hasPermission(SlotCommands.ADMIN_PERMISSION)
            && player.hasPermission(SlotCommands.PANEL_PERMISSION);
    }

    /** Machines picker first: the per-player table belongs to one machine at a time. */
    public static void openMachines(MineVegasCasinoPlugin plugin, Player player, int requestedPage) {
        if (!permitted(player)) return;
        plugin.chat().cancel(player);
        List<Machine> machines = plugin.machines().all().stream()
            .sorted(java.util.Comparator.comparing(machine -> machine.name)).toList();
        int maxPage = machines.isEmpty() ? 0 : (machines.size() - 1) / 28;
        int page = Math.clamp(requestedPage, 0, maxPage);
        Holder holder = new Holder(player.getUniqueId(), SEQUENCE.incrementAndGet(), null, page);
        SESSIONS.put(holder.owner, holder.session);
        holder.inventory = Bukkit.createInventory(holder, 54,
            Msg.component(Lang.text("admin.factors.title-machines", page + 1, maxPage + 1)));
        WheelGui.fillDark(holder.inventory);
        for (int index = page * 28; index < Math.min(machines.size(), (page + 1) * 28); index++) {
            Machine machine = machines.get(index);
            int local = index % 28;
            int slot = 10 + local / 7 * 9 + local % 7;
            holder.inventory.setItem(slot, WheelGui.item(Material.ENDER_CHEST, "&e" + machine.name,
                List.of(Lang.text("admin.factors.machine-info", machine.kind.displayName(),
                        Payouts.format(machine.payoutFactor()), machine.playerFactors().size()),
                    Lang.text("admin.factors.machine-hint"))));
            holder.actions.put(slot, () -> openPlayers(plugin, player, machine, ""));
        }
        if (machines.isEmpty()) {
            holder.inventory.setItem(22, WheelGui.item(Material.OAK_SIGN,
                Lang.text("admin.panel.no-machines"), List.of(Lang.text("admin.panel.create-hint"))));
        }
        if (page > 0) nav(holder, 45, Material.ARROW, "admin.panel.previous",
            () -> openMachines(plugin, player, page - 1));
        if (page < maxPage) nav(holder, 53, Material.ARROW, "admin.panel.next",
            () -> openMachines(plugin, player, page + 1));
        nav(holder, 49, Material.ARROW, "admin.factors.back", () -> AdminPanel.open(plugin, player));
        nav(holder, 8, Material.BARRIER, "admin.panel.close", player::closeInventory);
        player.openInventory(holder.inventory);
    }

    /** Player list for one machine: online players first, then known offline names, filtered by the search term. */
    static void openPlayers(MineVegasCasinoPlugin plugin, Player player, Machine machine, String search) {
        if (!permitted(player) || plugin.machines().get(machine.name) != machine) return;
        plugin.chat().cancel(player);
        SEARCHES.put(player.getUniqueId(), search);
        String needle = search == null ? "" : search.toLowerCase(java.util.Locale.ROOT);
        List<Entry> entries = new ArrayList<>();
        // Online players always visible (searchable) even if never ranked.
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (needle.isEmpty() || online.getName().toLowerCase(java.util.Locale.ROOT).contains(needle)) {
                entries.add(new Entry(online.getUniqueId(), online.getName(), true));
            }
        }
        for (var known : plugin.points().knownPlayers().entrySet()) {
            if (entries.stream().anyMatch(entry -> entry.id().equals(known.getKey()))) continue;
            String name = known.getValue();
            if (name != null && !name.isBlank()
                && (needle.isEmpty() || name.toLowerCase(java.util.Locale.ROOT).contains(needle))) {
                entries.add(new Entry(known.getKey(), name, false));
            }
        }
        // Players with a personal factor on this machine float to the top.
        entries.sort((a, b) -> {
            int fa = machine.playerFactor(a.id()) == null ? 1 : 0;
            int fb = machine.playerFactor(b.id()) == null ? 1 : 0;
            if (fa != fb) return Integer.compare(fa, fb);
            int oa = a.online() ? 0 : 1;
            int ob = b.online() ? 0 : 1;
            if (oa != ob) return Integer.compare(oa, ob);
            return a.name().compareToIgnoreCase(b.name());
        });
        int maxPage = entries.isEmpty() ? 0 : (entries.size() - 1) / 28;
        int page = 0;
        Holder holder = new Holder(player.getUniqueId(), SEQUENCE.incrementAndGet(), machine, page);
        holder.search = search == null ? "" : search;
        SESSIONS.put(holder.owner, holder.session);
        holder.inventory = Bukkit.createInventory(holder, 54,
            Msg.component(Lang.text("admin.factors.title-players", machine.name,
                search == null || search.isBlank() ? Lang.text("admin.factors.search-all") : search)));
        WheelGui.fillDark(holder.inventory);
        holder.inventory.setItem(4, WheelGui.item(Material.COMMAND_BLOCK, "&e" + machine.name,
            List.of(Lang.text("admin.factors.machine-info", machine.kind.displayName(),
                    Payouts.format(machine.payoutFactor()), machine.playerFactors().size()),
                Lang.text("admin.factors.default-hint"))));
        for (int index = 0; index < Math.min(entries.size(), 28); index++) {
            Entry entry = entries.get(index);
            int slot = 10 + index / 7 * 9 + index % 7;
            Double personal = machine.playerFactor(entry.id());
            List<String> lore = new ArrayList<>();
            lore.add(Lang.text("admin.factors.player-effective",
                Payouts.format(personal == null ? machine.payoutFactor() : personal)));
            if (personal == null) lore.add(Lang.text("admin.factors.player-inherit"));
            else lore.add(Lang.text("admin.factors.player-personal", Payouts.format(personal)));
            lore.add(Lang.text("admin.factors.player-hint"));
            if (!entry.online()) lore.add(Lang.text("admin.factors.player-offline"));
            Material icon = personal == null ? (entry.online() ? Material.PLAYER_HEAD : Material.SKELETON_SKULL)
                : Material.GOLDEN_APPLE;
            holder.inventory.setItem(slot, WheelGui.item(icon, "&e" + entry.name(), lore));
            holder.actions.put(slot, () -> promptFactor(plugin, player, machine, entry));
        }
        if (entries.isEmpty()) {
            holder.inventory.setItem(22, WheelGui.item(Material.OAK_SIGN,
                Lang.text("admin.factors.no-players"), List.of(Lang.text("admin.factors.search-hint"))));
        }
        nav(holder, 48, Material.SPYGLASS, "admin.factors.search",
            () -> promptSearch(plugin, player, machine));
        nav(holder, 50, Material.COMPARATOR, "admin.factors.sync",
            () -> confirmSync(plugin, player, machine));
        nav(holder, 49, Material.ARROW, "admin.factors.back-machines",
            () -> openMachines(plugin, player, 0));
        nav(holder, 8, Material.BARRIER, "admin.panel.close", player::closeInventory);
        player.openInventory(holder.inventory);
    }

    private static void promptSearch(MineVegasCasinoPlugin plugin, Player player, Machine machine) {
        if (!permitted(player)) return;
        player.closeInventory();
        plugin.chat().ask(player, Lang.text("admin.factors.prompt.search"), value -> {
            if (!permitted(player) || plugin.machines().get(machine.name) != machine) return;
            openPlayers(plugin, player, machine, value.trim());
        });
    }

    private static void promptFactor(MineVegasCasinoPlugin plugin, Player player, Machine machine, Entry entry) {
        if (!permitted(player) || plugin.machines().get(machine.name) != machine) return;
        player.closeInventory();
        Double current = machine.playerFactor(entry.id());
        plugin.chat().ask(player, Lang.text("admin.factors.prompt.factor",
            entry.name(), Payouts.format(current == null ? machine.payoutFactor() : current)), value -> {
            if (!permitted(player) || plugin.machines().get(machine.name) != machine) return;
            String trimmed = value.trim();
            if (trimmed.equalsIgnoreCase("清除") || trimmed.equalsIgnoreCase("clear") || trimmed.equals("0?")) {
                machine.clearPlayerFactor(entry.id());
                plugin.machines().save();
                plugin.msg().send(player, Lang.text("admin.factors.cleared", entry.name(), machine.name));
            } else {
                double factor;
                try {
                    factor = Payouts.validate(Double.parseDouble(trimmed));
                } catch (RuntimeException ex) {
                    plugin.msg().send(player, Lang.text("admin.factor.invalid"));
                    openPlayers(plugin, player, machine, SEARCHES.getOrDefault(player.getUniqueId(), ""));
                    return;
                }
                machine.playerFactor(entry.id(), factor);
                plugin.machines().save();
                plugin.msg().send(player, Lang.text("admin.factors.updated",
                    entry.name(), machine.name, Payouts.format(factor)));
            }
            openPlayers(plugin, player, machine, SEARCHES.getOrDefault(player.getUniqueId(), ""));
        });
    }

    /** Double-check before copying this machine's per-player table onto every other machine. */
    private static void confirmSync(MineVegasCasinoPlugin plugin, Player player, Machine machine) {
        if (!permitted(player) || plugin.machines().get(machine.name) != machine) return;
        plugin.chat().cancel(player);
        Holder holder = new Holder(player.getUniqueId(), SEQUENCE.incrementAndGet(), machine, 0);
        SESSIONS.put(holder.owner, holder.session);
        holder.inventory = Bukkit.createInventory(holder, 54,
            Msg.component(Lang.text("admin.factors.sync-title")));
        WheelGui.fillDark(holder.inventory);
        holder.inventory.setItem(4, WheelGui.item(Material.COMPARATOR,
            Lang.text("admin.factors.sync-summary", machine.name, machine.playerFactors().size()),
            List.of(Lang.text("admin.factors.sync-hint"))));
        holder.actions.put(20, () -> {
            if (plugin.machines().get(machine.name) != machine) return;
            int updated = 0;
            for (Machine other : plugin.machines().all()) {
                if (other == machine) continue;
                machine.copyPlayerFactorsTo(other);
                updated++;
            }
            plugin.machines().save();
            plugin.msg().send(player, Lang.text("admin.factors.sync-done", machine.name, updated));
            openPlayers(plugin, player, machine, SEARCHES.getOrDefault(player.getUniqueId(), ""));
        });
        holder.inventory.setItem(20, WheelGui.item(Material.LIME_CONCRETE,
            Lang.text("admin.panel.confirm"), List.of(Lang.text("admin.factors.sync-confirm-hint"))));
        holder.actions.put(24, () -> openPlayers(plugin, player, machine, SEARCHES.getOrDefault(player.getUniqueId(), "")));
        holder.inventory.setItem(24, WheelGui.item(Material.RED_CONCRETE,
            Lang.text("admin.panel.cancel"), List.of(Lang.text("admin.panel.cancel-hint"))));
        nav(holder, 49, Material.ARROW, "admin.factors.back-machines", () -> openMachines(plugin, player, 0));
        nav(holder, 8, Material.BARRIER, "admin.panel.close", player::closeInventory);
        player.openInventory(holder.inventory);
    }

    private static void nav(Holder holder, int slot, Material icon, String key, Runnable action) {
        String text = Lang.text(key);
        holder.inventory.setItem(slot, WheelGui.item(icon, text, List.of(Lang.text(key + "-hint"))));
        holder.actions.put(slot, action);
    }

    record Entry(UUID id, String name, boolean online) {}

    @EventHandler(priority = EventPriority.HIGHEST)
    public void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        boolean cancelled = event.isCancelled();
        event.setCancelled(true);
        if (cancelled || !(event.getWhoClicked() instanceof Player player) || !holder.owner.equals(player.getUniqueId())
            || event.getClickedInventory() != holder.inventory || event.getClick() != ClickType.LEFT || holder.queued
            || !permitted(player) || !current(holder)) return;
        Runnable action = holder.actions.get(event.getRawSlot());
        if (action == null) return;
        holder.queued = true;
        com.minevegascasino.plugin.util.Sched.playerLater(this.plugin, player, () -> {
            holder.queued = false;
            if (!permitted(player) || !current(holder)
                || player.getOpenInventory().getTopInventory() != holder.inventory) return;
            action.run();
        }, 1L);
    }

    @EventHandler
    public void drag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) event.setCancelled(true);
    }

    static final class Holder implements InventoryHolder {
        final UUID owner;
        final long session;
        final Machine machine;
        final int page;
        String search = "";
        final Map<Integer, Runnable> actions = new LinkedHashMap<>();
        Inventory inventory;
        boolean queued;
        Holder(UUID owner, long session, Machine machine, int page) {
            this.owner = owner; this.session = session; this.machine = machine; this.page = page;
        }
        @Override public @NotNull Inventory getInventory() { return java.util.Objects.requireNonNull(this.inventory); }
    }
}
