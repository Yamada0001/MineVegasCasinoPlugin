package com.minevegascasino.plugin.games.arcade;

import com.minevegascasino.plugin.games.arcade.core.Rules;
import java.io.File;
import java.io.IOException;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/** Separate defaults keep existing server config.yml files untouched. */
public record ArcadeConfig(boolean enabled, int turnSeconds, int singleWinPercent,
                           int multiplayerReturnPercent, Rules rules, ArcadeVisualSettings visuals) {
    public ArcadeConfig {
        if (turnSeconds < 5 || turnSeconds > 300 || singleWinPercent < 0 || singleWinPercent > 10_000
            || multiplayerReturnPercent < 0 || multiplayerReturnPercent > 100 || rules == null || visuals == null) {
            throw new IllegalArgumentException("Invalid arcade timing, payout or visual configuration");
        }
    }

    public ArcadeConfig(boolean enabled, int turnSeconds, int singleWinPercent,
                        int multiplayerReturnPercent, Rules rules) {
        this(enabled, turnSeconds, singleWinPercent, multiplayerReturnPercent, rules, ArcadeVisualSettings.defaults());
    }

    public static ArcadeConfig defaults() {
        return new ArcadeConfig(true, 30, 200, 80, Rules.defaults());
    }

    public static ArcadeConfig load(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "games.yml");
        if (!file.exists()) plugin.saveResource("games.yml", false);
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
        } catch (IOException | InvalidConfigurationException ex) {
            throw new IllegalStateException("Cannot load games.yml", ex);
        }
        return from(yaml);
    }

    public static ArcadeConfig from(YamlConfiguration yaml) {
        ArcadeVisualSettings visuals = new ArcadeVisualSettings(bool(yaml, "visuals.models", true),
            bool(yaml, "visuals.gui-icons", true), bool(yaml, "visuals.animations", true),
            integer(yaml, "visuals.result-display-ticks", 40));
        Rules rules = new Rules(integer(yaml, "pressdice.rounds", 5), integer(yaml, "memory.max-attempts", 48),
            integer(yaml, "voyage.max-rounds", 8), integer(yaml, "mines.count", 3),
            integer(yaml, "mines.max-reveals", 8), integer(yaml, "mines.return-percent", 96),
            integer(yaml, "pressdice.max-rolls", 3), integer(yaml, "memory.pairs", 8),
            integer(yaml, "voyage.length", 8), integer(yaml, "sicbo.normal-pay", 2),
            integer(yaml, "sicbo.triple-pay", 30));
        return new ArcadeConfig(bool(yaml, "enabled", true), integer(yaml, "turn-seconds", 30),
            integer(yaml, "single-win-percent", 200), integer(yaml, "multiplayer-return-percent", 80), rules, visuals);
    }

    private static boolean bool(YamlConfiguration yaml, String path, boolean fallback) {
        if (!yaml.contains(path)) return fallback;
        if (!yaml.isBoolean(path)) throw new IllegalArgumentException("games.yml " + path + " must be boolean");
        return yaml.getBoolean(path);
    }

    private static int integer(YamlConfiguration yaml, String path, int fallback) {
        if (!yaml.contains(path)) return fallback;
        if (!yaml.isInt(path)) throw new IllegalArgumentException("games.yml " + path + " must be an integer");
        return yaml.getInt(path);
    }
}
