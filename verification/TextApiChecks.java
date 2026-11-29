import com.minevegascasino.plugin.i18n.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/** Pure text checks: no Minecraft server and no deprecated Bukkit text API. */
public final class TextApiChecks {
    private static int checks;

    public static void main(String[] args) {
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
        System.out.println("TextApiChecks: " + checks + " legacy/component compatibility checks passed");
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
