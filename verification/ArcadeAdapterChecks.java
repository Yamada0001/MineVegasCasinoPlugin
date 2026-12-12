package com.minevegascasino.plugin.games.arcade;

import com.minevegascasino.plugin.command.SlotCommands;
import com.minevegascasino.plugin.config.SlotConfig.CurrencyIcon;
import com.minevegascasino.plugin.games.arcade.core.Rules;
import com.minevegascasino.plugin.machine.MachineRef;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGame;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGames;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.machine.Machine;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;

/** Packaged-JAR adapter contracts; does not emulate a Minecraft server. */
public final class ArcadeAdapterChecks {
    private static int checks;
    private ArcadeAdapterChecks() {}

    public static void main(String[] args) throws Exception {
        configuration();
        visuals();
        limits();
        symbols();
        tickets();
        layoutsAndMenus();
        for (ArcadeGame.Type type : ArcadeGame.Type.values()) {
            Machine.Kind kind = Machine.Kind.valueOf(type.name());
            check(ArcadeService.supports(kind), "New type missing interaction route");
            check(SlotCommands.gameType(kind.key()).name().equals(type.name()), "New type missing command route");
            check(Lang.has("machine.kind." + kind.key()), "New type missing translated name");
        }
        System.out.println("ArcadeAdapterChecks: " + checks + " config, layouts, item recipes, view queue and bilingual checks passed (no live Minecraft rendering)");
    }

    private static void configuration() throws Exception {
        var yaml = new YamlConfiguration();
        try (var input = ArcadeAdapterChecks.class.getClassLoader().getResourceAsStream("games.yml")) {
            if (input == null) throw new AssertionError("Missing packaged games.yml");
            yaml.load(new InputStreamReader(input, StandardCharsets.UTF_8));
        }
        check(ArcadeConfig.from(yaml).equals(ArcadeConfig.defaults()), "Packaged defaults disagree with runtime defaults");
        check(ArcadeConfig.from(new YamlConfiguration()).equals(ArcadeConfig.defaults()), "Missing config values did not get defaults");
        for (String path : List.of("turn-seconds", "single-win-percent", "multiplayer-return-percent", "pressdice.rounds",
            "pressdice.max-rolls", "memory.pairs", "memory.max-attempts", "voyage.length", "voyage.max-rounds",
            "mines.count", "mines.max-reveals", "mines.return-percent", "sicbo.normal-pay", "sicbo.triple-pay")) {
            Object previous = yaml.get(path);
            yaml.set(path, "not an integer");
            rejects(() -> ArcadeConfig.from(yaml));
            yaml.set(path, -1);
            rejects(() -> ArcadeConfig.from(yaml));
            yaml.set(path, previous);
        }
        yaml.set("enabled", "true"); rejects(() -> ArcadeConfig.from(yaml)); yaml.set("enabled", true);
        yaml.set("mines.count", 10); yaml.set("mines.max-reveals", 20); rejects(() -> ArcadeConfig.from(yaml));
        yaml.set("mines.count", 4); yaml.set("mines.max-reveals", 6);
        yaml.set("mines.return-percent", 90); yaml.set("pressdice.rounds", 3); yaml.set("memory.pairs", 10);
        ArcadeConfig custom = ArcadeConfig.from(yaml);
        check(custom.rules().minesCount() == 4 && custom.rules().pressDiceRounds() == 3 && custom.rules().memoryPairs() == 10,
            "Rules did not bind configured values");
        ArcadeGame game = ArcadeGames.create(ArcadeGame.Type.MINES, 1, 42, custom.rules(), 0);
        check(game.snapshot(0).numbers().get("mines") == 4 && game.snapshot(0).numbers().get("maxReveals") == 6,
            "Configuration was not used by real engine");
    }

    private static void visuals() {
        var defaults = new ArcadeVisualSettings(true, true, true, 40);
        check(ArcadeVisualSettings.defaults().equals(defaults), "Visual defaults changed");
        check(ArcadeConfig.defaults().visuals().equals(defaults), "Config visual defaults changed");
        var legacy = new ArcadeConfig(true, 30, 200, 80, com.minevegascasino.plugin.games.arcade.core.Rules.defaults());
        check(legacy.visuals().equals(defaults), "Legacy constructor lost visual defaults");
        rejects(() -> new ArcadeConfig(true, 30, 200, 80, legacy.rules(), null));
        rejects(() -> new ArcadeVisualSettings(true, true, true, -1));
        rejects(() -> new ArcadeVisualSettings(true, true, true, 201));
        var yaml = new YamlConfiguration();
        for (String path : List.of("visuals.models", "visuals.gui-icons", "visuals.animations")) {
            for (Object invalid : List.of("true", "false", 0, 1, 1.5)) {
                yaml.set(path, invalid);
                rejects(() -> ArcadeConfig.from(yaml));
            }
            yaml.set(path, false);
            var settings = ArcadeConfig.from(yaml).visuals();
            check(settings.models() == !path.equals("visuals.models")
                && settings.guiIcons() == !path.equals("visuals.gui-icons")
                && settings.animations() == !path.equals("visuals.animations"), "Visual switches are not independent");
            yaml.set(path, null);
        }
        for (Object invalid : List.of("40", 40.0, true, -1, 201, Long.MAX_VALUE)) {
            yaml.set("visuals.result-display-ticks", invalid);
            rejects(() -> ArcadeConfig.from(yaml));
        }
        for (int ticks : List.of(0, 40, 200)) {
            yaml.set("visuals.result-display-ticks", ticks);
            check(ArcadeConfig.from(yaml).visuals().resultDisplayTicks() == ticks, "Valid display tick limit rejected");
        }
        yaml.set("visuals.models", false);
        yaml.set("visuals.gui-icons", true);
        yaml.set("visuals.animations", false);
        var before = yaml.getValues(true);
        check(ArcadeConfig.from(yaml).visuals().equals(new ArcadeVisualSettings(false, true, false, 200)),
            "Configured visual options did not bind");
        check(yaml.getValues(true).equals(before), "Config loading overwrote user values");
    }

