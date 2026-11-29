package com.minevegascasino.plugin.economy;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

public final class Eco {
   private final Economy econ;

   private Eco(Economy var1) {
      this.econ = var1;
   }

   public static Eco hook() {
      try {
         RegisteredServiceProvider<Economy> var0 = Bukkit.getServicesManager().getRegistration(Economy.class);
         return var0 != null ? new Eco(var0.getProvider()) : null;
      } catch (Throwable var1) {
         return null;
      }
   }

   public String providerName() {
      return this.econ.getName();
   }

   public double balance(OfflinePlayer var1) {
      double balance = this.readBalance(var1);
      return Double.isFinite(balance) ? balance : 0.0;
   }

   private double readBalance(OfflinePlayer player) {
      try {
         return this.econ.getBalance(player);
      } catch (Throwable ex) {
         return Double.NaN;
      }
   }

   public boolean has(OfflinePlayer var1, double var2) {
      if (!validAmount(var1, var2)) {
         return false;
      }
      if (var2 == 0.0) {
         return true;
      }
      double balance = this.readBalance(var1);
      return Double.isFinite(balance) && balance >= var2;
   }

   private static boolean validAmount(OfflinePlayer player, double amount) {
      return player != null && Double.isFinite(amount) && amount >= 0.0;
   }

   public boolean take(OfflinePlayer var1, double var2) {
      if (!validAmount(var1, var2)) {
         return false;
      }
      if (var2 == 0.0) {
         return true;
      }
      try {
         EconomyResponse var4 = this.econ.withdrawPlayer(var1, var2);
         return var4 != null && var4.transactionSuccess();
      } catch (Throwable var5) {
         return false;
      }
   }

   public boolean give(OfflinePlayer var1, double var2) {
      if (!validAmount(var1, var2)) {
         return false;
      }
      if (var2 == 0.0) {
         return true;
      }

      try {
         EconomyResponse var4 = this.econ.depositPlayer(var1, var2);
         return var4 != null && var4.transactionSuccess();
      } catch (Throwable var5) {
         return false;
      }
   }

   public String format(double var1) {
      try {
         return this.econ.format(var1);
      } catch (Throwable var4) {
         return String.valueOf(Math.round(var1 * 100.0) / 100.0);
      }
   }
}
