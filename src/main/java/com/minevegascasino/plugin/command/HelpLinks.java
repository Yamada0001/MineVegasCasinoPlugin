package com.minevegascasino.plugin.command;

import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Suggestions only: reading help never executes a destructive command. */
public final class HelpLinks {
    private HelpLinks() {}

    public record Entry(SlotCommands.Action action, String key, String command) {}

    public static List<Entry> playerEntries(SlotCommands.Access access) {
        return permitted(access, List.of(
            new Entry(SlotCommands.Action.BET, "command.help.bet", "/slot 下注 "),
            new Entry(SlotCommands.Action.RATE, "command.help.rate", "/slot 回报率"),
            new Entry(SlotCommands.Action.STATS, "command.help.stats", "/slot 总账 "),
            new Entry(SlotCommands.Action.STATS_ME, "command.help.my-stats", "/slot 总账 我的"),
            new Entry(SlotCommands.Action.POINTS, "command.help.points", "/slot 积分")
        ));
    }

    public static List<Entry> adminEntries(SlotCommands.Access access, boolean panelPermission) {
        return permitted(access, List.of(
            new Entry(SlotCommands.Action.FACTOR, "admin.factor.help", "/slot 管理 倍率 "),
            new Entry(SlotCommands.Action.PANEL, "admin.panel.help", "/slot 管理 面板"),
            new Entry(SlotCommands.Action.CREATE, "command.help.admin-create", "/slot 管理 创建 "),
            new Entry(SlotCommands.Action.REMOVE, "command.help.admin-delete", "/slot 管理 删除 "),
            new Entry(SlotCommands.Action.RENAME, "admin.rename.help", "/slot 管理 重命名 "),
            new Entry(SlotCommands.Action.LIST, "command.help.admin-list", "/slot 管理 列表"),
            new Entry(SlotCommands.Action.ENTITIES, "command.help.admin-entities", "/slot 管理 实体 "),
            new Entry(SlotCommands.Action.DOCTOR, "command.help.admin-doctor", "/slot 管理 体检"),
            new Entry(SlotCommands.Action.DEBUG, "command.help.admin-debug", "/slot 管理 调试 "),
            new Entry(SlotCommands.Action.ODDS, "command.help.admin-odds", "/slot 管理 赔率"),
            new Entry(SlotCommands.Action.RELOAD, "command.help.admin-reload", "/slot 管理 重载"),
            new Entry(SlotCommands.Action.STATS_OTHER, "command.help.admin-player-stats", "/slot 总账 ")
        )).stream().filter(entry -> entry.action() != SlotCommands.Action.PANEL || panelPermission).toList();
    }

    public static List<Entry> pointsEntries(SlotCommands.Access access) {
        return permitted(access, List.of(
            new Entry(SlotCommands.Action.POINTS_EDIT, "command.help.admin-points-edit", "/slot 积分 编辑"),
            new Entry(SlotCommands.Action.POINTS_LOOK, "command.help.admin-points-query", "/slot 积分 查询 "),
            new Entry(SlotCommands.Action.POINTS_GIVE, "command.help.admin-points-give", "/slot 积分 发放 "),
            new Entry(SlotCommands.Action.POINTS_TAKE, "command.help.admin-points-take", "/slot 积分 扣除 "),
            new Entry(SlotCommands.Action.POINTS_SET, "command.help.admin-points-set", "/slot 积分 设置 ")
        ));
    }

    private static List<Entry> permitted(SlotCommands.Access access, List<Entry> entries) {
        return entries.stream().filter(entry -> SlotCommands.allowed(entry.action(), access)).toList();
    }

    public static Component line(String key, String command) {
        validateSuggestion(command);
        Component hover = isolated();
        String descriptionKey = key + "-description";
        if (Lang.has(descriptionKey)) {
            hover = hover.append(Msg.component(Lang.text(descriptionKey))).append(Component.newline());
        }
        if (isCreate(key)) {
            hover = hover.append(Msg.component(Lang.text("command.help.types"))).append(Component.newline());
            for (String types : typeLines()) {
                hover = hover.append(Component.text("  " + types, NamedTextColor.WHITE)).append(Component.newline());
            }
        }
        hover = hover.append(Msg.component(Lang.text("command.help.click", command)));
        return isolated().append(Msg.component(Lang.text(key)))
            .clickEvent(ClickEvent.suggestCommand(command)).hoverEvent(HoverEvent.showText(hover));
    }

