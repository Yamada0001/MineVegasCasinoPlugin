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
        guiSettings();
        legacyHeaders(args.length == 0 ? Path.of(".") : Path.of(args[0]));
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
    private static void guiSettings() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        SlotConfig config = new SlotConfig();
        readGuiSettings(config, yaml);
        check(config.betIcons.isEmpty() && config.betIcon(50).equals(config.currencyIcon), "Missing tiers must inherit global currency");
        check(config.dealIcon.equals(config.currencyIcon), "Missing deal settings must retain old currency appearance");
        List<Material> dyes = List.of(Material.YELLOW_DYE, Material.LIGHT_BLUE_DYE, Material.LIME_DYE);
        for (int index = 0; index < 3; index++) {
            check(config.sicboIcons.get(index).material() == dyes.get(index) && config.sicboIcons.get(index).modelId().isEmpty(),
                "Sicbo must default to vanilla dyes in small/big/triple order");
        }
        yaml.set("gui.currency-item.material", "GOLD_INGOT");
        yaml.set("gui.currency-item.item-model", "custom:global_coin");
        readGuiSettings(config, yaml);
        check(config.betIcon(17).equals(config.currencyIcon) && config.dealIcon.equals(config.currencyIcon), "Old custom currency compatibility lost");
        check(config.sicboIcons.stream().allMatch(icon -> icon.modelId().isEmpty()), "Global currency model leaked into Sicbo defaults");
        for (int amount : new int[] {1, 10, 50, 100, 500, 1000, 12345, Integer.MAX_VALUE}) {
            yaml.set("gui.bet-items." + amount + ".material", "DIAMOND");
        }
        yaml.set("gui.bet-items.50.item-model", "custom:chips/fifty");
        yaml.set("gui.bet-items.100.item-model", "");
        yaml.set("gui.deal-item.material", "ENDER_EYE");
        String[] choices = {"small", "big", "triple"};
        for (String choice : choices) yaml.set("gui.sicbo-items." + choice + ".item-model", PREFIX + "sicbo/bet_" + choice);
        String before = yaml.saveToString();
        readGuiSettings(config, yaml);
        check(before.equals(yaml.saveToString()), "GUI parsing changed the original YAML");
        for (int amount : new int[] {1, 10, 50, 100, 500, 1000, 12345, Integer.MAX_VALUE}) {
            check(config.betIcon(amount).material() == Material.DIAMOND, "Positive custom amount not supported: " + amount);
        }
        check(config.betIcon(50).modelId().equals("custom:chips/fifty"), "Custom tier model ignored");
        check(config.betIcon(10).modelId().isEmpty() && config.betIcon(100).modelId().isEmpty(), "Absent or empty model inherited global model");
        check(config.betIcon(17).equals(config.currencyIcon), "Unconfigured amount did not fall back");
        check(config.dealIcon.material() == Material.ENDER_EYE && config.dealIcon.modelId().isEmpty(), "Deal material inherited global model");
        for (int index = 0; index < 3; index++) check(config.sicboIcons.get(index).modelId().equals(PREFIX + "sicbo/bet_" + choices[index]), "Explicit Sicbo model ignored");
        var betSnapshot = config.betIcons;
        var sicboSnapshot = config.sicboIcons;
        var dealSnapshot = config.dealIcon;
        try {
            betSnapshot.put(7, config.currencyIcon);
            throw new AssertionError("Bet icon map is mutable");
        } catch (UnsupportedOperationException expectedException) { checks++; }
        try {
            sicboSnapshot.set(0, config.currencyIcon);
            throw new AssertionError("Sicbo icon list is mutable");
        } catch (UnsupportedOperationException expectedException) { checks++; }
        yaml.set("gui.bet-items.50.item-model", "");
        yaml.set("gui.sicbo-items.small.item-model", "");
        yaml.set("gui.deal-item.item-model", "custom:deal");
        readGuiSettings(config, yaml);
        check(config.betIcon(50).modelId().isEmpty() && config.sicboIcons.get(0).modelId().isEmpty(), "Reload did not restore vanilla appearance");
        check(!betSnapshot.get(50).modelId().isEmpty() && !sicboSnapshot.get(0).modelId().isEmpty() && dealSnapshot.modelId().isEmpty(),
            "Reload mutated issued icon snapshots");
        check(config.dealIcon.modelId().equals("custom:deal"), "Custom deal model ignored");
        for (String amount : List.of("0", "-1", "01", "bad", "2147483648")) {
            yaml.set("gui.bet-items." + amount + ".material", "EMERALD");
            readGuiSettings(config, yaml);
            check(config.betIcons.size() == 8 && !config.warnings.isEmpty(), "Invalid bet amount accepted or not explained: " + amount);
        }
        for (String material : List.of("AIR", "CAVE_AIR", "VOID_AIR", "LEGACY_GOLD_INGOT", "WATER", "bad", "")) {
            for (String path : List.of("gui.bet-items.10", "gui.deal-item", "gui.sicbo-items.small")) {
                yaml.set(path + ".material", material);
                readGuiSettings(config, yaml);
                SlotConfig.CurrencyIcon icon = path.contains("bet-items") ? config.betIcon(10) : path.contains("deal-item") ? config.dealIcon : config.sicboIcons.get(0);
                check(icon.material() == (path.contains("sicbo") ? Material.YELLOW_DYE : Material.GOLD_INGOT), "Invalid icon material did not fall back: " + path);
                check(config.warnings.stream().anyMatch(warning -> warning.contains(path) && warning.contains(material)), "Material warning lost its config path");
            }
        }
        for (String model : List.of("bad", "custom:Upper", "custom:bad path")) {
            for (String path : List.of("gui.bet-items.10", "gui.deal-item", "gui.sicbo-items.small")) yaml.set(path + ".item-model", model);
            readGuiSettings(config, yaml);
            check(config.betIcon(10).modelId().isEmpty() && config.dealIcon.modelId().isEmpty() && config.sicboIcons.get(0).modelId().isEmpty(), "Invalid custom model accepted");
        }
        yaml.set("gui.bet-items.10", "not a section");
        readGuiSettings(config, yaml);
        check(config.betIcon(10).equals(config.currencyIcon), "Malformed tier entry did not fall back");
        yaml.set("gui.bet-items", "not a section");
        readGuiSettings(config, yaml);
        check(config.betIcons.isEmpty(), "Malformed bet map retained old entries");
        yaml.set("gui", null);
        readGuiSettings(config, yaml);
        check(config.betIcons.isEmpty() && config.dealIcon.equals(config.currencyIcon), "Reload without settings retained stale GUI icons");
        try (var input = ArcadeIconChecks.class.getClassLoader().getResourceAsStream("config.yml")) {
            if (input == null) throw new AssertionError("Missing packaged config.yml");
            yaml.load(new java.io.InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8));
        }
        before = yaml.saveToString();
        readGuiSettings(config, yaml);
        Material[] expected = {Material.AMETHYST_SHARD, Material.LAPIS_LAZULI, Material.IRON_INGOT, Material.GOLD_INGOT, Material.DIAMOND};
        int[] tiers = {10, 50, 100, 500, 1000};
        for (int index = 0; index < tiers.length; index++) check(config.betIcon(tiers[index]).material() == expected[index]
            && config.betIcon(tiers[index]).modelId().isEmpty(), "Shipped per-tier example disagrees with parser");
        check(config.dealIcon.material() == Material.ENDER_EYE && config.dealIcon.modelId().isEmpty(), "Shipped deal defaults changed");
        check(before.equals(yaml.saveToString()), "Loading shipped GUI defaults mutated YAML");
        YamlConfiguration oldConfig = new YamlConfiguration();
        oldConfig.set("gui.currency-item.material", "EMERALD");
        oldConfig.set("gui.currency-item.item-model", "custom:old_coin");
        oldConfig.setDefaults(yaml);
        readGuiSettings(config, oldConfig);
        check(config.betIcons.isEmpty() && config.betIcon(10).equals(config.currencyIcon) && config.dealIcon.equals(config.currencyIcon),
            "Attached bundled defaults silently opted old config into new icons");
        oldConfig.set("gui.bet-items.10.material", "DIAMOND");
        oldConfig.options().copyDefaults(true);
        readGuiSettings(config, oldConfig);
        check(config.betIcons.size() == 1 && config.betIcon(10).material() == Material.DIAMOND && config.betIcon(50).equals(config.currencyIcon),
            "Defaulted bet map inserted unconfigured amount icons");
        check(config.betIcon(10).modelId().isEmpty(), "Defaulted model overwrote explicit vanilla material");
        YamlConfiguration modelDefaults = new YamlConfiguration();
        List<String> iconPaths = List.of("gui.bet-items.10", "gui.deal-item", "gui.sicbo-items.small", "gui.sicbo-items.big", "gui.sicbo-items.triple");
        for (String path : iconPaths) {
            modelDefaults.set(path + ".material", "GOLD_INGOT");
            modelDefaults.set(path + ".item-model", "custom:default_model");
        }
        for (boolean copyDefaults : new boolean[] {false, true}) {
            YamlConfiguration explicitIcons = new YamlConfiguration();
            explicitIcons.set("gui.currency-item.material", "EMERALD");
            for (String path : iconPaths) explicitIcons.set(path + ".material", "DIAMOND");
            explicitIcons.setDefaults(modelDefaults);
            explicitIcons.options().copyDefaults(copyDefaults);
            readGuiSettings(config, explicitIcons);
            List<SlotConfig.CurrencyIcon> icons = List.of(config.betIcon(10), config.dealIcon,
                config.sicboIcons.get(0), config.sicboIcons.get(1), config.sicboIcons.get(2));
            for (SlotConfig.CurrencyIcon icon : icons) {
                check(icon.material() == Material.DIAMOND && icon.modelId().isEmpty(),
                    "Bundled nonempty model overrode material-only section; copyDefaults=" + copyDefaults);
            }
            for (String path : iconPaths) {
                explicitIcons.set(path + ".material", null);
                explicitIcons.set(path + ".item-model", "custom:chosen_model");
            }
            readGuiSettings(config, explicitIcons);
            icons = List.of(config.betIcon(10), config.dealIcon,
                config.sicboIcons.get(0), config.sicboIcons.get(1), config.sicboIcons.get(2));
            List<Material> fallbacks = List.of(Material.EMERALD, Material.EMERALD, Material.YELLOW_DYE, Material.LIGHT_BLUE_DYE, Material.LIME_DYE);
            for (int index = 0; index < icons.size(); index++) {
                check(icons.get(index).material() == fallbacks.get(index) && icons.get(index).modelId().equals("custom:chosen_model"),
                    "Bundled material overrode model-only section; copyDefaults=" + copyDefaults);
            }
        }
    }

    private static void legacyHeaders(Path root) throws Exception {
        Path games = root.resolve("src/main/java/com/minevegascasino/plugin/games");
        for (String file : List.of("slot/SlotGui.java", "wheel/WheelGui.java", "blackjack/BlackjackGui.java", "derby/DerbyGui.java",
                "plinko/PlinkoGui.java", "roulette/RouletteGui.java", "poker/PokerGui.java", "poker/PokerLobby.java")) {
            String source = Files.readString(games.resolve(file)).replace("\r\n", "\n");
            check(source.contains("Material.BOOK") && source.contains("Lang.text(\"game.common.how-to\")"), "Missing consistent how-to header: " + file);
            check(source.contains("setItem(4,") || source.contains("setItem(\n         4,"), "Missing centered game header: " + file);
            check(source.contains("setItem(8,") && source.contains("RankGui.addEntry("), "Close/ranking header changed: " + file);
            check(source.contains(".betIcon(") && !source.contains("betButton(var3.currencyIcon") && !source.contains("betButton(var9.currencyIcon"), "Tier button bypasses config: " + file);
            check(source.contains("balance\"") && source.contains("bet-hint\""), "Balance/bet hints missing: " + file);
        }
        String lobby = Files.readString(games.resolve("poker/PokerLobby.java"));
        check(lobby.contains("createInventory(var4, 45,") && lobby.contains("new int[]{11, 13, 15}") && lobby.contains("setItem(40, var26"),
            "Multiplayer seats or deal slot changed");
        check(lobby.contains("currencyItem(var9.dealIcon") && lobby.contains("Material.GRAY_CONCRETE"), "Deal/disabled icon contract missing");
        for (String file : List.of("blackjack/BlackjackGui.java", "poker/PokerGui.java", "poker/PokerRound.java")) {
            String source = Files.readString(games.resolve(file));
            String turn = source.substring(source.indexOf("public static void openTurn("), source.indexOf("openInventory", source.indexOf("public static void openTurn(")));
            check(turn.contains("setItem(0, WheelGui.item(Material.BOOK, Lang.text(\"game.common.how-to\")"), "Active hand lost first-slot help: " + file);
            check(turn.contains("setItem(4, WheelGui.item(Material.SUNFLOWER,"), "Active hand lost centered game/status header: " + file);
        }
    }

    private static void readGuiSettings(SlotConfig config, YamlConfiguration yaml) throws Exception {
        var parser = SlotConfig.class.getDeclaredMethod("loadGuiIcons", FileConfiguration.class, Predicate.class);
        parser.setAccessible(true);
        config.warnings.clear();
        parser.invoke(config, yaml, itemCapability());
    }

    private static Predicate<Material> itemCapability() {
        Set<Material> items = Set.of(Material.GOLD_NUGGET, Material.GOLD_INGOT, Material.EMERALD, Material.DIAMOND,
            Material.IRON_INGOT, Material.LAPIS_LAZULI, Material.AMETHYST_SHARD, Material.ENDER_EYE,
            Material.YELLOW_DYE, Material.LIGHT_BLUE_DYE, Material.LIME_DYE);
        return material -> items.contains(material) || material.name().startsWith("LEGACY_");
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
