package com.minevegascasino.plugin.i18n;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** Explicit resource inventory; never follows arbitrary user-controlled paths. */
public final class LanguageFiles {
    public static final List<String> MODULES = List.of("commands.yml", "admin.yml", "shop.yml", "machines.yml",
        "diagnostics.yml", "common.yml", "games/slot.yml", "games/wheel.yml", "games/derby.yml",
        "games/plinko.yml", "games/roulette.yml", "games/blackjack.yml", "games/poker.yml",
        "games/arcade.yml", "games/sicbo.yml", "games/mines.yml", "games/scratch.yml",
        "games/pressdice.yml", "games/memory.yml", "games/voyage.yml");
    private LanguageFiles() {}

    public static String module(String key) {
        if (key.equals("messages.prefix") || key.equals("prefix") || key.startsWith("language.")) return "";
        if (key.startsWith("admin.") || key.startsWith("command.admin.") || key.startsWith("debug.")) return "admin.yml";
        if (key.startsWith("command.")) return "commands.yml";
        if (key.startsWith("shop.") || key.startsWith("hardening.editor.") || key.startsWith("hardening.shop.")) return "shop.yml";
        if (key.startsWith("machine.") || key.startsWith("symbols.")) return "machines.yml";
        if (key.startsWith("service.") || key.startsWith("diagnostics.") || key.startsWith("config.warning.")) return "diagnostics.yml";
        if (key.startsWith("poker.")) return "games/poker.yml";
        if (key.startsWith("blackjack.")) return "games/blackjack.yml";
        for (String game : List.of("slot", "wheel", "derby", "plinko", "roulette", "blackjack",
            "arcade", "sicbo", "mines", "scratch", "pressdice", "memory", "voyage")) {
            if (key.startsWith("game." + game + ".")) return "games/" + game + ".yml";
        }
        return "common.yml";
    }

    public static List<String> resources(String code) {
        var paths = new java.util.ArrayList<String>();
        paths.add("lang/" + code + ".yml");
        MODULES.forEach(module -> paths.add("lang/" + code + "/" + module));
        return List.copyOf(paths);
    }

