import com.minevegascasino.plugin.command.HelpLinks;
import com.minevegascasino.plugin.command.SlotCommands;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.LanguageFiles;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.command.CommandSender;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/** Pure text checks: no Minecraft server and no deprecated Bukkit text API. */
public final class TextApiChecks {
    private static int checks;

    public static void main(String[] args) throws Exception {
        String codes = "0123456789abcdefklmnorxABCDEFKLMNORX?Gz\u0130";
        for (char code : codes.toCharArray()) {
            for (String sample : new String[]{"&" + code, "before &" + code + "after", "\u00a7aexisting &" + code + " color", "&&" + code}) {
                check(Msg.c(sample).equals(oldTranslate(sample)), "Legacy code translation changed for " + sample);
            }
        }
        for (String text : new String[]{"", "plain", "a &z &? end", "&aGreen &lBold&r normal", "\u00a7cRed &bBlue", "中文 &6测试", "&x&1&2&3&4&5&6hex"}) {
            Component actual = Msg.component(text);
            Component original = LegacyComponentSerializer.legacySection().deserialize(oldTranslate(text));
            check(actual.equals(original), "Component contents/styles changed: " + text);
            check(Msg.plain(text).equals(PlainTextComponentSerializer.plainText().serialize(original)), "Plain label changed");
        }
        check(Msg.c(null).isEmpty(), "Null legacy text");
        check(Msg.component(null).equals(Component.empty()), "Null component text");
        check(Msg.plain(null).isEmpty(), "Null plain text");
        check(Msg.component("&aGreen").color().equals(NamedTextColor.GREEN), "Legacy color lost");
        check(Msg.itemText("&aItem").decoration(TextDecoration.ITALIC) == TextDecoration.State.FALSE,
              "Item text inherited vanilla italics unexpectedly");
        check(Msg.itemText("&oItalic item").decoration(TextDecoration.ITALIC) == TextDecoration.State.TRUE,
              "An explicitly italic item lost its style");
        check(Msg.component(Msg.legacy(Msg.component("&cColored &litem"))).equals(Msg.component("&cColored &litem")),
              "Custom item legacy display label did not round-trip");
        helpComponents();
        System.out.println("TextApiChecks: " + checks + " legacy/component/help checks passed");
    }