    private static void limits() {
        for (ArcadeGame.Type type : ArcadeGame.Type.values()) {
            ArcadeRound.checkedMaximum(type, Integer.MAX_VALUE, ArcadeConfig.defaults(), 100);
            check(true, "Valid integer stake rejected");
            rejects(() -> ArcadeRound.checkedMaximum(type, -1, ArcadeConfig.defaults(), 1));
            rejects(() -> ArcadeRound.checkedMaximum(type, Long.MAX_VALUE, ArcadeConfig.defaults(), 1));
        }
        var custom = new ArcadeConfig(true, 30, 8, 80, com.minevegascasino.plugin.games.arcade.core.Rules.defaults());
        rejects(() -> ArcadeRound.checkedMaximum(ArcadeGame.Type.PRESSDICE, 1_125_899_906_842_624L, custom, 100));
        rejects(() -> ArcadeRound.checkedMaximum(ArcadeGame.Type.SCRATCH, 10, ArcadeConfig.defaults(), Double.NaN));
    }

    private static void symbols() throws Exception {
        var label = ArcadeGui.class.getDeclaredMethod("symbolLabel", String.class);
        label.setAccessible(true);
        var material = ArcadeGui.class.getDeclaredMethod("cellMaterial", ArcadeGame.Cell.class);
        material.setAccessible(true);
        for (String symbol : List.of("1", "2", "3", "4", "5", "6", "MINE", "SAFE", "PAIR_0", "PAIR_11", "PRIZE_100", "FILLER_8", "?")) {
            String rendered = (String) label.invoke(null, symbol);
            check(!rendered.startsWith("game.arcade.") && !rendered.contains("{0}"), "Raw or unexpanded symbol key: " + symbol);
        }
        check(material.invoke(null, new ArcadeGame.Cell(0, "MINE", true, false)) == Material.TNT, "Mine material mismatch");
        check(material.invoke(null, new ArcadeGame.Cell(0, "SAFE", true, false)) == Material.EMERALD, "Safe material mismatch");
        check(material.invoke(null, new ArcadeGame.Cell(0, "?", false, false)) == Material.WHITE_STAINED_GLASS_PANE, "Hidden cell leaked material");
        for (String unknown : List.of("PAIR_bad", "PAIR_-1", "PAIR_12", "PAIR_999999999999999999999", "FUTURE")) {
            check(material.invoke(null, new ArcadeGame.Cell(0, unknown, true, false)) == Material.GOLD_NUGGET,
                "Unknown cell material did not fall back safely");
        }
    }

    private static void tickets() {
        ViewTickets queue = new ViewTickets();
        UUID viewer = UUID.randomUUID(), first = UUID.randomUUID(), second = UUID.randomUUID();
        var explicit = queue.issue(viewer, first, true);
        var automatic = queue.issue(viewer, first, false);
        check(!queue.current(explicit) && queue.current(automatic), "Stale render not superseded");
        check(queue.requested(automatic), "Automatic refresh swallowed explicit open intent");
        queue.rendered(automatic);
        check(!queue.requested(automatic), "Open intent not consumed");
        var opening = queue.issue(viewer, first, true);
        var unrelated = queue.issue(viewer, second, false);
        check(queue.current(opening) && !queue.requested(unrelated), "Other table refresh stole pending open");
        var replacement = queue.issue(viewer, second, true);
        check(!queue.requested(opening) && queue.requested(replacement), "Later explicit target not respected");
        queue.rendered(opening);
        check(queue.requested(replacement), "Old callback cleared a newer explicit open");
        queue.forgetTable(second);
        check(!queue.current(replacement) && !queue.requested(replacement), "Deleted table retained queued opens");
        queue.forgetViewer(viewer);
        check(!queue.current(opening), "Departed viewer retained queued render");
    }

