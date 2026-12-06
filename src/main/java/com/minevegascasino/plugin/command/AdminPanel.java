package com.minevegascasino.plugin.command;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.Payouts;
import com.minevegascasino.plugin.shop.ShopEdit;
import com.minevegascasino.plugin.util.Sched;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;

/** All actions use the player's normal command executor, never the console. */
public final class AdminPanel implements Listener {
    private static final Map<UUID, Long> SESSIONS = new ConcurrentHashMap<>();
    private static final AtomicLong SEQUENCE = new AtomicLong();
    private final MineVegasCasinoPlugin plugin;
    public AdminPanel(MineVegasCasinoPlugin plugin) { this.plugin = plugin; }

    public static boolean permitted(Player player) {
        return player.isOnline() && player.hasPermission(SlotCommands.ADMIN_PERMISSION)
            && player.hasPermission(SlotCommands.PANEL_PERMISSION);
    }

    private static boolean allowed(MineVegasCasinoPlugin plugin, Player player) {
        if (permitted(player)) return true;
        plugin.msg().send(player, Lang.text("admin.panel.denied"));
        return false;
    }

    public static void invalidate() { SESSIONS.clear(); }

    private static View page(MineVegasCasinoPlugin plugin, Player player, String title) {
        plugin.chat().cancel(player);
        var view = new View(player.getUniqueId(), SEQUENCE.incrementAndGet());
        SESSIONS.put(view.owner, view.session);
        view.inventory = Bukkit.createInventory(view, 54, Msg.component(title));
        WheelGui.fillDark(view.inventory);
        button(view, 49, Material.ARROW, "back", () -> open(plugin, player));
        button(view, 8, Material.BARRIER, "close", player::closeInventory);
        return view;
    }

    private static void button(View view, int slot, Material icon, String key, Runnable action) {
        view.inventory.setItem(slot, WheelGui.item(icon, Lang.text("admin.panel." + key),
            List.of(Lang.text("admin.panel." + key + "-hint"))));
        view.actions.put(slot, action);
    }

    public static void open(MineVegasCasinoPlugin plugin, Player player) {
        if (!allowed(plugin, player)) return;
        View view = page(plugin, player, Lang.text("admin.panel.title"));
        button(view, 10, Material.ANVIL, "create", () -> create(plugin, player));
        button(view, 11, Material.CHEST, "list", () -> machines(plugin, player, "list", 0, machine -> {
            run(plugin, player, "管理", "列表"); open(plugin, player);
        }));
        button(view, 12, Material.LAVA_BUCKET, "remove", () -> machines(plugin, player, "remove", 0, machine ->
            confirm(plugin, player, Lang.text("admin.panel.remove-target", machine.name), () -> {
                if (valid(plugin, machine)) run(plugin, player, "管理", "删除", machine.name);
                open(plugin, player);
            })));
        button(view, 13, Material.REPEATER, "factor", () -> machines(plugin, player, "factor", 0, machine -> factor(plugin, player, machine)));
        button(view, 14, Material.PAPER, "odds", () -> report(plugin, player, "赔率"));
        button(view, 15, Material.ARMOR_STAND, "entities", () -> entities(plugin, player));
        button(view, 16, Material.CLOCK, "doctor", () -> report(plugin, player, "体检"));
        button(view, 28, Material.REDSTONE, "debug", () -> debug(plugin, player));
        button(view, 29, Material.SPYGLASS, "reload", () -> confirm(plugin, player, Lang.text("admin.panel.reload-hint"), () -> {
            player.closeInventory(); run(plugin, player, "管理", "重载");
        }));
        button(view, 30, Material.EMERALD, "shop", () -> ShopEdit.openList(plugin, player));
        button(view, 31, Material.PLAYER_HEAD, "points-query", () -> player(plugin, player, "points-query", name -> {
            player.closeInventory(); run(plugin, player, "积分", "查询", name);
        }));
        button(view, 32, Material.GOLD_INGOT, "points-give", () -> points(plugin, player, "发放"));
        button(view, 33, Material.IRON_INGOT, "points-take", () -> points(plugin, player, "扣除"));
        button(view, 34, Material.COMPARATOR, "points-set", () -> points(plugin, player, "设置"));
        button(view, 40, Material.BOOK, "help", () -> { player.closeInventory(); run(plugin, player, "管理", "帮助"); });
        button(view, 41, Material.WRITABLE_BOOK, "stats", () -> { player.closeInventory(); run(plugin, player, "总账"); });
        // New settings hub: pick a machine, then edit its name, factor and per-game odds knobs.
        button(view, 22, Material.ANVIL, "settings", () -> machines(plugin, player, "settings", 0, machine ->
            MachineSettings.open(plugin, player, machine)));
        // Per-player payout factors for one machine, with search and sync-to-all.
        button(view, 24, Material.GOLDEN_APPLE, "factors", () -> PlayerFactors.openMachines(plugin, player, 0));
        view.inventory.setItem(4, WheelGui.item(Material.COMMAND_BLOCK, Lang.text("admin.panel.title"),
            List.of(Lang.text("admin.panel.overview"), Lang.text("admin.panel.safety"))));
        view.actions.remove(49);
        view.inventory.setItem(49, WheelGui.item(Material.BARRIER, Lang.text("admin.panel.close"), List.of()));
        view.actions.put(49, player::closeInventory);
        player.openInventory(view.inventory);
    }

