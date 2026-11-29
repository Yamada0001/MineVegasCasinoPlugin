package com.minevegascasino.plugin;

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
         RegisteredServiceProvider var0 = Bukkit.getServicesManager().getRegistration(Economy.class);
         return var0 != null && var0.getProvider() != null ? new Eco((Economy)var0.getProvider()) : null;
      } catch (Throwable var1) {
         return null;
      }
   }

   public String providerName() {
      return this.econ.getName();
   }

   public double balance(OfflinePlayer var1) {
      try {
         return this.econ.getBalance(var1);
      } catch (Throwable var3) {
         return 0.0;
      }
   }

   public boolean has(OfflinePlayer var1, double var2) {
      return this.balance(var1) >= var2 - 1.0E-9;
   }

   public boolean take(OfflinePlayer var1, double var2) {
      try {
         EconomyResponse var4 = this.econ.withdrawPlayer(var1, var2);
         return var4 != null && var4.transactionSuccess();
      } catch (Throwable var5) {
         return false;
      }
   }

   public boolean give(OfflinePlayer var1, double var2) {
      if (var2 <= 0.0) {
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
