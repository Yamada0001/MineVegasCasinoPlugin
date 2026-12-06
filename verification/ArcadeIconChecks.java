package com.minevegascasino.plugin.games.arcade;

import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Action;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Cell;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import net.kyori.adventure.key.Key;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import java.util.List;
import org.bukkit.configuration.file.FileConfiguration;
import java.util.function.Predicate;

/** Serverless icon mappings and resource contracts; does not claim live-client rendering. */
public final class ArcadeIconChecks {
    private static final String PREFIX = "minevegascasino:arcade/";
    private static int checks;
    private ArcadeIconChecks() {}

    public static void main(String[] args) throws Exception {
        inventory(args.length == 0 ? Path.of(".") : Path.of(args[0]));
        cells();
        actions();
        buttons();
        currencySettings();
        // No Bukkit item factory is available here. These are null/no-op entry guards only.
        check(ArcadeIcons.apply(null, PREFIX + "common/roll", false) == null, "Disabled null input changed");
        check(ArcadeIcons.apply(null, PREFIX + "not-shipped", true) == null, "Unknown null input changed");
        System.out.println("ArcadeIconChecks: " + checks + " serverless icon, public-state and asset checks passed");
    }

    private static void inventory(Path root) throws Exception {
        Set<String> expected = new HashSet<>();
        add(expected, "common", "arrow_back bank chip_gold chip_green chip_ivory chip_red die_1 die_2 die_3 die_4 die_5 die_6 loss ready roll waiting win");
        add(expected, "memory", "card_back emblem matched pair_0 pair_1 pair_2 pair_3 pair_4 pair_5 pair_6 pair_7 pair_8 pair_9 pair_10 pair_11");
        add(expected, "mines", "cashed covered emblem gem mine safe");
        add(expected, "pressdice", "bust crown emblem score_banked turn");
        add(expected, "scratch", "emblem prize_0 prize_1 prize_2 prize_5 prize_20 prize_100 scratch_layer ticket_open ticket_sealed");
        add(expected, "sicbo", "bet_big bet_small bet_triple cup emblem");
        add(expected, "voyage", "active dock emblem finish retired risk_route safe_route ship storm treasure");
        check(expected.size() == 68 && ArcadeIcons.allIds().equals(expected), "Exact 68-icon whitelist changed");
        try {
            ArcadeIcons.allIds().add(PREFIX + "not-shipped");
            throw new AssertionError("Icon whitelist is mutable");
        } catch (UnsupportedOperationException expectedException) { checks++; }
        for (String id : expected) check(Key.key(id).asString().equals(id), "Invalid namespaced item-model ID");
        Path assets = root.resolve("resourcepack/assets/minevegascasino");
        if (!Files.isDirectory(assets)) assets = root.resolve("artwork/ce-six-games/output/addon/MineVegasCasinoPlugin/resourcepack/assets/minevegascasino");
        if (!Files.isDirectory(assets)) {
            System.out.println("ArcadeIconChecks: external CE assets are on ceres; plugin mappings are checked independently");
            return;
        }
        Set<String> files = new HashSet<>();
        try (var paths = Files.walk(assets.resolve("items/arcade"))) {
            for (Path file : paths.filter(path -> path.toString().endsWith(".json")).toList()) {
                String relative = assets.resolve("items/arcade").relativize(file).toString().replace('\\', '/');
                files.add(PREFIX + relative.substring(0, relative.length() - 5));
            }
        }
        check(files.equals(expected), "Shipped item-model inventory disagrees with exact whitelist");
        for (String id : expected) {
            String path = id.substring(PREFIX.length());
            String itemModel = Files.readString(assets.resolve("items/arcade/" + path + ".json"));
            check(itemModel.contains("\"minevegascasino:item/arcade/" + path + "\""), "Wrong icon model binding: " + path);
            Path modelFile = assets.resolve("models/item/arcade/" + path + ".json");
            check(Files.isRegularFile(modelFile), "Missing icon model: " + path);
            check(Files.readString(modelFile).contains("\"roulettecasino:block/arcade/icons/" + path + "\""), "Wrong icon texture binding: " + path);
            check(Files.isRegularFile(assets.resolveSibling("roulettecasino").resolve("textures/block/arcade/icons/" + path + ".png")), "Missing icon texture: " + path);
        }
    }


    private static void add(Set<String> ids, String group, String states) {
        for (String state : states.split(" ")) ids.add(PREFIX + group + "/" + state);
    }