    /** Console senders cannot hover; keep all descriptions and accepted types in plain text. */
    public static String plainLine(String key, String command) {
        validateSuggestion(command);
        StringBuilder text = new StringBuilder(Msg.plain(Lang.text(key)));
        String descriptionKey = key + "-description";
        if (Lang.has(descriptionKey)) text.append("\n  ").append(Msg.plain(Lang.text(descriptionKey)));
        if (isCreate(key)) {
            text.append("\n  ").append(Msg.plain(Lang.text("command.help.types")));
            for (String types : typeLines()) text.append("\n  ").append(types);
        }
        return text.toString();
    }

    public static void send(CommandSender sender, String key, String command) {
        if (sender instanceof Player) sender.sendMessage(line(key, command));
        else sender.sendMessage(plainLine(key, command));
    }

    public static void send(CommandSender sender, Entry entry) {
        send(sender, entry.key(), entry.command());
    }

    /** The kind enum and its translated display names remain the only type-name source. */
    public static List<String> typeLines() {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (Machine.Kind kind : Machine.Kind.values()) {
            String name = Msg.plain(kind.displayName()) + " (" + kind.key() + ")";
            if (!line.isEmpty() && width(line + " / " + name) > 56) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (!line.isEmpty()) line.append(" / ");
            line.append(name);
        }
        if (!line.isEmpty()) lines.add(line.toString());
        return List.copyOf(lines);
    }

    private static int width(String text) {
        return text.codePoints().map(code -> code > 255 ? 2 : 1).sum();
    }

    private static boolean isCreate(String key) {
        return key.equals("command.help.admin-create") || key.equals("command.admin.create-usage");
    }

    private static Component isolated() {
        Component root = Component.empty().color(NamedTextColor.WHITE);
        for (TextDecoration decoration : TextDecoration.values()) root = root.decoration(decoration, false);
        return root;
    }

    private static void validateSuggestion(String command) {
        if (command == null || !command.matches("/slot(?: [\\p{L}\\p{N}_?\\-]+)* ?")) {
            throw new IllegalArgumentException("Help suggestions must be a single /slot command without control characters");
        }
    }

    public static Entry usageEntry(SlotCommands.Action action) {
        String key = switch (action) {
            case CREATE -> "command.admin.create-usage";
            case REMOVE -> "command.admin.remove-usage";
            case RENAME -> "command.admin.rename-usage";
            case FACTOR -> "admin.factor.help";
            case DEBUG -> "command.debug.usage";
            case ENTITIES -> "command.help.admin-entities";
            case POINTS_LOOK -> "command.points.query-usage";
            case POINTS_GIVE -> "command.help.admin-points-give";
            case POINTS_TAKE -> "command.help.admin-points-take";
            case POINTS_SET -> "command.help.admin-points-set";
            default -> "command.help.admin";
        };
        String command = switch (action) {
            case CREATE -> "/slot 管理 创建 ";
            case REMOVE -> "/slot 管理 删除 ";
            case RENAME -> "/slot 管理 重命名 ";
            case FACTOR -> "/slot 管理 倍率 ";
            case DEBUG -> "/slot 管理 调试 ";
            case ENTITIES -> "/slot 管理 实体 ";
            case POINTS_LOOK -> "/slot 积分 查询 ";
            case POINTS_GIVE -> "/slot 积分 发放 ";
            case POINTS_TAKE -> "/slot 积分 扣除 ";
            case POINTS_SET -> "/slot 积分 设置 ";
            default -> "/slot 管理 帮助";
        };
        return new Entry(action, key, command);
    }

    public static void usage(CommandSender sender, SlotCommands.Action action) {
        send(sender, usageEntry(action));
    }
}
