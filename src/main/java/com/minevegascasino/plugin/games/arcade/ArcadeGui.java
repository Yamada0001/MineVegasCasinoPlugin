package com.minevegascasino.plugin.games.arcade;

import com.minevegascasino.plugin.config.SlotConfig.CurrencyIcon;
import com.minevegascasino.plugin.data.RankGui;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGame;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.machine.MachineView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/** Inventory rendering only; immutable views never own or advance a game. */
public final class ArcadeGui {
    private ArcadeGui() {}

    private static final ItemView FILLER = new ItemView(Material.BLACK_STAINED_GLASS_PANE, " ", List.of(),
        null, null, ItemKind.NORMAL, 0, false);

    public record Button(String action, int argument) {}

    /** Pure slot contract. Cell keys remain the engine's original REVEAL arguments. */
    record Layout(Map<Integer, Integer> cells, List<Integer> actions, List<Integer> seats,
                  List<Integer> voyage, int back) {
        Layout {
            cells = Map.copyOf(cells);
            actions = List.copyOf(actions);
            seats = List.copyOf(seats);
            voyage = List.copyOf(voyage);
            Set<Integer> occupied = new HashSet<>();
            List<Integer> slots = new ArrayList<>(cells.values());
            slots.addAll(actions);
            slots.addAll(seats);
            slots.addAll(voyage);
            slots.addAll(List.of(0, 4, 8, back));
            for (int slot : slots) {
                if (slot < 0 || slot >= 54 || !occupied.add(slot)) {
                    throw new IllegalArgumentException("Overlapping or invalid arcade slot: " + slot);
                }
            }
        }
    }

    static Layout layout(ArcadeGame.Type type, List<ArcadeGame.Cell> cells) {
        int count = cells.size();
        int expected = switch (type) {
            case MINES -> 25;
            case SCRATCH -> 9;
            case SICBO -> 3;
            case PRESSDICE -> 1;
            case MEMORY -> count;
            case VOYAGE -> 0;
        };
        if (count != expected || type == ArcadeGame.Type.MEMORY && (count < 8 || count > 24 || count % 2 != 0)) {
            throw new IllegalArgumentException("Unexpected arcade board size: " + type + "/" + count);
        }
        Map<Integer, Integer> slots = cellSlots(type, cells);
        boolean mines = type == ArcadeGame.Type.MINES;
        return new Layout(slots, mines ? List.of(18, 27, 36) : List.of(46, 48, 50), List.of(1, 2, 6, 7),
            type == ArcadeGame.Type.VOYAGE ? List.of(20, 24, 29, 33) : List.of(), mines ? 45 : 49);
    }

    private static Map<Integer, Integer> cellSlots(ArcadeGame.Type type, List<ArcadeGame.Cell> cells) {
        int count = cells.size();
        int columns = count <= 16 ? 4 : 6;
        int rows = (count + columns - 1) / columns;
        Map<Integer, Integer> slots = new LinkedHashMap<>();
        for (ArcadeGame.Cell cell : cells) {
            int index = cell.index();
            if (index < 0 || index >= count || slots.containsKey(index)) {
                throw new IllegalArgumentException("Invalid arcade cell index: " + index);
            }
            int slot = switch (type) {
                case MINES -> 11 + index / 5 * 9 + index % 5;
                case SCRATCH -> 21 + index / 3 * 9 + index % 3;
                case SICBO -> 21 + index;
                case PRESSDICE -> 22;
                case MEMORY -> {
                    int row = index / columns;
                    int rowSize = Math.min(columns, count - row * columns);
                    yield ((rows <= 2 ? 2 : 1) + row) * 9 + (9 - rowSize) / 2 + index % columns;
                }
                case VOYAGE -> throw new IllegalArgumentException("Voyage has no reveal cells");
            };
            slots.put(index, slot);
        }
        return slots;
    }

    enum ItemKind { NORMAL, CURRENCY, BET }

