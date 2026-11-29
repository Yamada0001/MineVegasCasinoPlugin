package com.minevegascasino.plugin.i18n;

import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;

public final class Msg {
   private final String prefix;

   public Msg(String var1) {
      this.prefix = var1 == null ? "" : var1;
   }

   public static String c(String var0) {
      return var0 == null ? "" : ChatColor.translateAlternateColorCodes('&', var0);
   }

   public String prefixed(String var1) {
      return c(this.prefix) + c(var1);
   }

   public void send(CommandSender var1, String var2) {
      if (var1 != null && var2 != null && !var2.isEmpty()) {
         var1.sendMessage(this.prefixed(var2));
      }
   }

   public void raw(CommandSender var1, String var2) {
      if (var1 != null && var2 != null && !var2.isEmpty()) {
         var1.sendMessage(c(var2));
      }
   }

   public static String fill(String template, String... pairs) {
      return Lang.fill(template, pairs);
   }
}