    private static void layoutsAndMenus() throws Exception {
        Map<String, String> zh = language("zh_CN"), en = language("en");
        check(zh.keySet().equals(en.keySet()), "Arcade language keys differ");
        Pattern placeholders = Pattern.compile("\\{[0-9]+}");
        for (String key : zh.keySet()) {
            check(placeholders.matcher(zh.get(key)).results().map(result -> result.group()).collect(java.util.stream.Collectors.toSet())
                .equals(placeholders.matcher(en.get(key)).results().map(result -> result.group()).collect(java.util.stream.Collectors.toSet())),
                "Arcade translation placeholders differ: " + key);
        }
        Field active = Lang.class.getDeclaredField("active");
        active.setAccessible(true);
        Object previous = active.get(null);
        try {
            for (String language : List.of("zh_CN", "en")) {
                var bundled = Lang.class.getDeclaredMethod("bundled", String.class);
                bundled.setAccessible(true);
                active.set(null, bundled.invoke(null, language));
                for (ArcadeGame.Type type : ArcadeGame.Type.values()) {
                    int firstPairs = type == ArcadeGame.Type.MEMORY ? 4 : 8;
                    int lastPairs = type == ArcadeGame.Type.MEMORY ? 12 : 8;
                    for (int pairs = firstPairs; pairs <= lastPairs; pairs++) {
                        for (boolean maximum : List.of(false, true)) {
                            Rules rules = new Rules(maximum ? 10 : 1, maximum ? 96 : 8, maximum ? 8 : 1,
                                maximum ? 10 : 1, maximum ? 15 : 1, maximum ? 100 : 1, maximum ? 6 : 1, pairs,
                                maximum ? 16 : 2, maximum ? 100 : 1, maximum ? 1000 : 1);
                            for (int count : type.competitive() ? List.of(2, 4) : List.of(1)) {
                                boardRecipes(type, rules, count);
                            }
                        }
                    }
                    currencyMenus(type);
                    configuredMenus(type);
                    if (language.equals("zh_CN")) {
                        printLayout(type, 8);
                        if (type == ArcadeGame.Type.MEMORY) { printLayout(type, 4); printLayout(type, 12); }
                    }
                }
            }
        } finally { active.set(null, previous); }
        List<ArcadeGame.Cell> mines = ArcadeGames.create(ArcadeGame.Type.MINES, 1, 42, Rules.defaults(), 0).snapshot(0).cells();
        var layout = ArcadeGui.layout(ArcadeGame.Type.MINES, mines);
        check(layout.cells().get(0) == 11 && layout.cells().get(24) == 51, "Mines is not a five-row board");
        check(layout.actions().equals(List.of(18, 27, 36)) && layout.back() == 45, "Mines side actions moved into its board");
        for (int index = 0; index < 25; index++) {
            check(layout.cells().get(index) == 11 + index / 5 * 9 + index % 5, "Mines row/column mismatch");
        }
        rejects(() -> ArcadeGui.layout(ArcadeGame.Type.MINES, mines.subList(0, 24)));
        var duplicate = new ArrayList<>(mines); duplicate.set(24, mines.get(0));
        rejects(() -> ArcadeGui.layout(ArcadeGame.Type.MINES, duplicate));
        var invalid = new ArrayList<>(mines); invalid.set(24, new ArcadeGame.Cell(25, "?", false, false));
        rejects(() -> ArcadeGui.layout(ArcadeGame.Type.MINES, invalid));
        immutable(() -> layout.cells().put(0, 0));
        immutable(() -> layout.actions().add(0));
    }

    private static Map<String, String> language(String code) throws Exception {
        var yaml = new YamlConfiguration();
        try (var input = ArcadeAdapterChecks.class.getClassLoader().getResourceAsStream("lang/" + code + "/games/arcade.yml")) {
            if (input == null) throw new AssertionError("Missing arcade translation: " + code);
            yaml.load(new InputStreamReader(input, StandardCharsets.UTF_8));
        }
        Map<String, String> values = new LinkedHashMap<>();
        for (String key : yaml.getKeys(true)) if (yaml.isString(key)) values.put(key, yaml.getString(key));
        return values;
    }

    private static ArcadeService.View view(ArcadeGame.Type type, ArcadeConfig config, CurrencyIcon currency,
                                            List<ArcadePayments.Seat> seats, Set<UUID> ready,
                                            ArcadeService.RoundView round, boolean participant) {
        Machine machine = new Machine(Machine.Kind.valueOf(type.name()), "Layout fixture", "world", 0, 64, 0, 0);
        return new ArcadeService.View(MachineRef.capture(machine), UUID.randomUUID(), 1, type, 100, 0,
            new ArrayList<>(List.of(10, 100, 1000)), seats, ready, seats.isEmpty() ? null : seats.get(0).id(),
            config, round, currency, participant, Map.of(), new com.minevegascasino.plugin.config.SlotConfig().sicboIcons);
    }

