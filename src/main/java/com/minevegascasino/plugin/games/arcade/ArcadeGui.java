package com.minevegascasino.plugin.games.arcade;

import com.minevegascasino.plugin.games.arcade.core.ArcadeGame;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.machine.MachineView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** Inventory rendering only; immutable views never own or advance a game. */
public final class ArcadeGui {
    private ArcadeGui() {}

    public record Button(String action, int argument) {}

    public static final class Holder implements InventoryHolder, MachineView {
        private final ArcadeService.View view;
        private final Map<Integer, Button> buttons = new LinkedHashMap<>();
        private Inventory inventory;

        Holder(ArcadeService.View view) { this.view = view; }
        public ArcadeService.View view() { return this.view; }
        @Override public MachineRef machineRef() { return this.view.ref(); }
        @Override public Inventory getInventory() { return this.inventory; }
        public Button button(int slot) { return this.buttons.get(slot); }

        void item(int slot, Material material, String name, List<String> lore, String modelId) {
            this.inventory.setItem(slot, ArcadeIcons.apply(WheelGui.item(material, name, lore), modelId,
                this.view.config().visuals().guiIcons()));
        }

        void button(int slot, Material material, String name, String action, int argument, List<String> lore) {
            button(slot, material, name, action, argument, lore, ArcadeIcons.buttonId(this.view.type(), action, argument));
        }

        void button(int slot, Material material, String name, String action, int argument, List<String> lore, String modelId) {
            item(slot, material, name, lore, modelId);
            this.buttons.put(slot, new Button(action, argument));
        }
    }

