package com.minevegascasino.plugin.games.plinko;

public final class PlinkoTable {
   public static final int ROWS = 8;
   public static final int POCKETS = 9;
   public static final int PATHS = 256;
   public static final double[] MULT = new double[]{7.0, 3.0, 1.0, 0.5, 0.25, 0.5, 1.0, 3.0, 7.0};
   public static final int NONE = 0;
   public static final int PARTIAL = 1;
   public static final int WIN = 2;
   public static final int BIG = 3;
   public static final int JACKPOT = 4;

   private PlinkoTable() {
   }

   public static double probability(int var0) {
      if (var0 >= 0 && var0 < 9) {
         double var1 = 1.0;

         for (int var3 = 0; var3 < var0; var3++) {
            var1 = var1 * (8 - var3) / (var3 + 1);
         }

         return var1 / 256.0;
      } else {
         return 0.0;
      }
   }

   public static int count(int var0) {
      int var1 = 1;

      for (int var2 = 0; var2 < var0; var2++) {
         var1 = var1 * (8 - var2) / (var2 + 1);
      }

      return var1;
   }

   public static double multiplier(int var0) {
      return MULT[Math.floorMod(var0, 9)];
   }

   public static long payout(int var0, int var1) {
      return var0 <= 0 ? 0L : Math.round(var0 * multiplier(var1));
   }

   public static double rtp() {
      double var0 = 0.0;

      for (int var2 = 0; var2 < 9; var2++) {
         var0 += probability(var2) * multiplier(var2);
      }

      return var0;
   }

   public static double hitRate() {
      double var0 = 0.0;

      for (int var2 = 0; var2 < 9; var2++) {
         if (multiplier(var2) > 0.0) {
            var0 += probability(var2);
         }
      }

      return var0;
   }

   public static double profitRate() {
      double var0 = 0.0;

      for (int var2 = 0; var2 < 9; var2++) {
         if (multiplier(var2) > 1.0) {
            var0 += probability(var2);
         }
      }

      return var0;
   }

   public static double pushRate() {
      double var0 = 0.0;

      for (int var2 = 0; var2 < 9; var2++) {
         if (multiplier(var2) == 1.0) {
            var0 += probability(var2);
         }
      }

      return var0;
   }

   public static int kindOf(int var0) {
      double var1 = multiplier(var0);
      if (var1 >= 5.0) {
         return 4;
      } else if (var1 >= 2.5) {
         return 3;
      } else if (var1 >= 1.0) {
         return 2;
      } else {
         return var1 > 0.0 ? 1 : 0;
      }
   }

   public static String multiplierText(int var0) {
      double var1 = multiplier(var0);
      if (var1 == Math.rint(var1)) {
         return String.valueOf((long)var1);
      }

      String var3 = String.format("%.2f", var1);

      while (var3.endsWith("0")) {
         var3 = var3.substring(0, var3.length() - 1);
      }

      return var3;
   }
}