    private static boolean valid(MineVegasCasinoPlugin plugin, Machine machine) { return plugin.machines().get(machine.name) == machine; }

    private static void machines(MineVegasCasinoPlugin plugin, Player player, String operation, int requestedPage, Consumer<Machine> action) {
        if (!allowed(plugin, player)) return;
        List<Machine> machines = plugin.machines().all().stream().sorted(java.util.Comparator.comparing(machine -> machine.name)).toList();
        int maxPage = machines.isEmpty() ? 0 : (machines.size() - 1) / 28;
        int page = Math.clamp(requestedPage, 0, maxPage);
        View view = page(plugin, player, Lang.text("admin.panel.choose-machine", page + 1, maxPage + 1));
        for (int index = page * 28; index < Math.min(machines.size(), (page + 1) * 28); index++) {
            Machine machine = machines.get(index);
            int local = index % 28;
            int slot = 10 + local / 7 * 9 + local % 7;
            view.inventory.setItem(slot, WheelGui.item(Material.ENDER_CHEST, "&e" + machine.name,
                List.of(Lang.text("admin.panel.machine-info", machine.kind.displayName(), Payouts.format(machine.payoutFactor())),
                    Lang.text("admin.panel." + operation + "-hint"))));
            view.actions.put(slot, () -> {
                if (valid(plugin, machine)) action.accept(machine);
                else plugin.msg().send(player, Lang.text("admin.panel.changed"));
            });
        }
        if (machines.isEmpty()) view.inventory.setItem(22, WheelGui.item(Material.OAK_SIGN, Lang.text("admin.panel.no-machines"), List.of(Lang.text("admin.panel.create-hint"))));
        if (page > 0) button(view, 45, Material.ARROW, "previous", () -> machines(plugin, player, operation, page - 1, action));
        if (page < maxPage) button(view, 53, Material.ARROW, "next", () -> machines(plugin, player, operation, page + 1, action));
        player.openInventory(view.inventory);
    }

    private static void create(MineVegasCasinoPlugin plugin, Player player) {
        if (!allowed(plugin, player)) return;
        View view = page(plugin, player, Lang.text("admin.panel.create"));
        Material[] icons = {Material.LEVER, Material.SUNFLOWER, Material.FEATHER, Material.SLIME_BALL, Material.TARGET, Material.PAPER, Material.BOOK,
            Material.BONE, Material.TNT, Material.GOLD_NUGGET, Material.FIRE_CHARGE, Material.ITEM_FRAME, Material.COMPASS};
        var types = SlotCommands.GameType.values();
        for (int index = 0; index < types.length; index++) {
            String type = types[index].spellings().getFirst();
            int slot = 19 + index / 7 * 9 + index % 7;
            String display = Lang.text("machine.kind." + types[index].name().toLowerCase(java.util.Locale.ROOT));
            view.inventory.setItem(slot, WheelGui.item(icons[index], "&e" + display, List.of(Lang.text("admin.panel.create-hint"))));
            view.actions.put(slot, () -> ask(plugin, player, view, "name", name -> {
                run(plugin, player, "管理", "创建", name, type); open(plugin, player);
            }));
        }
        player.openInventory(view.inventory);
    }

