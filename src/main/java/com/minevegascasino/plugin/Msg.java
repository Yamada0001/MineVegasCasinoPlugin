package com.minevegascasino.plugin;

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

   public static String fill(String var0, String... var1) {
      if (var0 == null) {
         return "";
      }

      String var2 = var0;

      for (byte var3 = 0; var3 + 1 < var1.length; var3 += 2) {
         var2 = var2.replace("{" + var1[var3] + "}", var1[var3 + 1] == null ? "" : var1[var3 + 1]);
      }

      return var2;
   }
}