    /** Native item recipe used by both the renderer and serverless GUI contract checks. */
    record ItemView(Material material, String name, List<String> lore, String modelId,
                    Button button, ItemKind kind, int amount, boolean selected) {
        ItemView { lore = List.copyOf(lore); }
    }

    public static final class Holder implements InventoryHolder, MachineView {
        private final ArcadeService.View view;
        private final double balance;
        private final Map<Integer, ItemView> items = new LinkedHashMap<>();
        private Inventory inventory;

        Holder(ArcadeService.View view, double balance) { this.view = view; this.balance = balance; }
        public ArcadeService.View view() { return this.view; }
        public double balance() { return this.balance; }
        @Override public MachineRef machineRef() { return this.view.ref(); }
        @Override public @NotNull Inventory getInventory() { return Objects.requireNonNull(this.inventory, "Inventory not bound"); }
        public Button button(int slot) {
            ItemView item = this.items.get(slot);
            return item == null ? null : item.button();
        }
        Map<Integer, ItemView> items() { return Map.copyOf(this.items); }
        int size() { return this.view.round() == null ? 27 : 54; }

        private void put(int slot, ItemView item) {
            if (slot < 0 || slot >= size() || this.items.putIfAbsent(slot, item) != null) {
                throw new IllegalArgumentException("Duplicate or invalid rendered slot: " + slot);
            }
        }

        void item(int slot, Material material, String name, List<String> lore, String modelId) {
            put(slot, new ItemView(material, name, lore, modelId, null, ItemKind.NORMAL, 0, false));
        }

        void button(int slot, Material material, String name, String action, int argument, List<String> lore) {
            button(slot, material, name, action, argument, lore, ArcadeIcons.buttonId(this.view.type(), action, argument));
        }

        void button(int slot, Material material, String name, String action, int argument, List<String> lore, String modelId) {
            put(slot, new ItemView(material, name, lore, modelId, new Button(action, argument), ItemKind.NORMAL, 0, false));
        }

        void currency(int slot, String name, String action, int argument, List<String> lore, boolean tier) {
            CurrencyIcon icon = this.view.betIcons().getOrDefault(tier ? argument : this.view.bet(), this.view.currencyIcon());
            put(slot, new ItemView(icon.material(), name, lore, icon.modelId(), new Button(action, argument),
                tier ? ItemKind.BET : ItemKind.CURRENCY, argument, tier && argument == this.view.bet()));
        }

        void option(int slot, CurrencyIcon icon, String name, String action, int argument, List<String> lore, boolean selected) {
            put(slot, new ItemView(icon.material(), name, lore, icon.modelId(), new Button(action, argument), ItemKind.CURRENCY, 0, selected));
        }
    }

    static boolean viewing(Player player, UUID tableId) {
        return player.getOpenInventory().getTopInventory().getHolder() instanceof Holder holder
            && holder.view().tableId().equals(tableId);
    }

    public static void open(Player player, ArcadeService.View view, boolean onlyIfViewing, double balance, List<String> rankLore) {
        if (onlyIfViewing && !viewing(player, view.tableId())) return;
        Holder holder = compose(view, player.getUniqueId(), balance, rankLore);
        holder.inventory = Bukkit.createInventory(holder, holder.size(), Msg.component(text("title", view.ref().machine().name)));
        ItemStack filler = WheelGui.item(FILLER.material(), FILLER.name(), FILLER.lore());
        for (var entry : holder.items.entrySet()) {
            ItemView item = entry.getValue();
            if (item == FILLER) {
                holder.inventory.setItem(entry.getKey(), filler);
                continue;
            }
            ItemStack stack = switch (item.kind()) {
                case BET, CURRENCY -> {
                    CurrencyIcon icon = new CurrencyIcon(item.material(), item.modelId());
                    yield item.kind() == ItemKind.BET
                        ? WheelGui.betButton(icon, item.selected(), item.amount(), item.lore())
                        : WheelGui.currencyItem(icon, item.name(), item.lore());
                }
                case NORMAL -> ArcadeIcons.apply(WheelGui.item(item.material(), item.name(), item.lore()), item.modelId(),
                    view.config().visuals().guiIcons());
            };
            if (item.selected() && item.kind() == ItemKind.CURRENCY) {
                var meta = stack.getItemMeta();
                if (meta != null) {
                    meta.setEnchantmentGlintOverride(true);
                    stack.setItemMeta(meta);
                }
            }
            holder.inventory.setItem(entry.getKey(), stack);
        }
        player.openInventory(holder.inventory);
    }