    private static void boardRecipes(ArcadeGame.Type type, Rules rules, int count) {
        var config = new ArcadeConfig(true, 30, 200, 80, rules);
        ArcadeGame game = ArcadeGames.create(type, count, 42, rules, 0);
        int activeSeat = Math.max(0, game.snapshot(-1).currentSeat());
        List<String> names = java.util.stream.IntStream.range(0, count).mapToObj(index -> "Player " + (index + 1)).toList();
        for (boolean funding : List.of(false, true)) {
            ArcadeGame.Snapshot snapshot = game.snapshot(activeSeat);
            var round = new ArcadeService.RoundView(UUID.randomUUID(), snapshot, names, List.of(), funding, "");
            var holder = ArcadeGui.compose(view(type, config, CurrencyIcon.VANILLA, List.of(), Set.of(), round, true), UUID.randomUUID(), 1250.5);
            check(holder.balance() == 1250.5, "Holder lost player-scheduler balance snapshot");
            try { holder.getInventory(); throw new AssertionError("Unbound inventory returned null"); }
            catch (NullPointerException expected) { check("Inventory not bound".equals(expected.getMessage()), "Unbound holder error is not explicit"); }
            var current = holder.view();
            check(ArcadeService.belongsToFinishedRound(current, current.tableId(), round.id(), 2), "Round not closed");
            check(!ArcadeService.belongsToFinishedRound(current, current.tableId(), UUID.randomUUID(), 2), "Unrelated round would close");
            check(!ArcadeService.belongsToFinishedRound(current, UUID.randomUUID(), round.id(), 2), "Different table would close");
            boardContract(holder, snapshot, funding);
            var reversed = new ArrayList<>(snapshot.cells());
            java.util.Collections.reverse(reversed);
            check(ArcadeGui.layout(type, reversed).equals(ArcadeGui.layout(type, snapshot.cells())), "Cell list order changed original index mapping");
            immutable(() -> holder.items().clear());
            immutable(() -> holder.items().get(4).lore().add("changed"));
        }
        check(game.snapshot(0).version() == 0, "Rendering advanced the real game");
        if (type.competitive() && type != ArcadeGame.Type.VOYAGE) {
            var waitingRound = new ArcadeService.RoundView(UUID.randomUUID(), game.snapshot((activeSeat + 1) % count), names, List.of(), false, "");
            var waiting = ArcadeGui.compose(view(type, config, CurrencyIcon.VANILLA, List.of(), Set.of(), waitingRound, true), UUID.randomUUID(), 500);
            check(waiting.items().get(4).name().contains(Lang.text("game.arcade.status.waiting-turn")), "Seated waiting player is mislabeled spectator/actionable");
            boardContract(waiting, waitingRound.snapshot(), false);
        }
        var spectatorRound = new ArcadeService.RoundView(UUID.randomUUID(), game.snapshot(-1), names, List.of(), false, "");
        var spectator = ArcadeGui.compose(view(type, config, CurrencyIcon.VANILLA, List.of(), Set.of(), spectatorRound, false), UUID.randomUUID(), 25);
        check(spectator.items().get(4).name().contains(Lang.text("game.arcade.status.spectating")), "Spectator state is not visible");
        check(spectator.items().values().stream().allMatch(item -> item.button() == null || item.button().action().equals("close")), "Spectator has game actions");
        // Exercise a real engine transition, then render its result and the later payout snapshot.
        ArcadeGame.Snapshot before = game.snapshot(activeSeat);
        if (before.actions().contains(ArcadeGame.Action.REVEAL)) {
            check(game.act(activeSeat, before.version(), ArcadeGame.Action.REVEAL, 0), "Fixture cannot reveal real cell 0");
            var after = new ArcadeService.RoundView(UUID.randomUUID(), game.snapshot(activeSeat), names, List.of(), false, "");
            boardContract(ArcadeGui.compose(view(type, config, CurrencyIcon.VANILLA, List.of(), Set.of(), after, true), UUID.randomUUID(), 100), after.snapshot(), false);
        }
        int turns = 0;
        while (!game.snapshot(0).over() && turns++ < 1000) game.timeout(game.snapshot(0).version());
        check(game.snapshot(0).over(), "Engine did not reach bounded GUI result fixture");
        List<Long> payouts = names.stream().map(name -> 250L).toList();
        var completed = new ArcadeService.RoundView(UUID.randomUUID(), game.snapshot(0), names, payouts, false, "GUI result fixture");
        var holder = ArcadeGui.compose(view(type, config, CurrencyIcon.VANILLA, List.of(), Set.of(), completed, true), UUID.randomUUID(), 1500);
        boardContract(holder, completed.snapshot(), false);
        int back = ArcadeGui.layout(type, completed.snapshot().cells()).back();
        check(new ArcadeGui.Button("back", 0).equals(holder.button(back)), "Result has no accessible return button");
        for (int index = 0; index < count; index++) {
            int slot = ArcadeGui.layout(type, completed.snapshot().cells()).seats().get(index);
            check(holder.items().get(slot).lore().contains(Lang.text("game.arcade.paid", 250)), "Result seat lost payout");
        }
    }