    private static void factor(MineVegasCasinoPlugin plugin, Player player, Machine machine) {
        if (!allowed(plugin, player) || !valid(plugin, machine)) return;
        View view = page(plugin, player, Lang.text("admin.factor.current", machine.name, Payouts.format(machine.payoutFactor())));
        button(view, 20, Material.WRITABLE_BOOK, "factor", () -> ask(plugin, player, view, "factor", value -> {
            if (valid(plugin, machine)) run(plugin, player, "管理", "倍率", machine.name, value);
            factor(plugin, player, machine);
        }));
        button(view, 24, Material.MILK_BUCKET, "factor-reset", () -> {
            if (valid(plugin, machine)) run(plugin, player, "管理", "倍率", machine.name, "1");
            factor(plugin, player, machine);
        });
        player.openInventory(view.inventory);
    }

    private static void entities(MineVegasCasinoPlugin plugin, Player player) {
        if (!allowed(plugin, player)) return;
        View view = page(plugin, player, Lang.text("admin.panel.entities"));
        button(view, 20, Material.SPYGLASS, "inspect", () -> report(plugin, player, "实体"));
        button(view, 24, Material.BUCKET, "cleanup", () -> confirm(plugin, player, Lang.text("admin.panel.cleanup-hint"), () -> {
            player.closeInventory(); run(plugin, player, "管理", "实体", "清理");
        }));
        player.openInventory(view.inventory);
    }

    private static void debug(MineVegasCasinoPlugin plugin, Player player) {
        if (!allowed(plugin, player)) return;
        View view = page(plugin, player, Lang.text("admin.panel.debug"));
        button(view, 19, Material.BOOK, "debug-list", () -> { player.closeInventory(); run(plugin, player, "管理", "调试", "列表"); });
        button(view, 21, Material.REDSTONE_TORCH, "debug-add", () -> player(plugin, player, "debug-add", name ->
            machines(plugin, player, "debug-add", 0, machine -> {
                View input = page(plugin, player, Lang.text("admin.panel.debug-add"));
                ask(plugin, player, input, "debug-target", target -> {
                    if (valid(plugin, machine)) run(plugin, player, "管理", "调试", name, machine.name, target);
                    open(plugin, player);
                });
            })));
        button(view, 23, Material.BARRIER, "debug-remove", () -> player(plugin, player, "debug-remove", name -> {
            run(plugin, player, "管理", "调试", "取消", name); open(plugin, player);
        }));
        button(view, 25, Material.LAVA_BUCKET, "debug-clear", () -> confirm(plugin, player, Lang.text("admin.panel.debug-clear-hint"), () -> {
            run(plugin, player, "管理", "调试", "清空"); open(plugin, player);
        }));
        player.openInventory(view.inventory);
    }

    private static void points(MineVegasCasinoPlugin plugin, Player player, String operation) {
        player(plugin, player, "points-query", name -> {
            View view = page(plugin, player, Lang.text("admin.panel.points-amount"));
            ask(plugin, player, view, "amount", amount -> confirm(plugin, player, Lang.text("admin.panel.points-confirm", operation, name, amount), () -> {
                run(plugin, player, "积分", operation, name, amount); open(plugin, player);
            }));
        });
    }

    private static void player(MineVegasCasinoPlugin plugin, Player player, String operation, Consumer<String> action) {
        player(plugin, player, operation, 0, action);
    }

