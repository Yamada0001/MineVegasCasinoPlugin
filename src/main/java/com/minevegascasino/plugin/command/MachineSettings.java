package com.minevegascasino.plugin.command;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.Payouts;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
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

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-machine settings editor reached from the admin panel: display name, payout factor,
 * per-game odds knobs (arcade rules in games.yml) and a quick odds report. Writes for name
 * and factor go through the normal command executor; rule knobs are persisted into
 * games.yml and hot-reloaded so the arcade service picks them up immediately.
 */
public final class MachineSettings implements Listener {
    private static final java.util.Map<java.util.UUID, Long> SESSIONS = new ConcurrentHashMap<>();
    private static final java.util.concurrent.atomic.AtomicLong SEQUENCE = new java.util.concurrent.atomic.AtomicLong();
    private final MineVegasCasinoPlugin plugin;

    public MachineSettings(MineVegasCasinoPlugin plugin) { this.plugin = plugin; }

    /** Editable rule knob: path in games.yml, inclusive bounds and language keys. */
    private record Knob(String path, int min, int max, String key, String promptKey) {}

    private static final List<Knob> SICBO = List.of(
        new Knob("sicbo.normal-pay", 1, 100, "admin.settings.sicbo-normal", "admin.settings.prompt.sicbo-normal"),
        new Knob("sicbo.triple-pay", 1, 1000, "admin.settings.sicbo-triple", "admin.settings.prompt.sicbo-triple"));
    private static final List<Knob> MINES = List.of(
        new Knob("mines.count", 1, 10, "admin.settings.mines-count", "admin.settings.prompt.mines-count"),
        new Knob("mines.max-reveals", 1, 24, "admin.settings.mines-reveals", "admin.settings.prompt.mines-reveals"),
        new Knob("mines.return-percent", 1, 100, "admin.settings.mines-return", "admin.settings.prompt.mines-return"));
    private static final List<Knob> PRESSDICE = List.of(
        new Knob("pressdice.rounds", 1, 10, "admin.settings.pressdice-rounds", "admin.settings.prompt.pressdice-rounds"),
        new Knob("pressdice.max-rolls", 1, 6, "admin.settings.pressdice-rolls", "admin.settings.prompt.pressdice-rolls"));
    private static final List<Knob> MEMORY = List.of(
        new Knob("memory.pairs", 4, 12, "admin.settings.memory-pairs", "admin.settings.prompt.memory-pairs"),
        new Knob("memory.max-attempts", 8, 96, "admin.settings.memory-attempts", "admin.settings.prompt.memory-attempts"));
    private static final List<Knob> VOYAGE = List.of(
        new Knob("voyage.length", 2, 16, "admin.settings.voyage-length", "admin.settings.prompt.voyage-length"),
        new Knob("voyage.max-rounds", 1, 8, "admin.settings.voyage-rounds", "admin.settings.prompt.voyage-rounds"));
    private static final List<Knob> GLOBAL = List.of(
        new Knob("single-win-percent", 0, 10000, "admin.settings.single-win", "admin.settings.prompt.single-win"),
        new Knob("multiplayer-return-percent", 0, 100, "admin.settings.multi-return", "admin.settings.prompt.multi-return"));

    private static List<Knob> knobsFor(Machine.Kind kind) {
        return switch (kind) {
            case SICBO -> SICBO;
            case MINES -> MINES;
            case PRESSDICE -> PRESSDICE;
            case MEMORY -> MEMORY;
            case VOYAGE -> VOYAGE;
            default -> List.of();
        };
    }

    private static boolean permitted(Player player) {
        return player.isOnline() && player.hasPermission(SlotCommands.ADMIN_PERMISSION)
            && player.hasPermission(SlotCommands.PANEL_PERMISSION);
    }

    private static void runCommand(MineVegasCasinoPlugin plugin, Player player, String... args) {
        var command = plugin.getCommand("slot");
        if (command != null) command.execute(player, "slot", args);
    }

    private static boolean current(Holder view) {
        return view != null && Long.valueOf(view.session).equals(SESSIONS.get(view.owner));
    }

    public static void invalidate() { SESSIONS.clear(); }

