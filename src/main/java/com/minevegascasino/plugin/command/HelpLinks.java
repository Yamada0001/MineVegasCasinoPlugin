package com.minevegascasino.plugin.command;

import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.command.CommandSender;

/** Suggestions only: reading help never executes a destructive command. */
public final class HelpLinks {
    private HelpLinks() {}
    public static Component line(String key, String command) {
        return Msg.component(Lang.text(key)).clickEvent(ClickEvent.suggestCommand(command))
            .hoverEvent(HoverEvent.showText(Msg.component(Lang.text("command.help.click", command))));
    }
    public static void send(CommandSender sender, String key, String command) {
        sender.sendMessage(line(key, command));
    }

    public static void usage(CommandSender sender, SlotCommands.Action action) {
        String key = switch (action) {
            case CREATE -> "command.admin.create-usage";
            case REMOVE -> "command.admin.remove-usage";
            case FACTOR -> "admin.factor.help";
            case DEBUG -> "command.debug.usage";
            case ENTITIES -> "command.help.admin-entities";
            case POINTS_LOOK -> "command.points.query-usage";
            case POINTS_GIVE, POINTS_TAKE, POINTS_SET -> "command.points.modify-usage";
            default -> "command.help.admin";
        };
        String command = switch (action) {
            case CREATE -> "/slot 管理 创建 ";
            case REMOVE -> "/slot 管理 删除 ";
            case FACTOR -> "/slot 管理 倍率 ";
            case DEBUG -> "/slot 管理 调试 ";
            case ENTITIES -> "/slot 管理 实体 ";
            case POINTS_LOOK -> "/slot 积分 查询 ";
            case POINTS_GIVE -> "/slot 积分 发放 ";
            case POINTS_TAKE -> "/slot 积分 扣除 ";
            case POINTS_SET -> "/slot 积分 设置 ";
            default -> "/slot 管理 帮助";
        };
        send(sender, key, command);
    }
}