    private static void player(MineVegasCasinoPlugin plugin, Player player, String operation, int requestedPage, Consumer<String> action) {
        if (!allowed(plugin, player)) return;
        List<? extends Player> online = Bukkit.getOnlinePlayers().stream().sorted(java.util.Comparator.comparing(Player::getName)).toList();
        int maximum = online.isEmpty() ? 0 : (online.size() - 1) / 28;
        int page = Math.clamp(requestedPage, 0, maximum);
        View view = page(plugin, player, Lang.text("admin.panel.choose-player"));
        for (int index = page * 28; index < Math.min(online.size(), (page + 1) * 28); index++) {
            String name = online.get(index).getName();
            int local = index % 28;
            int slot = 10 + local / 7 * 9 + local % 7;
            view.inventory.setItem(slot, WheelGui.item(Material.PLAYER_HEAD, "&e" + name, List.of(Lang.text("admin.panel." + operation + "-hint"))));
            view.actions.put(slot, () -> action.accept(name));
        }
        button(view, 45, Material.NAME_TAG, "manual-player", () -> ask(plugin, player, view, "player", action));
        if (page > 0) button(view, 48, Material.ARROW, "previous", () -> player(plugin, player, operation, page - 1, action));
        if (page < maximum) button(view, 53, Material.ARROW, "next", () -> player(plugin, player, operation, page + 1, action));
        player.openInventory(view.inventory);
    }

    private static void confirm(MineVegasCasinoPlugin plugin, Player player, String summary, Runnable action) {
        if (!allowed(plugin, player)) return;
        View view = page(plugin, player, Lang.text("admin.panel.confirm-title"));
        view.inventory.setItem(4, WheelGui.item(Material.PAPER, summary, List.of(Lang.text("admin.panel.safety"))));
        button(view, 20, Material.LIME_CONCRETE, "confirm", action);
        button(view, 24, Material.RED_CONCRETE, "cancel", () -> open(plugin, player));
        player.openInventory(view.inventory);
    }

    private static void ask(MineVegasCasinoPlugin plugin, Player player, View view, String prompt, Consumer<String> action) {
        if (!allowed(plugin, player) || !view.current()) return;
        player.closeInventory();
        plugin.chat().ask(player, Lang.text("admin.panel.prompt." + prompt), value -> {
            if (!allowed(plugin, player) || !view.current()) return;
            if (value.length() > 64 || value.codePoints().anyMatch(Character::isISOControl)) {
                plugin.msg().send(player, Lang.text("admin.panel.invalid-input")); return;
            }
            action.accept(value);
        });
    }

    private static void report(MineVegasCasinoPlugin plugin, Player player, String command) {
        player.closeInventory(); run(plugin, player, "管理", command);
    }

    private static void run(MineVegasCasinoPlugin plugin, Player player, String... args) {
        if (!allowed(plugin, player)) return;
        var command = plugin.getCommand("slot");
        if (command != null) command.execute(player, "slot", args);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof View view)) return;
        boolean cancelled = event.isCancelled();
        event.setCancelled(true);
        if (cancelled || !(event.getWhoClicked() instanceof Player player) || !view.owner.equals(player.getUniqueId())
            || event.getClickedInventory() != view.inventory || event.getClick() != ClickType.LEFT || view.queued
            || !allowed(this.plugin, player) || !view.current()) return;
        Runnable action = view.actions.get(event.getRawSlot());
        if (action == null) return;
        view.queued = true;
        Sched.playerLater(this.plugin, player, () -> {
            if (!allowed(this.plugin, player) || !view.current() || player.getOpenInventory().getTopInventory() != view.inventory) return;
            // Consume this view's click before running callbacks; a new page has a new token.
            action.run();
            view.queued = false;
        }, 1L);
    }

    @EventHandler public void drag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof View) event.setCancelled(true);
    }
    @EventHandler public void quit(PlayerQuitEvent event) { SESSIONS.remove(event.getPlayer().getUniqueId()); }

    private static final class View implements InventoryHolder {
        final UUID owner;
        final long session;
        final Map<Integer, Runnable> actions = new HashMap<>();
        Inventory inventory;
        boolean queued;
        View(UUID owner, long session) { this.owner = owner; this.session = session; }
        boolean current() { return Long.valueOf(this.session).equals(SESSIONS.get(this.owner)); }
        @Override public @NotNull Inventory getInventory() { return java.util.Objects.requireNonNull(this.inventory); }
    }
}