    public static void open(MineVegasCasinoPlugin plugin, Player player, Machine machine) {
        if (!permitted(player) || machine == null || plugin.machines().get(machine.name) != machine) return;
        plugin.chat().cancel(player);
        Holder holder = new Holder(player.getUniqueId(), SEQUENCE.incrementAndGet(), machine);
        SESSIONS.put(holder.owner, holder.session);
        holder.inventory = Bukkit.createInventory(holder, 54, Msg.component(Lang.text("admin.settings.title", machine.name)));
        WheelGui.fillDark(holder.inventory);

        holder.inventory.setItem(4, WheelGui.item(Material.COMMAND_BLOCK, "&e" + machine.kind.displayName(),
            List.of(Lang.text("admin.settings.overview-position", machine.worldName, machine.bx, machine.by, machine.bz),
                Lang.text("admin.settings.overview-spins", machine.totals().spins()),
                Lang.text("admin.settings.overview-rtp", String.format("%.1f", machine.actualRtp() * 100.0)))));

        holder.actions.put(49, () -> AdminPanel.open(plugin, player));
        holder.inventory.setItem(49, WheelGui.item(Material.ARROW, Lang.text("admin.settings.back"),
            List.of(Lang.text("admin.settings.back-hint"))));
        holder.actions.put(8, player::closeInventory);
        holder.inventory.setItem(8, WheelGui.item(Material.BARRIER, Lang.text("admin.settings.close"), List.of()));

        holder.actions.put(19, () -> rename(plugin, player, machine));
        holder.inventory.setItem(19, WheelGui.item(Material.NAME_TAG, Lang.text("admin.settings.rename"),
            List.of(Lang.text("admin.settings.rename-current", machine.name), Lang.text("admin.settings.rename-hint"))));

        holder.actions.put(21, () -> factor(plugin, player, machine));
        holder.inventory.setItem(21, WheelGui.item(Material.REPEATER, Lang.text("admin.settings.factor"),
            List.of(Lang.text("admin.settings.factor-current", Payouts.format(machine.payoutFactor())),
                Lang.text("admin.settings.factor-hint"))));
        holder.actions.put(23, () -> {
            runCommand(plugin, player, "管理", "倍率", machine.name, "1");
            reopen(plugin, player, machine);
        });
        holder.inventory.setItem(23, WheelGui.item(Material.MILK_BUCKET, Lang.text("admin.settings.factor-reset"),
            List.of(Lang.text("admin.settings.factor-reset-hint"))));

        List<Knob> knobs = knobsFor(machine.kind);
        if (!knobs.isEmpty()) {
            holder.inventory.setItem(28, WheelGui.item(Material.COMPARATOR, Lang.text("admin.settings.rules-title"),
                List.of(Lang.text("admin.settings.rules-hint"))));
            int slot = 29;
            for (Knob knob : knobs) {
                if (slot % 9 == 8) slot++;
                if (slot > 34) break;
                int target = slot;
                holder.actions.put(target, () -> knob(plugin, player, machine, knob));
                holder.inventory.setItem(target, WheelGui.item(Material.LEVER, Lang.text(knob.key()),
                    List.of(Lang.text("admin.settings.knob-current", knobLabel(plugin, knob)),
                        Lang.text("admin.settings.knob-hint", knob.min(), knob.max()))));
                slot++;
            }
        }
        if (machine.kind.arcade()) {
            holder.actions.put(39, () -> knob(plugin, player, machine, GLOBAL.getFirst()));
            holder.inventory.setItem(39, WheelGui.item(Material.EMERALD, Lang.text(GLOBAL.getFirst().key()),
                List.of(Lang.text("admin.settings.knob-current", knobLabel(plugin, GLOBAL.getFirst())),
                    Lang.text("admin.settings.knob-hint", GLOBAL.getFirst().min(), GLOBAL.getFirst().max()))));
            holder.actions.put(41, () -> knob(plugin, player, machine, GLOBAL.get(1)));
            holder.inventory.setItem(41, WheelGui.item(Material.EMERALD, Lang.text(GLOBAL.get(1).key()),
                List.of(Lang.text("admin.settings.knob-current", knobLabel(plugin, GLOBAL.get(1))),
                    Lang.text("admin.settings.knob-hint", GLOBAL.get(1).min(), GLOBAL.get(1).max()))));
        } else {
            holder.actions.put(40, () -> { player.closeInventory(); runCommand(plugin, player, "管理", "赔率"); });
            holder.inventory.setItem(40, WheelGui.item(Material.PAPER, Lang.text("admin.settings.odds"),
                List.of(Lang.text("admin.settings.odds-hint"))));
        }
        player.openInventory(holder.inventory);
    }