    public static void open(Player player, ArcadeService.View view, boolean onlyIfViewing) {
        if (onlyIfViewing && (!(player.getOpenInventory().getTopInventory().getHolder() instanceof Holder holder)
            || !holder.view().tableId().equals(view.tableId()))) return;
        Holder holder = new Holder(view);
        holder.inventory = Bukkit.createInventory(holder, 54, Msg.component(Lang.text("game.arcade.title", view.ref().machine().name)));
        for (int slot = 0; slot < 54; slot++) {
            holder.inventory.setItem(slot, WheelGui.item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of()));
        }
        holder.button(8, Material.BARRIER, text("close"), "close", 0, List.of());
        if (view.round() == null) menu(holder, player.getUniqueId());
        else round(holder);
        player.openInventory(holder.inventory);
    }

    private static String text(String suffix, Object... values) { return Lang.text("game.arcade." + suffix, values); }

    private static List<String> rules(ArcadeService.View view) {
        List<String> lines = new ArrayList<>();
        for (int line = 1; line <= 5; line++) lines.add(Lang.text("game." + view.type().name().toLowerCase(Locale.ROOT) + ".rules." + line));
        lines.add(text("payout-factor", view.ref().machine().payoutFactor()));
        lines.add(text("solo-payout", view.config().singleWinPercent()));
        if (view.type().competitive()) lines.add(text("multi-payout", view.config().multiplayerReturnPercent()));
        lines.add(text("configured", view.config().rules().minesCount(), view.config().rules().minesMaxReveals(),
            view.config().rules().pressDiceRounds(), view.config().rules().pressDiceMaxRolls(), view.config().rules().memoryPairs(),
            view.config().rules().memoryAttemptLimit(), view.config().rules().voyageLength(), view.config().rules().voyageRounds()));
        return lines;
    }

    private static void menu(Holder holder, UUID viewer) {
        ArcadeService.View view = holder.view;
        holder.item(4, Material.BOOK, view.ref().machine().kind.displayName(), rules(view),
            ArcadeIcons.buttonId(view.type(), "emblem", 0));
        int size = Math.min(8, view.tiers().size());
        for (int i = 0; i < size; i++) {
            int amount = view.tiers().get(i);
            holder.button(10 + i, amount == view.bet() ? Material.GOLD_INGOT : Material.IRON_INGOT,
                text("bet", amount), "bet", amount, List.of(text("bet-locked")));
        }
        if (view.type() == ArcadeGame.Type.SICBO) {
            for (int choice = 0; choice < 3; choice++) {
                holder.button(20 + choice * 2, choice == view.selection() ? Material.LIME_CONCRETE : Material.WHITE_CONCRETE,
                    text("sicbo-choice." + choice), "select", choice, List.of());
            }
        }
        if (view.seats().isEmpty()) {
            holder.button(31, Material.EMERALD_BLOCK, text("open-solo"), "solo", 0, List.of(text("bet", view.bet())));
            if (view.type().competitive()) {
                holder.button(33, Material.PLAYER_HEAD, text("open-multi"), "join", 0, List.of(text("need-players")));
            }
            return;
        }
        for (int index = 0; index < view.seats().size(); index++) {
            ArcadePayments.Seat seat = view.seats().get(index);
            holder.item(27 + index, view.ready().contains(seat.id()) ? Material.LIME_CONCRETE : Material.YELLOW_CONCRETE,
                text("seat", index + 1, seat.name()), List.of(text(view.ready().contains(seat.id()) ? "ready" : "waiting")),
                ArcadeIcons.buttonId(view.type(), "seat", index));
        }
        if (view.seats().stream().anyMatch(seat -> seat.id().equals(viewer))) {
            holder.button(40, Material.LIME_CONCRETE, text("ready"), "ready", 0, List.of());
            holder.button(42, Material.OAK_DOOR, text("leave"), "leave", 0, List.of());
            if (viewer.equals(view.host())) holder.button(41, Material.EMERALD_BLOCK, text("start"), "multi", 0, List.of(text("all-ready")));
        } else {
            holder.button(40, Material.PLAYER_HEAD, text("open-multi"), "join", 0, List.of(text("need-players")));
        }
    }

    private static void round(Holder holder) {
        ArcadeService.RoundView round = holder.view.round();
        ArcadeGame.Snapshot snapshot = round.snapshot();
        List<String> lore = new ArrayList<>(rules(holder.view));
        lore.add(text("round", snapshot.round()));
        lore.add(text("turn", snapshot.currentSeat() >= 0 && snapshot.currentSeat() < round.names().size()
            ? round.names().get(snapshot.currentSeat()) : text("waiting")));
        for (String key : List.of("selection", "sum", "normalPay", "triplePay", "safe", "mines", "maxReveals", "returnPercent",
            "revealed", "multiplier", "turnScore", "rolls", "lastDie", "maxRolls", "rounds", "attempts", "maxAttempts", "pairs", "pairsFound", "length")) {
            Long value = snapshot.numbers().get(key);
            if (value != null && value >= 0) lore.add(text("detail." + key, value));
        }
        if (holder.view.type() == ArcadeGame.Type.VOYAGE) {
            for (int seat = 0; seat < round.names().size(); seat++) {
                lore.add(text("voyage-seat", round.names().get(seat), snapshot.numbers().getOrDefault("seat" + seat + "Progress", 0L),
                    snapshot.numbers().getOrDefault("seat" + seat + "Treasure", 0L), snapshot.numbers().getOrDefault("seat" + seat + "Locked", 0L)));
            }
        }
        if (snapshot.over()) lore.add(text("result", round.result()));
        holder.item(4, Material.BOOK, holder.view.ref().machine().kind.displayName(), lore,
            ArcadeIcons.buttonId(holder.view.type(), "emblem", 0));
        for (ArcadeGame.Cell cell : snapshot.cells()) {
            if (cell.index() < 0 || cell.index() >= 27) continue;
            Material material = cell.matched() ? Material.LIME_STAINED_GLASS_PANE : cellMaterial(cell);
            String label = cell.revealed() || cell.matched() ? symbolLabel(cell.symbol()) : text("hidden");
            holder.button(9 + cell.index(), material, label, "reveal", cell.index(), List.of(text("cell", cell.index() + 1)),
                ArcadeIcons.cellId(holder.view.type(), cell));
        }
        for (int index = 0; index < round.names().size() && index < 4; index++) {
            int score = index < snapshot.scores().size() ? snapshot.scores().get(index) : 0;
            List<String> detail = new ArrayList<>();
            detail.add(text("score", score));
            if (snapshot.over() && index < round.payouts().size()) detail.add(text("paid", round.payouts().get(index)));
            holder.item(36 + index, index == snapshot.currentSeat() ? Material.GOLD_BLOCK : Material.PLAYER_HEAD,
                round.names().get(index), detail, ArcadeIcons.buttonId(holder.view.type(), "seat", index));
        }
        if (snapshot.over()) {
            holder.button(49, Material.ARROW, text("back"), "back", 0, List.of());
        } else if (round.funding()) {
            holder.item(49, Material.CLOCK, text("waiting"), List.of(),
                ArcadeIcons.buttonId(holder.view.type(), "waiting", 0));
        } else {
            int slot = 45;
            for (ArcadeGame.Action action : ArcadeGame.Action.values()) {
                if (!snapshot.actions().contains(action) || action == ArcadeGame.Action.REVEAL) continue;
                String key = action.name().toLowerCase(Locale.ROOT).replace('_', '-');
                holder.button(slot++, Material.EMERALD, text("action." + key), key, 0, List.of());
            }
        }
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