    private static void cells() {
        for (Type type : Type.values()) {
            String covered = switch (type) {
                case MINES -> "mines/covered";
                case MEMORY -> "memory/card_back";
                case SCRATCH -> "scratch/ticket_sealed";
                case SICBO, PRESSDICE -> "common/waiting";
                case VOYAGE -> null;
            };
            for (String privateSymbol : new String[] {"?", "MINE", "PAIR_11", "PRIZE_100", "FUTURE"}) {
                mapped(ArcadeIcons.cellId(type, new Cell(0, privateSymbol, false, false)), covered);
            }
            check(ArcadeIcons.cellId(type, new Cell(0, "FUTURE", true, false)) == null, "Unknown public symbol did not fall back");
            check(ArcadeIcons.cellId(type, new Cell(0, "../../mine", true, false)) == null, "Untrusted symbol became a model path");
        }
        for (int die = 1; die <= 6; die++) {
            mapped(ArcadeIcons.cellId(Type.SICBO, new Cell(0, "" + die, true, false)), "common/die_" + die);
            mapped(ArcadeIcons.cellId(Type.PRESSDICE, new Cell(0, "" + die, true, false)), "common/die_" + die);
        }
        for (int pair = 0; pair < 12; pair++) {
            mapped(ArcadeIcons.cellId(Type.MEMORY, new Cell(pair, "PAIR_" + pair, true, false)), "memory/pair_" + pair);
            mapped(ArcadeIcons.cellId(Type.MEMORY, new Cell(pair, "PAIR_" + pair, true, true)), "memory/matched");
        }
        for (int filler = 0; filler < 9; filler++) {
            mapped(ArcadeIcons.cellId(Type.SCRATCH, new Cell(filler, "FILLER_" + filler, true, false)), "memory/pair_" + filler);
        }
        for (int prize : new int[] {0, 1, 2, 5, 20, 100}) {
            mapped(ArcadeIcons.cellId(Type.SCRATCH, new Cell(0, "PRIZE_" + prize, true, false)), "scratch/prize_" + prize);
        }
        mapped(ArcadeIcons.cellId(Type.MINES, new Cell(0, "MINE", true, false)), "mines/mine");
        mapped(ArcadeIcons.cellId(Type.MINES, new Cell(0, "SAFE", true, false)), "mines/safe");
        for (String invalid : new String[] {"PAIR_-1", "PAIR_12", "PAIR_00", "PAIR_bad", "FILLER_9", "FILLER_08", "PRIZE_3", "PRIZE_020", "7"}) {
            for (Type type : Type.values()) {
                check(ArcadeIcons.cellId(type, new Cell(0, invalid, true, false)) == null, "Out-of-contract symbol accepted: " + invalid);
            }
        }
        check(ArcadeIcons.cellId(null, new Cell(0, "?", false, false)) == null, "Null type did not fall back");
        check(ArcadeIcons.cellId(Type.MINES, null) == null, "Null cell did not fall back");
    }

    private static void actions() {
        mapped(ArcadeIcons.actionId(Action.ROLL), "common/roll");
        mapped(ArcadeIcons.actionId(Action.BANK), "pressdice/score_banked");
        mapped(ArcadeIcons.actionId(Action.CASH_OUT), "mines/cashed");
        mapped(ArcadeIcons.actionId(Action.SAFE), "voyage/safe_route");
        mapped(ArcadeIcons.actionId(Action.RISK), "voyage/risk_route");
        mapped(ArcadeIcons.actionId(Action.DOCK), "voyage/dock");
        check(ArcadeIcons.actionId(Action.REVEAL) == null && ArcadeIcons.actionId(null) == null, "Untyped action got an invented model");
    }

    private static void buttons() {
        Set<String> seatIcons = new HashSet<>();
        for (Type type : Type.values()) {
            mapped(ArcadeIcons.buttonId(type, "emblem", 0), type.name().toLowerCase(java.util.Locale.ROOT) + "/emblem");
            for (String role : new String[] {"bet", "solo", "join", "ready", "leave", "multi", "start", "close", "back", "waiting",
                "roll", "bank", "cash-out", "safe", "risk", "dock"}) {
                String id = ArcadeIcons.buttonId(type, role, 0);
                check(id != null && ArcadeIcons.allIds().contains(id), "Unmapped GUI role: " + role);
            }
            for (int seat = 0; seat < 4; seat++) {
                String id = ArcadeIcons.buttonId(type, "seat", seat);
                check(ArcadeIcons.allIds().contains(id), "Unmapped seat marker");
                seatIcons.add(id);
            }
            check(ArcadeIcons.buttonId(type, "FUTURE", 0) == null, "Unknown UI role did not fall back");
            check(ArcadeIcons.buttonId(type, "seat", -1) == null && ArcadeIcons.buttonId(type, "seat", 4) == null, "Invalid seat mapped");
            check(ArcadeIcons.buttonId(type, "bet", -1) == null, "Negative chip amount mapped");
        }
        check(seatIcons.size() == 4, "Seat icons are not distinct");
        mapped(ArcadeIcons.buttonId(Type.SICBO, "select", 0), "sicbo/bet_small");
        mapped(ArcadeIcons.buttonId(Type.SICBO, "select", 1), "sicbo/bet_big");
        mapped(ArcadeIcons.buttonId(Type.SICBO, "select", 2), "sicbo/bet_triple");
        check(ArcadeIcons.buttonId(Type.SICBO, "select", 3) == null, "Invalid Sicbo selection mapped");
        check(ArcadeIcons.buttonId(Type.MEMORY, "select", 0) == null, "Cross-game selection mapped");
        mapped(ArcadeIcons.buttonId(Type.MINES, "bet", 10), "common/chip_ivory");
        mapped(ArcadeIcons.buttonId(Type.MINES, "bet", 100), "common/chip_red");
        mapped(ArcadeIcons.buttonId(Type.MINES, "bet", 1000), "common/chip_green");
        mapped(ArcadeIcons.buttonId(Type.MINES, "bet", Integer.MAX_VALUE), "common/chip_gold");
        check(ArcadeIcons.buttonId(null, "close", 0) == null && ArcadeIcons.buttonId(Type.MINES, null, 0) == null,
            "Null UI role did not fall back");
    }