    static Holder compose(ArcadeService.View view, UUID viewer, double balance) {
        return compose(view, viewer, balance, List.of());
    }

    static Holder compose(ArcadeService.View view, UUID viewer, double balance, List<String> rankLore) {
        Holder holder = new Holder(view, balance);
        holder.item(0, Material.BOOK, Lang.text("game.common.how-to"), rules(holder, viewer), null);
        holder.button(8, Material.BARRIER, text("close"), "close", 0, List.of());
        if (view.round() == null) {
            menu(holder, viewer);
            if (!rankLore.isEmpty()) {
                holder.button(RankGui.ENTRY_SLOT, Material.GOLD_BLOCK, Lang.text("game.rank.entry-name"), "rank", 0, rankLore, null);
            }
        } else round(holder);
        for (int slot = 0; slot < holder.size(); slot++) {
            holder.items.putIfAbsent(slot, FILLER);
        }
        return holder;
    }

    private static String text(String suffix, Object... values) { return Lang.text("game.arcade." + suffix, values); }

    private static List<String> stake(Holder holder) {
        return List.of(text("bet", holder.view.bet()), text("balance", WheelGui.fmt(holder.balance())));
    }

    private static List<String> rules(Holder holder, java.util.UUID viewer) {
        ArcadeService.View view = holder.view;
        List<String> lines = new ArrayList<>(stake(holder));
        lines.add(text(view.round() != null || !view.seats().isEmpty() ? "bet-locked" : "stake-open"));
        for (int line = 1; line <= 5; line++) lines.add(Lang.text("game." + view.type().name().toLowerCase(Locale.ROOT) + ".rules." + line));
        var rules = view.config().rules();
        switch (view.type()) {
            case SICBO -> lines.add(text("setting.sicbo", rules.sicboNormalPay(), rules.sicboTriplePay()));
            case MINES -> lines.add(text("setting.mines", rules.minesCount(), rules.minesMaxReveals(), rules.minesReturnPercent()));
            case SCRATCH -> lines.add(text("setting.scratch"));
            case PRESSDICE -> lines.add(text("setting.pressdice", rules.pressDiceRounds(), rules.pressDiceMaxRolls()));
            case MEMORY -> lines.add(text("setting.memory", rules.memoryPairs(), rules.memoryAttemptLimit()));
            case VOYAGE -> lines.add(text("setting.voyage", rules.voyageLength(), rules.voyageRounds()));
        }
        lines.add(text("payout-factor", view.ref().machine().payoutFactor(viewer)));
        if (view.type().competitive()) {
            lines.add(text("solo-payout", view.config().singleWinPercent()));
            lines.add(text("multi-payout", view.config().multiplayerReturnPercent()));
        }
        return lines;
    }