    private static void helpComponents() throws Exception {
        var active = Lang.class.getDeclaredField("active");
        active.setAccessible(true);
        Object previous = active.get(null);
        var plain = PlainTextComponentSerializer.plainText();
        try {
            for (String language : List.of("zh_CN", "en")) {
                Map<String, String> catalog = LanguageFiles.bundled(language);
                active.set(null, catalog);
                var access = new SlotCommands.Access(true, true, true, true);
                var entries = new ArrayList<>(HelpLinks.playerEntries(access));
                entries.addAll(HelpLinks.adminEntries(access, true));
                entries.addAll(HelpLinks.pointsEntries(access));
                for (HelpLinks.Entry entry : entries) {
                    Component line = HelpLinks.line(entry.key(), entry.command());
                    check(line.clickEvent() != null && line.clickEvent().action() == ClickEvent.Action.SUGGEST_COMMAND,
                        "Help must only suggest: " + entry.key());
                    check(line.clickEvent().payload() instanceof ClickEvent.Payload.Text text && text.value().equals(entry.command()),
                        "Suggestion arguments changed: " + entry.key());
                    check(line.hoverEvent() != null && line.hoverEvent().action() == HoverEvent.Action.SHOW_TEXT,
                        "Missing help hover: " + entry.key());
                    Component hover = (Component)line.hoverEvent().value();
                    String hoverText = plain.serialize(hover);
                    String visible = plain.serialize(line);
                    check(!visible.contains("\n") && visible.equals(Msg.plain(catalog.get(entry.key()))), "Visible help is not a single short command");
                    check(visible.codePoints().map(code -> code > 255 ? 2 : 1).sum() <= 56, "Help line wraps: " + visible);
                    check(hoverText.contains(Msg.plain(catalog.get(entry.key() + "-description"))), "Description absent from hover");
                    check(hoverText.contains(entry.command()), "Hover does not explain the exact suggestion");
                    for (String row : hoverText.split("\n")) {
                        check(row.codePoints().map(code -> code > 255 ? 2 : 1).sum() <= 64, "Hover line too long: " + row);
                    }
                    for (TextDecoration decoration : TextDecoration.values()) {
                        check(line.decoration(decoration) == TextDecoration.State.FALSE, "Help inherits decoration: " + decoration);
                        check(hover.decoration(decoration) == TextDecoration.State.FALSE, "Hover inherits decoration: " + decoration);
                    }
                    check(NamedTextColor.WHITE.equals(line.color()) && NamedTextColor.WHITE.equals(hover.color()), "Help root inherits a dark color");
                    String fallback = HelpLinks.plainLine(entry.key(), entry.command());
                    check(fallback.contains(Msg.plain(catalog.get(entry.key() + "-description"))), "Console loses the description");
                    check(!fallback.contains("§") && !fallback.matches("(?s).*&[0-9a-fk-or].*"), "Console contains legacy formatting");
                }
                Map<SlotCommands.Action, String> usages = Map.ofEntries(
                    Map.entry(SlotCommands.Action.CREATE, "/slot 管理 创建 "),
                    Map.entry(SlotCommands.Action.REMOVE, "/slot 管理 删除 "),
                    Map.entry(SlotCommands.Action.FACTOR, "/slot 管理 倍率 "),
                    Map.entry(SlotCommands.Action.DEBUG, "/slot 管理 调试 "),
                    Map.entry(SlotCommands.Action.ENTITIES, "/slot 管理 实体 "),
                    Map.entry(SlotCommands.Action.POINTS_LOOK, "/slot 积分 查询 "),
                    Map.entry(SlotCommands.Action.POINTS_GIVE, "/slot 积分 发放 "),
                    Map.entry(SlotCommands.Action.POINTS_TAKE, "/slot 积分 扣除 "),
                    Map.entry(SlotCommands.Action.POINTS_SET, "/slot 积分 设置 "),
                    Map.entry(SlotCommands.Action.ADMIN_HELP, "/slot 管理 帮助")
                );
                usages.forEach((action, expected) -> {
                    var usage = HelpLinks.usageEntry(action);
                    check(usage.command().equals(expected), "Usage suggests wrong arguments: " + action);
                    check(catalog.containsKey(usage.key()), "Usage key has no translation: " + action);
                    Component line = HelpLinks.line(usage.key(), usage.command());
                    check(line.clickEvent().action() == ClickEvent.Action.SUGGEST_COMMAND
                        && line.clickEvent().payload() instanceof ClickEvent.Payload.Text text && text.value().equals(expected),
                        "Usage executes or changes suggestion: " + action);
                    check(line.hoverEvent() != null && plain.serialize((Component)line.hoverEvent().value()).contains(expected),
                        "Usage hover is missing argument help: " + action);
                });
                String createHover = plain.serialize((Component)HelpLinks.line("command.help.admin-create", "/slot 管理 创建 ").hoverEvent().value());
                String createPlain = HelpLinks.plainLine("command.admin.create-usage", "/slot 管理 创建 ");
                for (Machine.Kind kind : Machine.Kind.values()) {
                    String type = Msg.plain(kind.displayName()) + " (" + kind.key() + ")";
                    check(createHover.contains(type) && createPlain.contains(type), "Create help omits a live kind: " + kind);
                    check(SlotCommands.gameType(kind.key()).name().equals(kind.name()), "Type token does not route to the shown game");
                }
                for (String row : HelpLinks.typeLines()) {
                    check(row.codePoints().map(code -> code > 255 ? 2 : 1).sum() <= 56, "Type list wraps");
                }
                var consoleMessages = new ArrayList<Object>();
                CommandSender console = (CommandSender)Proxy.newProxyInstance(CommandSender.class.getClassLoader(),
                    new Class<?>[]{CommandSender.class}, (proxy, method, arguments) -> {
                        if (method.getName().equals("sendMessage")) consoleMessages.add(arguments[0]);
                        return null;
                    });
                HelpLinks.send(console, "command.help.admin-create", "/slot 管理 创建 ");
                check(consoleMessages.size() == 1 && consoleMessages.getFirst() instanceof String,
                    "Console fallback unexpectedly requires Adventure hover");
                check(consoleMessages.getFirst().equals(HelpLinks.plainLine("command.help.admin-create", "/slot 管理 创建 ")),
                    "Console send does not use the complete plain fallback");
            }
            for (String command : new String[]{"/op Player", "/slot 管理 删除 x\n/stop", "/slot 管理 删除 ;stop", "/slot\t管理", "/slot 管理 §c删除"}) {
                boolean rejected = false;
                try { HelpLinks.line("command.help.admin-delete", command); }
                catch (IllegalArgumentException expected) { rejected = true; }
                check(rejected, "Unsafe or malformed suggestion accepted: " + command);
            }
        } finally {
            active.set(null, previous);
        }
    }

    private static String oldTranslate(String text) {
        char[] characters = text.toCharArray();
        String valid = "0123456789AaBbCcDdEeFfKkLlMmNnOoRrXx";
        for (int index = 0; index < characters.length - 1; index++) {
            if (characters[index] == '&' && valid.indexOf(characters[index + 1]) >= 0) {
                characters[index] = '\u00a7';
                characters[index + 1] = Character.toLowerCase(characters[index + 1]);
            }
        }
        return new String(characters);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