    private static void reopen(MineVegasCasinoPlugin plugin, Player player, Machine machine) {
        Machine live = plugin.machines().get(machine.name);
        if (live != null) open(plugin, player, live);
        else player.closeInventory();
    }

    private static String knobLabel(MineVegasCasinoPlugin plugin, Knob knob) {
        return String.valueOf(loadGamesYml(plugin).getInt(knob.path(), -1));
    }

    private static YamlConfiguration loadGamesYml(MineVegasCasinoPlugin plugin) {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(new File(plugin.getDataFolder(), "games.yml"));
        } catch (IOException | org.bukkit.configuration.InvalidConfigurationException ex) {
            plugin.getLogger().warning("games.yml could not be read for editing: " + ex.getMessage());
        }
        return yaml;
    }

    private static void rename(MineVegasCasinoPlugin plugin, Player player, Machine machine) {
        if (!permitted(player) || plugin.machines().get(machine.name) != machine) return;
        player.closeInventory();
        plugin.chat().ask(player, Lang.text("admin.settings.prompt.rename", machine.name), value -> {
            if (!permitted(player)) return;
            runCommand(plugin, player, "管理", "重命名", machine.name, value);
            Machine renamed = plugin.machines().get(value);
            if (renamed != null) open(plugin, player, renamed);
            else reopen(plugin, player, machine);
        });
    }

    private static void factor(MineVegasCasinoPlugin plugin, Player player, Machine machine) {
        if (!permitted(player) || plugin.machines().get(machine.name) != machine) return;
        player.closeInventory();
        plugin.chat().ask(player, Lang.text("admin.settings.prompt.factor"), value -> {
            if (!permitted(player)) return;
            runCommand(plugin, player, "管理", "倍率", machine.name, value);
            reopen(plugin, player, machine);
        });
    }

    private static void knob(MineVegasCasinoPlugin plugin, Player player, Machine machine, Knob knob) {
        if (!permitted(player) || plugin.machines().get(machine.name) != machine) return;
        player.closeInventory();
        plugin.chat().ask(player, Lang.text(knob.promptKey()), value -> {
            if (!permitted(player)) return;
            int parsed;
            try { parsed = Integer.parseInt(value.trim()); }
            catch (NumberFormatException ex) {
                plugin.msg().send(player, Lang.text("admin.settings.knob-invalid"));
                reopen(plugin, player, machine);
                return;
            }
            if (parsed < knob.min() || parsed > knob.max()) {
                plugin.msg().send(player, Lang.text("admin.settings.knob-range", knob.min(), knob.max()));
                reopen(plugin, player, machine);
                return;
            }
            YamlConfiguration yaml = loadGamesYml(plugin);
            yaml.set(knob.path(), parsed);
            try {
                yaml.save(new File(plugin.getDataFolder(), "games.yml"));
                plugin.msg().send(player, Lang.text("admin.settings.knob-saved", Lang.text(knob.key()), parsed));
                if (plugin.arcade() != null) plugin.arcade().reload();
            } catch (IOException ex) {
                plugin.getLogger().warning("games.yml could not be saved: " + ex.getMessage());
                plugin.msg().send(player, Lang.text("admin.settings.knob-save-failed"));
            }
            reopen(plugin, player, machine);
        });
    }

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
            if (!permitted(player) || !current(holder)
                || player.getOpenInventory().getTopInventory() != holder.inventory) {
                holder.queued = false;
                return;
            }
            try { action.run(); } finally { holder.queued = false; }
        }, 1L);
    }

    @EventHandler
    public void drag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) event.setCancelled(true);
    }

    static final class Holder implements InventoryHolder {
        final java.util.UUID owner;
        final long session;
        final Machine machine;
        final Map<Integer, Runnable> actions = new LinkedHashMap<>();
        Inventory inventory;
        boolean queued;
        Holder(java.util.UUID owner, long session, Machine machine) {
            this.owner = owner; this.session = session; this.machine = machine;
        }
        @Override public @NotNull Inventory getInventory() { return java.util.Objects.requireNonNull(this.inventory); }
    }
}