    private static void menu(Holder holder, UUID viewer) {
        ArcadeService.View view = holder.view;
        String modeInfo = text(view.type().competitive() ? "computer-info" : "solo-info");
        String balanceLine = text("balance", WheelGui.fmt(holder.balance()));
        List<String> info = new ArrayList<>();
        info.add(text("bet", view.bet()));
        info.add(balanceLine);
        info.add(text(view.seats().isEmpty() ? "stake-open" : "bet-locked"));
        info.add(modeInfo);
        if (view.host() != null) view.seats().stream().filter(seat -> seat.id().equals(view.host()))
            .findFirst().ifPresent(seat -> info.add(text("host", seat.name())));
        holder.item(4, Material.SUNFLOWER, view.ref().machine().kind.displayName(), info, null);
        if (view.seats().isEmpty()) {
            List<String> balance = List.of(balanceLine);
            int count = Math.min(8, view.tiers().size());
            int start = WheelGui.betStart(count);
            for (int i = 0; i < count; i++) {
                int amount = view.tiers().get(i);
                holder.currency(start + i, text("bet", amount), "bet", amount, balance, true);
            }
        } else {
            holder.currency(13, text("locked-stake", view.bet()), "bet", view.bet(), List.of(text("bet-locked")), false);
        }
        if (view.type() == ArcadeGame.Type.SICBO) {
            for (int choice = 0; choice < 3; choice++) {
                boolean selected = choice == view.selection();
                String name = (selected ? text("selected-prefix") : "") + text("sicbo-choice." + choice);
                holder.option(18 + choice, view.sicboIcons().get(choice), name, "select", choice,
                    List.of(text(selected ? "choice-selected" : "choice-select")), selected);
            }
        }
        List<String> confirmation = new ArrayList<>(stake(holder));
        if (view.type() == ArcadeGame.Type.SICBO) {
            confirmation.add(text(view.selection() < 0 ? "sicbo-pick" : "sicbo-choice." + view.selection()));
        }
        if (view.seats().isEmpty()) {
            confirmation.add(modeInfo);
            confirmation.add(text("confirm-stake"));
            if (holder.balance() < view.bet()) confirmation.add(text("insufficient", view.bet()));
            holder.currency(22, text(view.type().competitive() ? "open-computer" : "open-solo"), "solo", view.bet(), confirmation, false);
            if (view.type().competitive()) holder.button(24, Material.PLAYER_HEAD, text("open-multi"), "join", 0,
                List.of(text("bet", view.bet()), text("need-players")), null);
            return;
        }
        List<Integer> seats = List.of(10, 12, 14, 16);
        for (int index = 0; index < view.seats().size() && index < seats.size(); index++) {
            ArcadePayments.Seat seat = view.seats().get(index);
            boolean ready = view.ready().contains(seat.id());
            List<String> detail = new ArrayList<>(List.of(text(ready ? "status.ready" : "status.not-ready"), text("bet", view.bet())));
            if (seat.id().equals(view.host())) detail.add(text("host", seat.name()));
            holder.item(seats.get(index), ready ? Material.LIME_CONCRETE : Material.YELLOW_CONCRETE,
                text("seat", index + 1, seat.name()), detail, null);
        }
        confirmation.add(text("bet-locked"));
        if (view.seats().stream().anyMatch(seat -> seat.id().equals(viewer))) {
            boolean ready = view.ready().contains(viewer);
            holder.button(20, ready ? Material.YELLOW_DYE : Material.LIME_CONCRETE, text(ready ? "unready" : "ready"), "ready", 0,
                confirmation, null);
            holder.button(24, Material.OAK_DOOR, text("leave"), "leave", 0, List.of(text("leave-hint")));
            if (viewer.equals(view.host())) {
                boolean canStart = view.seats().size() >= 2 && view.ready().containsAll(view.seats().stream().map(ArcadePayments.Seat::id).toList());
                holder.button(22, canStart ? Material.EMERALD_BLOCK : Material.CLOCK, text(canStart ? "start" : "start-wait"), "multi", 0,
                    List.of(text("bet", view.bet()), text(canStart ? "confirm-stake" : "all-ready")), null);
            }
        } else {
            holder.button(22, view.seats().size() < 4 ? Material.PLAYER_HEAD : Material.GRAY_DYE,
                text(view.seats().size() < 4 ? "open-multi" : "full"), "join", 0, confirmation, null);
        }
        holder.item(26, Material.CLOCK, text("status.preparing"), List.of(text("need-players"), text("bet-locked")), null);
    }

