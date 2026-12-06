package com.minevegascasino.plugin.games.arcade;

import com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Action;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Cell;
import com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Type;
import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.kyori.adventure.key.Key;
import org.bukkit.inventory.ItemStack;

/** Exact flat-icon contract; resolves only public cells and known UI states. */
public final class ArcadeIcons {
    private static final String PREFIX = "minevegascasino:arcade/";
    private static final Set<String> IDS = Stream.of(
        "common/arrow_back", "common/bank", "common/chip_gold", "common/chip_green", "common/chip_ivory", "common/chip_red",
        "common/die_1", "common/die_2", "common/die_3", "common/die_4", "common/die_5", "common/die_6",
        "common/loss", "common/ready", "common/roll", "common/waiting", "common/win",
        "memory/card_back", "memory/emblem", "memory/matched",
        "memory/pair_0", "memory/pair_1", "memory/pair_2", "memory/pair_3", "memory/pair_4", "memory/pair_5",
        "memory/pair_6", "memory/pair_7", "memory/pair_8", "memory/pair_9", "memory/pair_10", "memory/pair_11",
        "mines/cashed", "mines/covered", "mines/emblem", "mines/gem", "mines/mine", "mines/safe",
        "pressdice/bust", "pressdice/crown", "pressdice/emblem", "pressdice/score_banked", "pressdice/turn",
        "scratch/emblem", "scratch/prize_0", "scratch/prize_1", "scratch/prize_2", "scratch/prize_5",
        "scratch/prize_20", "scratch/prize_100", "scratch/scratch_layer", "scratch/ticket_open", "scratch/ticket_sealed",
        "sicbo/bet_big", "sicbo/bet_small", "sicbo/bet_triple", "sicbo/cup", "sicbo/emblem",
        "voyage/active", "voyage/dock", "voyage/emblem", "voyage/finish", "voyage/retired",
        "voyage/risk_route", "voyage/safe_route", "voyage/ship", "voyage/storm", "voyage/treasure"
    ).map(PREFIX::concat).collect(Collectors.toUnmodifiableSet());

    private ArcadeIcons() {}

    public static Set<String> allIds() { return IDS; }

    private static String id(String path) {
        String candidate = PREFIX + path;
        return IDS.contains(candidate) ? candidate : null;
    }

    /** Covered cells never consult their symbol, even if a caller supplies one. */
    public static String cellId(Type type, Cell cell) {
        if (type == null || cell == null) return null;
        if ((!cell.revealed() && !cell.matched()) || cell.symbol().equals("?")) {
            return switch (type) {
                case MINES -> id("mines/covered");
                case MEMORY -> id("memory/card_back");
                case SCRATCH -> id("scratch/ticket_sealed");
                case SICBO, PRESSDICE -> id("common/waiting");
                case VOYAGE -> null;
            };
        }
        String symbol = cell.symbol();
        return switch (type) {
            case SICBO, PRESSDICE -> symbol.matches("[1-6]") ? id("common/die_" + symbol) : null;
            case MINES -> switch (symbol) {
                case "MINE" -> id("mines/mine");
                case "SAFE" -> id("mines/safe");
                default -> null;
            };
            case MEMORY -> symbol.matches("PAIR_([0-9]|1[01])")
                ? id(cell.matched() ? "memory/matched" : "memory/pair_" + symbol.substring(5)) : null;
            case SCRATCH -> {
                if (symbol.matches("FILLER_[0-8]")) yield id("memory/pair_" + symbol.substring(7));
                yield symbol.matches("PRIZE_(0|1|2|5|20|100)") ? id("scratch/prize_" + symbol.substring(6)) : null;
            }
            case VOYAGE -> null;
        };
    }

    /** REVEAL is type-specific and is represented by its cell rather than an action button. */
    public static String actionId(Action action) {
        if (action == null) return null;
        return switch (action) {
            case ROLL -> id("common/roll");
            case BANK -> id("pressdice/score_banked");
            case CASH_OUT -> id("mines/cashed");
            case SAFE -> id("voyage/safe_route");
            case RISK -> id("voyage/risk_route");
            case DOCK -> id("voyage/dock");
            case REVEAL -> null;
        };
    }

    /** Names are internal UI roles; unknown roles and invalid selections deliberately have no model. */
    public static String buttonId(Type type, String button, int argument) {
        if (type == null || button == null) return null;
        return switch (button) {
            case "emblem" -> id(switch (type) {
                case SICBO -> "sicbo/emblem";
                case MINES -> "mines/emblem";
                case SCRATCH -> "scratch/emblem";
                case PRESSDICE -> "pressdice/emblem";
                case MEMORY -> "memory/emblem";
                case VOYAGE -> "voyage/emblem";
            });
            case "bet" -> argument < 0 ? null : id(argument <= 10 ? "common/chip_ivory"
                : argument <= 100 ? "common/chip_red" : argument <= 1000 ? "common/chip_green" : "common/chip_gold");
            case "select" -> type != Type.SICBO ? null : switch (argument) {
                case 0 -> id("sicbo/bet_small");
                case 1 -> id("sicbo/bet_big");
                case 2 -> id("sicbo/bet_triple");
                default -> null;
            };
            case "seat" -> switch (argument) {
                case 0 -> id("common/chip_ivory");
                case 1 -> id("common/chip_red");
                case 2 -> id("common/chip_green");
                case 3 -> id("common/chip_gold");
                default -> null;
            };
            case "solo" -> id("common/chip_gold");
            case "join" -> id("common/chip_green");
            case "ready" -> id("common/ready");
            case "multi", "start" -> id("common/roll");
            case "leave", "back" -> id("common/arrow_back");
            case "close" -> id("common/loss");
            case "waiting" -> id("common/waiting");
            case "roll" -> actionId(Action.ROLL);
            case "bank" -> actionId(Action.BANK);
            case "cash-out" -> actionId(Action.CASH_OUT);
            case "safe" -> actionId(Action.SAFE);
            case "risk" -> actionId(Action.RISK);
            case "dock" -> actionId(Action.DOCK);
            default -> null;
        };
    }

    /** Retains the item's material, amount, name and lore; disabled/unknown IDs are exact no-ops. */
    public static ItemStack apply(ItemStack item, String modelId, boolean enabled) {
        if (!enabled || item == null || modelId == null || !IDS.contains(modelId)) return item;
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key(modelId));
        return item;
    }
}
