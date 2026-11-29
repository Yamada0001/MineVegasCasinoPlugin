package com.minevegascasino.plugin.i18n;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;

public final class Msg {
   private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
   private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();
   private static final String COLOR_CODES = "0123456789AaBbCcDdEeFfKkLlMmNnOoRrXx";
   private final String prefix;

   public Msg(String prefix) {
      this.prefix = prefix == null ? "" : prefix;
   }

   /** Preserve legacy string callers, including mixed section/ampersand codes. */
   public static String c(String text) {
      if (text == null) {
         return "";
      }
      char[] characters = text.toCharArray();
      for (int index = 0; index + 1 < characters.length; index++) {
         char code = Character.toLowerCase(characters[index + 1]);
         if (characters[index] == '&' && COLOR_CODES.indexOf(characters[index + 1]) >= 0) {
            characters[index] = '\u00a7';
            characters[index + 1] = code;
         }
      }
      return new String(characters);
   }

   public static Component component(String text) {
      return LEGACY.deserialize(c(text));
   }

   public static Component itemText(String text) {
      return component(text).decorationIfAbsent(
         net.kyori.adventure.text.format.TextDecoration.ITALIC,
         net.kyori.adventure.text.format.TextDecoration.State.FALSE);
   }

   public static String legacy(Component text) {
      return text == null ? "" : LEGACY.serialize(text);
   }

   public static String plain(String text) {
      return PLAIN.serialize(component(text));
   }

   public String prefixed(String text) {
      return c(this.prefix) + c(text);
   }

   public void send(CommandSender sender, String text) {
      if (sender != null && text != null && !text.isEmpty()) {
         sender.sendMessage(component(this.prefixed(text)));
      }
   }

   public void raw(CommandSender sender, String text) {
      if (sender != null && text != null && !text.isEmpty()) {
         sender.sendMessage(component(text));
      }
   }

   public static String fill(String template, String... pairs) {
      return Lang.fill(template, pairs);
   }
}