    private static void round(Holder holder) {
        ArcadeService.RoundView round = holder.view.round();
        ArcadeGame.Snapshot snapshot = round.snapshot();
        Layout layout = layout(holder.view.type(), snapshot.cells());
        String state = snapshot.over() ? "result" : round.funding() ? "funding" : !holder.view.participant() ? "spectating"
            : snapshot.actions().isEmpty() ? "waiting-turn" : "your-turn";
        List<String> lore = new ArrayList<>(stake(holder));
        lore.add(text("status." + state));
        lore.add(text("round", snapshot.round()));
        lore.add(text("turn", snapshot.currentSeat() >= 0 && snapshot.currentSeat() < round.names().size()
            ? round.names().get(snapshot.currentSeat()) : text("simultaneous", snapshot.pendingSeats().size())));
        for (String key : List.of("selection", "sum", "safe", "revealed", "turnScore", "rolls", "lastDie", "attempts", "pairsFound")) {
            Long value = snapshot.numbers().get(key);
            if (value != null && value >= 0) lore.add(key.equals("selection") ? text("sicbo-choice." + value) : text("detail." + key, value));
        }
        if (snapshot.over()) lore.add(text("result", round.result()));
        else if (!round.result().isBlank()) lore.add(round.result());
        holder.item(4, Material.SUNFLOWER, text("status." + state) + " " + holder.view.ref().machine().kind.displayName(), lore, null);
        for (ArcadeGame.Cell cell : snapshot.cells()) {
            Material material = cell.matched() ? Material.LIME_STAINED_GLASS_PANE : cellMaterial(cell);
            String label = cell.revealed() || cell.matched() ? symbolLabel(cell.symbol()) : text("hidden");
            List<String> detail = List.of(text("cell", cell.index() + 1));
            String model = ArcadeIcons.cellId(holder.view.type(), cell);
            if (!round.funding() && !snapshot.over() && snapshot.actions().contains(ArcadeGame.Action.REVEAL) && !cell.revealed() && !cell.matched()) {
                holder.button(layout.cells().get(cell.index()), material, label, "reveal", cell.index(), detail, model);
            } else holder.item(layout.cells().get(cell.index()), material, label, detail, model);
        }
        for (int index = 0; index < round.names().size() && index < layout.seats().size(); index++) {
            int score = index < snapshot.scores().size() ? snapshot.scores().get(index) : 0;
            List<String> detail = new ArrayList<>(List.of(text("score", score)));
            boolean acting = !round.funding() && !snapshot.over() && (index == snapshot.currentSeat() || snapshot.pendingSeats().contains(index));
            detail.add(text("status." + (snapshot.over() ? "result" : round.funding() ? "funding" : acting ? "acting" : "waiting-turn")));
            if (snapshot.over() && index < round.payouts().size()) detail.add(text("paid", round.payouts().get(index)));
            holder.item(layout.seats().get(index), round.funding() ? Material.CLOCK : acting ? Material.GOLD_BLOCK : Material.PLAYER_HEAD,
                text("seat", index + 1, round.names().get(index)), detail, null);
        }
        if (holder.view.type() == ArcadeGame.Type.VOYAGE) voyage(holder, layout);
        if (snapshot.over()) {
            holder.button(layout.back(), Material.ARROW, text("back"), "back", 0, List.of(text("result", round.result())));
        } else {
            holder.item(layout.back(), round.funding() ? Material.CLOCK : holder.view.participant() ? Material.LIME_DYE : Material.SPYGLASS,
                text("status." + state), List.of(text(round.funding() ? "funding-hint" : "round-hint")), null);
            if (!round.funding()) {
                int index = 0;
                for (ArcadeGame.Action action : ArcadeGame.Action.values()) {
                    if (!snapshot.actions().contains(action) || action == ArcadeGame.Action.REVEAL) continue;
                    String key = action.name().toLowerCase(Locale.ROOT).replace('_', '-');
                    holder.button(layout.actions().get(index++), actionMaterial(action), text("action." + key), key, 0,
                        List.of(text("bet", holder.view.bet()), text("action-hint." + key)));
                }
            }
        }
    }