    private static void currencySettings() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        SlotConfig config = new SlotConfig();
        readCurrencySettings(config, yaml);
        check(config.currencyIcon.equals(SlotConfig.CurrencyIcon.VANILLA), "Currency must default to a vanilla gold nugget");
        yaml.set("gui.currency-item.material", "GOLD_INGOT");
        yaml.set("gui.currency-item.item-model", PREFIX + "common/chip_gold");
        var before = yaml.getValues(true);
        readCurrencySettings(config, yaml);
        check(config.currencyIcon.material() == Material.GOLD_INGOT, "Custom vanilla material ignored");
        check(config.currencyIcon.modelId().equals(PREFIX + "common/chip_gold"), "Custom currency model ignored");
        check(ArcadeIcons.allIds().contains(config.currencyIcon.modelId()), "Documented currency model is not shipped");
        check(yaml.getValues(true).equals(before), "Loading currency settings overwrote user configuration");
        SlotConfig.CurrencyIcon snapshot = config.currencyIcon;
        yaml.set("gui.currency-item.item-model", "");
        readCurrencySettings(config, yaml);
        check(config.currencyIcon.modelId().isEmpty(), "Removing the model must restore vanilla appearance on reload");
        check(!snapshot.modelId().isEmpty(), "Reload mutated an already issued immutable GUI snapshot");
        for (String material : List.of("AIR", "CAVE_AIR", "VOID_AIR", "LEGACY_AIR", "LEGACY_GOLD_INGOT", "WATER", "not_a_material", "")) {
            yaml.set("gui.currency-item.material", material);
            readCurrencySettings(config, yaml);
            check(config.currencyIcon.material() == Material.GOLD_NUGGET, "Invalid currency material did not fall back: " + material);
            check(config.warnings.stream().anyMatch(warning -> warning.contains(material) && warning.contains("GOLD_NUGGET")),
                "Invalid currency material was not explained");
        }
        yaml.set("gui.currency-item.material", "GOLD_NUGGET");
        for (String model : List.of("no_namespace", "minevegascasino:UpperCase", ":empty", "space:bad path", "minecraft:")) {
            yaml.set("gui.currency-item.item-model", model);
            readCurrencySettings(config, yaml);
            check(config.currencyIcon.modelId().isEmpty(), "Invalid currency model did not fall back: " + model);
            check(config.warnings.stream().anyMatch(warning -> warning.contains(model)), "Invalid model warning lost its value");
        }
        yaml.set("gui", null);
        readCurrencySettings(config, yaml);
        check(config.currencyIcon.equals(SlotConfig.CurrencyIcon.VANILLA), "Missing settings retained a previous custom icon");
        try (var input = ArcadeIconChecks.class.getClassLoader().getResourceAsStream("config.yml")) {
            if (input == null) throw new AssertionError("Missing packaged config.yml");
            yaml.load(new java.io.InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8));
        }
        readCurrencySettings(config, yaml);
        check(config.currencyIcon.equals(SlotConfig.CurrencyIcon.VANILLA), "Shipped currency defaults disagree with runtime defaults");
    }
    private static void readCurrencySettings(SlotConfig config, YamlConfiguration yaml) throws Exception {
        // This test has no Paper registry. Exercise the actual parser with an explicit item-capability fixture,
        // not a fake Minecraft server; the production overload delegates to Material.isItem on the server.
        var parser = SlotConfig.class.getDeclaredMethod("loadCurrencyIcon", FileConfiguration.class, Predicate.class);
        parser.setAccessible(true);
Predicate<Material> itemCapability = material -> material == Material.GOLD_NUGGET || material == Material.GOLD_INGOT
        || material == Material.EMERALD || material.name().startsWith("LEGACY_");
        config.warnings.clear();
        config.currencyIcon = (SlotConfig.CurrencyIcon) parser.invoke(config, yaml, itemCapability);
    }
    private static void mapped(String actual, String relative) {
        if (relative == null) check(actual == null, "Unexpected model for unsupported public state");
        else check((PREFIX + relative).equals(actual) && ArcadeIcons.allIds().contains(actual), "Wrong icon for " + relative);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
