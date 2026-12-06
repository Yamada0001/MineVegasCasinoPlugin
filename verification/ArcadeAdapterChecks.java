package com.minevegascasino.plugin.games.arcade;

import com.minevegascasino.plugin.command.SlotCommands;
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
        for (ArcadeGame.Type type : ArcadeGame.Type.values()) {
            Machine.Kind kind = Machine.Kind.valueOf(type.name());
            check(ArcadeService.supports(kind), "New type missing interaction route");
            check(SlotCommands.gameType(kind.key()).name().equals(type.name()), "New type missing command route");
            check(Lang.has("machine.kind." + kind.key()), "New type missing translated name");
        }
        System.out.println("ArcadeAdapterChecks: " + checks + " config, amounts, view queue and language checks passed");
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