    private static void voyage(Holder holder, Layout layout) {
        var round = holder.view.round();
        var snapshot = round.snapshot();
        for (int seat = 0; seat < round.names().size() && seat < layout.voyage().size(); seat++) {
            String prefix = "seat" + seat;
            boolean reached = snapshot.numbers().getOrDefault(prefix + "Reached", 0L) == 1;
            boolean active = snapshot.numbers().getOrDefault(prefix + "Active", 0L) == 1;
            String state = round.funding() ? "funding" : reached ? "arrived" : !active ? "docked"
                : snapshot.pendingSeats().contains(seat) ? "choosing" : "submitted";
            List<String> detail = List.of(text("status." + state),
                text("voyage-progress", snapshot.numbers().getOrDefault(prefix + "Progress", 0L), snapshot.numbers().getOrDefault("length", 0L)),
                text("voyage-seat", round.names().get(seat), snapshot.numbers().getOrDefault(prefix + "Progress", 0L),
                    snapshot.numbers().getOrDefault(prefix + "Treasure", 0L), snapshot.numbers().getOrDefault(prefix + "Locked", 0L)));
            holder.item(layout.voyage().get(seat), reached ? Material.EMERALD_BLOCK : active ? Material.OAK_BOAT : Material.CHEST,
                round.names().get(seat), detail, null);
        }
    }

    private static Material actionMaterial(ArcadeGame.Action action) {
        return switch (action) {
            case ROLL -> Material.QUARTZ;
            case BANK -> Material.CHEST;
            case CASH_OUT -> Material.EMERALD_BLOCK;
            case SAFE -> Material.LIME_CONCRETE;
            case RISK -> Material.ORANGE_CONCRETE;
            case DOCK -> Material.OAK_BOAT;
            case REVEAL -> Material.PAPER;
        };
    }

    private static String symbolLabel(String symbol) {
        if (symbol.matches("[1-6]")) return text("symbol.die", symbol);
        if (symbol.equals("MINE")) return text("symbol.mine");
        if (symbol.equals("SAFE")) return text("symbol.safe");
        for (String prefix : List.of("PAIR_", "PRIZE_", "FILLER_")) {
            if (symbol.startsWith(prefix)) {
                return text("symbol." + prefix.substring(0, prefix.length() - 1).toLowerCase(Locale.ROOT), symbol.substring(prefix.length()));
            }
        }
        return text("hidden");
    }

    private static Material cellMaterial(ArcadeGame.Cell cell) {
        if (!cell.revealed()) return Material.WHITE_STAINED_GLASS_PANE;
        String symbol = cell.symbol();
        if (symbol.equals("MINE")) return Material.TNT;
        if (symbol.equals("SAFE")) return Material.EMERALD;
        if (symbol.matches("[1-6]")) return Material.QUARTZ;
        if (symbol.matches("PAIR_([0-9]|1[01])")) {
            List<Material> colors = List.of(Material.RED_WOOL, Material.ORANGE_WOOL, Material.YELLOW_WOOL, Material.LIME_WOOL,
                Material.LIGHT_BLUE_WOOL, Material.BLUE_WOOL, Material.PURPLE_WOOL, Material.PINK_WOOL,
                Material.WHITE_WOOL, Material.LIGHT_GRAY_WOOL, Material.CYAN_WOOL, Material.BROWN_WOOL);
            return colors.get(Math.floorMod(Integer.parseInt(symbol.substring(5)), colors.size()));
        }
        if (symbol.startsWith("PRIZE_")) return Material.GOLD_INGOT;
        return Material.GOLD_NUGGET;
    }
}