    private static void boardContract(ArcadeGui.Holder holder, ArcadeGame.Snapshot snapshot, boolean funding) {
        var layout = ArcadeGui.layout(holder.view().type(), snapshot.cells());
        check(layout.cells().size() == snapshot.cells().size(), "Layout omitted actual engine cells");
        Set<Integer> occupied = new HashSet<>(layout.cells().values());
        check(occupied.size() == snapshot.cells().size(), "Multiple indices share a slot");
        for (int slot : layout.actions()) check(occupied.add(slot), "Action overlaps board");
        for (int slot : layout.seats()) check(occupied.add(slot), "Score overlaps board/action");
        for (int slot : layout.voyage()) check(occupied.add(slot), "Voyage status overlaps controls");
        for (int slot : List.of(layout.back(), 0, 4, 8)) check(occupied.add(slot), "Return/info/close overlaps board");
        check(occupied.stream().allMatch(slot -> slot >= 0 && slot < 54), "Out of bounds layout");
        check(layout.seats().equals(List.of(1, 2, 6, 7)), "Scores overlap the common help/title header");
        check(holder.size() == 54, "A running round lost its large board");
        check(holder.items().get(0).material() == Material.BOOK && holder.items().get(0).name().equals(Lang.text("game.common.how-to")), "Round help book missing from first slot");
        check(holder.items().get(4).material() == Material.SUNFLOWER, "Round title differs from existing game GUI style");
        if (holder.view().type() == ArcadeGame.Type.MEMORY) {
            int size = snapshot.cells().size(), columns = size <= 16 ? 4 : 6;
            int rows = (size + columns - 1) / columns;
            for (int row = 0; row < rows; row++) {
                int first = row * columns, length = Math.min(columns, size - first);
                int actual = layout.cells().get(first);
                check(actual / 9 == (rows <= 2 ? 2 : 1) + row && actual % 9 == (9 - length) / 2,
                    "Memory row is not centered in four/six columns");
                for (int offset = 0; offset < length; offset++) check(layout.cells().get(first + offset) == actual + offset, "Memory row has a gap");
            }
        }
        if (holder.view().type() == ArcadeGame.Type.SCRATCH) {
            for (int index = 0; index < 9; index++) check(layout.cells().get(index) == 21 + index / 3 * 9 + index % 3, "Scratch is not a centered 3x3 ticket");
        }
        if (holder.view().type() == ArcadeGame.Type.PRESSDICE) check(layout.cells().get(0) == 22, "Die is not centered");
        if (holder.view().type() == ArcadeGame.Type.SICBO) check(layout.cells().equals(Map.of(0, 21, 1, 22, 2, 23)), "Sicbo dice are not grouped");
        var header = holder.items().get(4);
        check(header.lore().contains(Lang.text("game.arcade.bet", holder.view().bet()))
            && header.lore().contains(Lang.text("game.arcade.balance", com.minevegascasino.plugin.games.wheel.WheelGui.fmt(holder.balance()))), "Header omitted balance/stake");
        check(header.lore().stream().noneMatch(line -> line.equals(Lang.text("game.arcade.configured", 3, 8, 5, 3, 8, 48, 8, 8))), "Legacy all-games config line still rendered");
        for (ArcadeGame.Cell cell : snapshot.cells()) {
            int slot = layout.cells().get(cell.index());
            check(cellIndexAt(layout, slot) == cell.index(), "Cell mapping is not reversible");
            var item = holder.items().get(slot);
            check(item != null, "A board cell was overwritten or omitted");
            boolean reveal = !funding && !snapshot.over() && snapshot.actions().contains(ArcadeGame.Action.REVEAL) && !cell.revealed() && !cell.matched();
            check(reveal ? new ArcadeGui.Button("reveal", cell.index()).equals(holder.button(slot)) : holder.button(slot) == null,
                "Cell action does not retain engine index/permission");
            if (!cell.revealed() && !cell.matched()) {
                check(item.name().equals(Lang.text("game.arcade.hidden")), "Hidden cell leaked its name");
                check(java.util.Objects.equals(item.modelId(), ArcadeIcons.cellId(holder.view().type(), new ArcadeGame.Cell(cell.index(), "MINE", false, false))), "Hidden cell leaked model");
            }
        }
        for (var entry : holder.items().entrySet()) {
            var item = entry.getValue();
            check(entry.getKey() >= 0 && entry.getKey() < 54, "Rendered item out of bounds");
            check(!item.name().contains("game.arcade.") && !item.name().matches(".*\\{[0-9]+}.*"), "Untranslated item name");
            check(item.lore().stream().noneMatch(line -> line.contains("game.arcade.") || line.matches(".*\\{[0-9]+}.*")), "Untranslated item lore");
            if (item.button() != null && !Set.of("close", "back", "reveal").contains(item.button().action())) {
                check(layout.actions().contains(entry.getKey()), "Game action outside reserved controls");
                check(!funding && !snapshot.over(), "Funding/result retained a game action");
            }
        }
        Set<String> expectedActions = new HashSet<>();
        if (!funding && !snapshot.over()) for (ArcadeGame.Action action : snapshot.actions()) {
            if (action != ArcadeGame.Action.REVEAL) expectedActions.add(action.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'));
        }
        Set<String> shownActions = new HashSet<>();
        for (var item : holder.items().values()) if (item.button() != null
            && !Set.of("close", "back", "reveal").contains(item.button().action())) shownActions.add(item.button().action());
        check(shownActions.equals(expectedActions), "GUI omitted or invented an available game action");
        check(cellIndexAt(layout, 4) == -1 && cellIndexAt(layout, layout.back()) == -1, "Control is mistaken for a board cell");
        if (holder.view().type() == ArcadeGame.Type.VOYAGE) {
            check(holder.items().keySet().containsAll(layout.voyage().subList(0, holder.view().round().names().size())), "Voyage seats lost public progress display");
        }
    }

    private static void currencyMenus(ArcadeGame.Type type) {
        UUID host = UUID.randomUUID(), guest = UUID.randomUUID();
        for (boolean icons : List.of(false, true)) {
            var config = new ArcadeConfig(true, 30, 200, 80, Rules.defaults(), new ArcadeVisualSettings(true, icons, true, 40));
            for (CurrencyIcon currency : List.of(CurrencyIcon.VANILLA, new CurrencyIcon(Material.PAPER, "minevegascasino:arcade/common/chip_gold"))) {
                var view = view(type, config, currency, List.of(), Set.of(), null, false);
                check(ArcadeService.belongsToFinishedRound(view, view.tableId(), UUID.randomUUID(), view.version() + 1), "Instant round left lobby open");
                check(!ArcadeService.belongsToFinishedRound(view, view.tableId(), UUID.randomUUID(), view.version()), "Reopened lobby would close");
                var preview = List.of("1. PlayerOne: 125");
                var holder = ArcadeGui.compose(view, host, 25, preview);
                check(new ArcadeGui.Button("rank", 0).equals(holder.button(7)) && holder.items().get(7).material() == Material.GOLD_BLOCK
                    && holder.items().get(7).lore().equals(preview), "Ranking entry lost its preview or action: " + type);
                check(ArcadeGui.compose(view, host, 25).button(7) == null, "Disabled ranking still clickable");
                check(holder.size() == 27 && holder.items().size() == 27, "Selection lobby is not a compact native 27-slot GUI");
                check(holder.items().get(0).material() == Material.BOOK && holder.items().get(0).name().equals(Lang.text("game.common.how-to")), "Lobby first slot is not the shared help book");
                check(holder.items().get(4).material() == Material.SUNFLOWER && holder.items().get(4).name().contains(Machine.Kind.valueOf(type.name()).displayName()), "Lobby title is not centered in the existing style");
                check(view.currencyIcon().equals(currency), "Immutable View lost currency config snapshot");
                immutable(() -> view.tiers().add(250));
                List<ArcadeGui.ItemView> bets = holder.items().values().stream().filter(item -> item.kind() == ArcadeGui.ItemKind.BET).toList();
                check(bets.size() == 3 && bets.stream().filter(ArcadeGui.ItemView::selected).count() == 1, "Stake selection not unique");
                for (var item : bets) {
                    check(item.material() == currency.material() && item.modelId().equals(currency.modelId()), "ArcadeIcons overrode global currency fallback");
                    check(item.selected() == (item.amount() == view.bet()), "Stake highlight disagrees with amount");
                }
                check(holder.items().get(22).kind() == ArcadeGui.ItemKind.CURRENCY, "Solo confirmation bypassed shared currency");
                check(holder.items().get(22).lore().contains(Lang.text("game.arcade.insufficient", 100)), "Low balance not explained at confirmation");
                check(holder.items().get(22).name().equals(Lang.text(type.competitive() ? "game.arcade.open-computer" : "game.arcade.open-solo")), "Solo and computer modes are mislabeled");
                for (ArcadeGame.Type settings : ArcadeGame.Type.values()) {
                    check(holder.items().get(0).lore().contains(configuredLine(settings, config.rules())) == (settings == type), "Help includes another game's settings or omits current settings");
                }
                check(holder.items().keySet().stream().allMatch(slot -> slot < holder.size()), "Small lobby contains out-of-bounds controls");
                if (type == ArcadeGame.Type.SICBO) {
                    List<Material> dyes = List.of(Material.YELLOW_DYE, Material.LIGHT_BLUE_DYE, Material.LIME_DYE);
                    for (int choice = 0; choice < 3; choice++) {
                        var item = holder.items().get(18 + choice);
                        check(item.material() == dyes.get(choice) && item.modelId().isEmpty(), "Sicbo did not default to vanilla dyes");
                        check(new ArcadeGui.Button("select", choice).equals(item.button()) && item.selected() == (choice == view.selection()), "Sicbo choice mapping/highlight changed");
                    }
                }
                if (type.competitive()) {
                    List<ArcadePayments.Seat> seats = List.of(new ArcadePayments.Seat(host, "Host"), new ArcadePayments.Seat(guest, "Guest"));
                    var lockedView = view(type, config, currency, seats, Set.of(host), null, false);
                    var locked = ArcadeGui.compose(lockedView, host, 500, preview);
                    check(new ArcadeGui.Button("rank", 0).equals(locked.button(7)), "Waiting lobby lost its ranking");
                    check(locked.items().values().stream().noneMatch(item -> item.kind() == ArcadeGui.ItemKind.BET), "Locked stake still offers tier selection");
                    check(locked.items().get(13).kind() == ArcadeGui.ItemKind.CURRENCY && locked.button(13).action().equals("bet"), "Locked stake lost currency/explanation route");
                    check(locked.items().get(13).lore().contains(Lang.text("game.arcade.bet-locked")), "Locked stake has no explanation");
                    check(locked.items().get(20).name().equals(Lang.text("game.arcade.unready")), "Ready member cannot recognize cancel-ready");
                    check(locked.items().get(22).material() == Material.CLOCK && locked.button(24).action().equals("leave"), "Preparing host state/exit missing");
                    var ready = ArcadeGui.compose(view(type, config, currency, seats, Set.of(host, guest), null, false), host, 500);
                    check(ready.items().get(22).material() == Material.EMERALD_BLOCK, "Ready host start action not primary");
                    var guestMenu = ArcadeGui.compose(lockedView, guest, 500);
                    check(guestMenu.button(22) == null && guestMenu.button(20).action().equals("ready"), "Non-host gained host start action");
                    for (var item : locked.items().values()) if (item.kind() == ArcadeGui.ItemKind.NORMAL) {
                        check(item.modelId() == null || !item.modelId().contains("common/chip_"), "A seat/join/control secretly uses currency chips");
                    }
                    var outsider = ArcadeGui.compose(lockedView, UUID.randomUUID(), 500);
                    check(outsider.items().get(22).material() == Material.PLAYER_HEAD && outsider.items().get(22).modelId() == null, "Join is still a currency chip");
                    check(holder.items().get(24).material() == Material.PLAYER_HEAD && holder.items().get(24).modelId() == null, "Empty lobby join is a chip");
                    var single = ArcadeGui.compose(view(type, config, currency, seats.subList(0, 1), Set.of(host), null, false), host, 500);
                    check(single.items().get(22).material() == Material.CLOCK, "One ready player can appear to start multiplayer");
                    var fullSeats = new ArrayList<>(seats);
                    fullSeats.add(new ArcadePayments.Seat(UUID.randomUUID(), "Third"));
                    fullSeats.add(new ArcadePayments.Seat(UUID.randomUUID(), "Fourth"));
                    var full = ArcadeGui.compose(view(type, config, currency, fullSeats, Set.of(), null, false), UUID.randomUUID(), 500);
                    check(full.items().get(22).material() == Material.GRAY_DYE && full.items().get(22).name().equals(Lang.text("game.arcade.full")), "Full table does not explain unavailable join");
                    for (int index = 0; index < 4; index++) check(full.items().get(10 + index * 2).name().equals(Lang.text("game.arcade.seat", index + 1, fullSeats.get(index).name())), "Full lobby lost a real seat");
                }
            }
        }
    }

    private static void configuredMenus(ArcadeGame.Type type) {
        for (boolean models : List.of(false, true)) {
            var config = new ArcadeConfig(true, 30, 200, 80, Rules.defaults(), new ArcadeVisualSettings(true, models, true, 40));
            var base = view(type, config, CurrencyIcon.VANILLA, List.of(), Set.of(), null, false);
            Map<Integer, CurrencyIcon> bets = new LinkedHashMap<>();
            bets.put(10, new CurrencyIcon(Material.AMETHYST_SHARD, ""));
            bets.put(100, new CurrencyIcon(Material.DIAMOND, "minevegascasino:arcade/common/chip_gold"));
            List<CurrencyIcon> choices = new ArrayList<>(List.of(
                new CurrencyIcon(Material.YELLOW_DYE, "minevegascasino:arcade/sicbo/bet_small"),
                new CurrencyIcon(Material.LIGHT_BLUE_DYE, "minevegascasino:arcade/sicbo/bet_big"),
                new CurrencyIcon(Material.LIME_DYE, "minevegascasino:arcade/sicbo/bet_triple")));
            var configured = new ArcadeService.View(base.ref(), base.tableId(), base.version(), type, 100, 1,
                List.of(10, 20, 30, 40, 50, 100, 500, 1000), base.seats(), base.ready(), base.host(), config, null,
                base.currencyIcon(), false, bets, choices);
            bets.clear();
            choices.clear();
            immutable(() -> configured.betIcons().clear());
            immutable(() -> configured.sicboIcons().clear());
            var holder = ArcadeGui.compose(configured, UUID.randomUUID(), 5000);
            check(holder.size() == 27 && holder.items().size() == 27, "Eight tiers enlarged the selection lobby");
            check(holder.items().values().stream().filter(item -> item.kind() == ArcadeGui.ItemKind.BET).count() == 8, "Small lobby lost a tier");
            for (var item : holder.items().values()) {
                if (item.kind() != ArcadeGui.ItemKind.BET) continue;
                if (item.amount() == 10) check(item.material() == Material.AMETHYST_SHARD && item.modelId().isEmpty(), "Vanilla tier icon overwritten");
                else if (item.amount() == 100) check(item.material() == Material.DIAMOND && item.modelId().equals("minevegascasino:arcade/common/chip_gold") && item.selected(), "Explicit resource tier/highlight ignored");
                else check(item.material() == CurrencyIcon.VANILLA.material() && item.modelId().isEmpty(), "Missing tier did not fall back");
            }
            if (type == ArcadeGame.Type.SICBO) {
                List<String> ids = List.of("minevegascasino:arcade/sicbo/bet_small", "minevegascasino:arcade/sicbo/bet_big", "minevegascasino:arcade/sicbo/bet_triple");
                for (int choice = 0; choice < 3; choice++) {
                    var item = holder.items().get(18 + choice);
                    check(item.modelId().equals(ids.get(choice)) && item.kind() == ArcadeGui.ItemKind.CURRENCY, "Sicbo explicit model depends on decorative GUI icon switch");
                    check(item.selected() == (choice == 1), "Sicbo selected dye/model does not match choice");
                }
            }
            check(holder.items().keySet().stream().allMatch(slot -> slot < 27), "Compact lobby has unreachable controls");
            if (!models) {
                System.out.println("Compact GUI recipe (not a client screenshot): " + type + " / " + holder.size() + " slots");
                for (int row = 0; row < holder.size() / 9; row++) {
                    List<String> tokens = new ArrayList<>();
                    for (int column = 0; column < 9; column++) {
                        int slot = row * 9 + column;
                        var item = holder.items().get(slot);
                        tokens.add(slot == 0 ? "HLP" : slot == 4 ? "INF" : slot == 8 ? "CLS" : item.button() != null ? item.button().action() + ":" + item.button().argument() : "---");
                    }
                    System.out.println(String.join(" ", tokens));
                }
            }
        }
    }
    private static String configuredLine(ArcadeGame.Type type, Rules rules) {
        String key = "game.arcade.setting." + type.name().toLowerCase(java.util.Locale.ROOT);
        return switch (type) {
            case SICBO -> Lang.text(key, rules.sicboNormalPay(), rules.sicboTriplePay());
            case MINES -> Lang.text(key, rules.minesCount(), rules.minesMaxReveals(), rules.minesReturnPercent());
            case SCRATCH -> Lang.text(key);
            case PRESSDICE -> Lang.text(key, rules.pressDiceRounds(), rules.pressDiceMaxRolls());
            case MEMORY -> Lang.text(key, rules.memoryPairs(), rules.memoryAttemptLimit());
            case VOYAGE -> Lang.text(key, rules.voyageLength(), rules.voyageRounds());
        };
    }

    private static void printLayout(ArcadeGame.Type type, int pairs) {
        int count = type.competitive() ? 4 : 1;
        var rules = new Rules(5, 48, 8, 3, 8, 96, 3, pairs, 8, 2, 30);
        var config = new ArcadeConfig(true, 30, 200, 80, rules);
        var game = ArcadeGames.create(type, count, 42, rules, 0);
        var snapshot = game.snapshot(0);
        var names = java.util.stream.IntStream.range(0, count).mapToObj(index -> "Player " + (index + 1)).toList();
        var round = new ArcadeService.RoundView(UUID.randomUUID(), snapshot, names, List.of(), false, "");
        var holder = ArcadeGui.compose(view(type, config, CurrencyIcon.VANILLA, List.of(), Set.of(), round, true), UUID.randomUUID(), 1234.5);
        var layout = ArcadeGui.layout(type, snapshot.cells());
        System.out.println("GUI slot recipe (not a client screenshot): " + type + (type == ArcadeGame.Type.MEMORY ? " / " + pairs * 2 + " cards" : ""));
        for (int row = 0; row < 6; row++) {
            List<String> tokens = new ArrayList<>();
            for (int col = 0; col < 9; col++) {
                int slot = row * 9 + col;
                int index = cellIndexAt(layout, slot);
                var item = holder.items().get(slot);
                tokens.add(index >= 0 ? String.format("C%02d", index) : slot == 0 ? "HLP" : slot == 4 ? "INF" : slot == 8 ? "CLS"
                    : layout.seats().contains(slot) && item != null ? "SE" + layout.seats().indexOf(slot)
                    : layout.voyage().contains(slot) && item != null ? "VO" + layout.voyage().indexOf(slot)
                    : slot == layout.back() ? "STA" : item != null && item.button() != null ? "ACT" : item == null ? "---" : "DEC");
            }
            System.out.println(String.join(" ", tokens));
        }
    }

    private static int cellIndexAt(ArcadeGui.Layout layout, int slot) {
        return layout.cells().entrySet().stream().filter(entry -> entry.getValue() == slot).map(Map.Entry::getKey).findFirst().orElse(-1);
    }

    private static void immutable(Runnable operation) {
        try { operation.run(); }
        catch (UnsupportedOperationException expected) { checks++; return; }
        throw new AssertionError("Expected immutable GUI snapshot");
    }

    private static void rejects(Runnable operation) {
        try { operation.run(); }
        catch (IllegalArgumentException | ArithmeticException expected) { checks++; return; }
        throw new AssertionError("Expected invalid configuration or amount to be rejected");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