    public static Map<String, String> bundled(String code) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String resource : resources(code)) {
            try (var stream = LanguageFiles.class.getClassLoader().getResourceAsStream(resource)) {
                if (stream == null) throw new IOException("Missing resource " + resource);
                var values = read(new InputStreamReader(stream, StandardCharsets.UTF_8));
                merge(result, values, resource);
            } catch (IOException | InvalidConfigurationException ex) {
                throw new IllegalStateException("Invalid language resource " + resource, ex);
            }
        }
        return Map.copyOf(result);
    }

    private static boolean obsoleteStock(String code, String key, String value) {
        // Compatibility fingerprints, not display text: do not migrate the old one-pass betting rules.
        Map<String, String> old = code.equals("zh_CN") ? Map.of(
            "poker.lobby.rules.turn", "&8· &7翻三张公共牌，轮到你选「跟注」或「弃牌」",
            "poker.lobby.rules.call", "&8· &7跟注再押一份底注，弃牌就退出这把",
            "poker.lobby.rules.seat", "&8· &7点座位入座，&f入座不扣钱",
            "poker.lobby.seat_card.waiting", "&7已入座，等开局",
            "poker.round.gui.action_hint", "&7点跟注 / 弃牌继续") : Map.of(
            "poker.lobby.rules.turn", "&8· &7Three community cards are revealed. On your turn, call or fold.",
            "poker.lobby.rules.call", "&8· &7Calling costs one more ante. Folding ends your hand.",
            "poker.lobby.rules.seat", "&8· &7Select a seat to join. &fTaking a seat is free.",
            "poker.lobby.seat_card.waiting", "&7Seated and waiting for the deal",
            "poker.round.gui.action_hint", "&7Select Call or Fold to continue.");
        return value.equals(old.get(key));
    }

    public static void prepare(Path folder, String code, String oldConfigPrefix) throws IOException, InvalidConfigurationException {
        Path main = checked(folder, "lang/" + code + ".yml");
        Map<String, String> old = Files.exists(main) ? readFile(main) : Map.of();
        boolean legacy = Files.exists(main) && !isModularMain(main);
        if (legacy) {
            Path backup = main.resolveSibling(code + ".yml.pre-modules.bak");
            if (!Files.exists(backup)) Files.copy(main, backup);
        }
        // Prepare every module before replacing the old main file. Interrupted migration is retryable.
        for (String resource : resources(code)) {
            if (resource.equals("lang/" + code + ".yml")) continue;
            Path target = checked(folder, resource);
            Map<String, String> existing = Files.exists(target) ? readFile(target) : Map.of();
            Map<String, String> values = new LinkedHashMap<>(existing);
            if (legacy) old.forEach((key, value) -> {
                if (!obsoleteStock(code, key, value) && resource.equals("lang/" + code + "/" + module(key))) values.putIfAbsent(key, value);
            });
            if (!Files.exists(target)) {
                Map<String, String> defaults = bundledResource(resource);
                defaults.forEach(values::putIfAbsent);
                write(target, values, false);
            } else if (!values.equals(existing)) write(target, values, false);
        }
        if (!Files.exists(main) || legacy) {
            Map<String, String> values = new LinkedHashMap<>(bundledResource("lang/" + code + ".yml"));
            old.forEach((key, value) -> { if (module(key).isEmpty()) values.put(key, value); });
            String prefix = old.getOrDefault("messages.prefix", values.get("messages.prefix"));
            if (oldConfigPrefix != null && !oldConfigPrefix.equals(bundled("zh_CN").get("messages.prefix"))) prefix = oldConfigPrefix;
            values.put("messages.prefix", prefix);
            write(main, values, true);
        }
    }

    private static boolean isModularMain(Path file) throws IOException, InvalidConfigurationException {
        var yaml = new YamlConfiguration();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) { yaml.load(reader); }
        return yaml.isString("prefix");
    }

    public static Map<String, String> readFile(Path file) throws IOException, InvalidConfigurationException {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) { return read(reader); }
    }

    private static Map<String, String> bundledResource(String resource) throws IOException, InvalidConfigurationException {
        try (var stream = LanguageFiles.class.getClassLoader().getResourceAsStream(resource)) {
            if (stream == null) throw new IOException("Missing resource " + resource);
            return read(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
    }

    private static Map<String, String> read(Reader reader) throws IOException, InvalidConfigurationException {
        var yaml = new YamlConfiguration();
        yaml.load(reader);
        Map<String, String> values = new LinkedHashMap<>();
        for (var entry : yaml.getValues(true).entrySet()) {
            if (entry.getValue() instanceof String value) {
                String key = entry.getKey().equals("prefix") ? "messages.prefix" : entry.getKey();
                if (values.putIfAbsent(key, value) != null) throw new InvalidConfigurationException("Duplicate language key " + key);
            } else if (!(entry.getValue() instanceof org.bukkit.configuration.ConfigurationSection)) {
                throw new InvalidConfigurationException("Language value must be text: " + entry.getKey());
            }
        }
        return values;
    }

    public static void merge(Map<String, String> target, Map<String, String> incoming, String resource) {
        for (String key : incoming.keySet()) {
            if (target.containsKey(key)) throw new IllegalStateException("Duplicate language key " + key + " in " + resource);
        }
        target.putAll(incoming);
    }

    private static Path checked(Path folder, String resource) throws IOException {
        Path target = folder.resolve(resource);
        for (Path part = target; part != null && part.startsWith(folder); part = part.getParent()) {
            if (Files.isSymbolicLink(part)) throw new IOException("Language symlink is not supported: " + part);
        }
        return target;
    }

    private static void write(Path target, Map<String, String> values, boolean main) throws IOException {
        var yaml = new YamlConfiguration();
        if (main) yaml.set("prefix", values.getOrDefault("messages.prefix", ""));
        values.forEach((key, value) -> { if (!main || !key.equals("messages.prefix")) yaml.set(key, value); });
        Files.createDirectories(target.getParent());
        Path pending = Files.createTempFile(target.getParent(), ".language-", ".tmp");
        try {
            Files.writeString(pending, (main ? "# Message prefix / 消息前缀：在这里修改\n" : "") + yaml.saveToString(), StandardCharsets.UTF_8);
            try { Files.move(pending, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (java.nio.file.AtomicMoveNotSupportedException ex) { Files.move(pending, target, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(pending); }
    }
}
