package com.minevegascasino.plugin.economy;

import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.OfflinePlayer;

/** Standalone assertions; run with the compiled plugin and Paper/Vault dependencies on the classpath. */
public final class HardeningChecks {
   public static void main(String[] args) throws Exception {
      check(Points.saturatedAdd(99, 1) == 100, "ordinary addition");
      check(Points.saturatedAdd(Long.MAX_VALUE - 1, 9) == Long.MAX_VALUE, "saturates before overflow");
      check(Points.gain(Long.MAX_VALUE - 1, Long.MAX_VALUE, 1) == 1, "gain at upper bound");
      check(Points.parse("100000001|player|-1|9223372036854775807").points() == Points.MAX, "loaded balance limit");
      check(Points.parse("100000001|player|-1|9223372036854775807").spent() == 0, "loaded spent limit");
      check(Points.parse("100000001|player|-1|9223372036854775807").redeemed() == Long.MAX_VALUE, "lifetime redemptions preserved");
      checkEconomy();
      System.out.println("Hardening checks passed");
   }

   private static void checkEconomy() throws Exception {
      int[] operations = {0};
      double[] balance = {10.0};
      Economy provider = (Economy) Proxy.newProxyInstance(Economy.class.getClassLoader(), new Class<?>[]{Economy.class}, (proxy, method, args) -> {
         return switch (method.getName()) {
            case "getBalance" -> balance[0];
            case "withdrawPlayer", "depositPlayer" -> {
               operations[0]++;
               yield new EconomyResponse((double) args[1], balance[0], EconomyResponse.ResponseType.SUCCESS, "");
            }
            default -> throw new AssertionError(method.getName());
         };
      });
      OfflinePlayer player = (OfflinePlayer) Proxy.newProxyInstance(OfflinePlayer.class.getClassLoader(), new Class<?>[]{OfflinePlayer.class},
         (proxy, method, args) -> { throw new AssertionError(method.getName()); });
      Constructor<Eco> ctor = Eco.class.getDeclaredConstructor(Economy.class);
      ctor.setAccessible(true);
      Eco eco = ctor.newInstance(provider);
      for (double invalid : new double[]{-1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
         check(!eco.has(player, invalid) && !eco.take(player, invalid) && !eco.give(player, invalid), "invalid amount rejected");
      }
      check(eco.has(player, 0) && eco.take(player, 0) && eco.give(player, 0) && operations[0] == 0, "zero is a no-op");
      check(eco.has(player, 10) && !eco.has(player, Math.nextUp(10.0)), "no balance tolerance");
      check(eco.take(player, 2) && eco.give(player, 2) && operations[0] == 2, "valid transactions reach provider");
      balance[0] = Double.POSITIVE_INFINITY;
      check(!eco.has(player, 1) && eco.balance(player) == 0, "nonfinite balance cannot authorize payment");
      check(!eco.has(null, 1) && !eco.take(null, 1) && !eco.give(null, 1), "missing player rejected");
   }

   private static void check(boolean success, String scenario) {
      if (!success) {
         throw new AssertionError(scenario);
      }
   }
}
