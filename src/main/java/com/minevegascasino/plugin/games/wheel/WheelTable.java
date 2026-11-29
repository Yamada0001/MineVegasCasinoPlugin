package com.minevegascasino.plugin.games.wheel;

import com.minevegascasino.plugin.i18n.Lang;

import java.util.Random;

public final class WheelTable {
   public static final int SEGMENTS = 16;
   static final int[] QUARTERS = new int[]{20, 0, 2, 6, 0, 1, 4, 3, 0, 8, 2, 4, 0, 3, 6, 1};
   static final int[] WEIGHTS = new int[]{2, 5, 8, 6, 5, 7, 7, 9, 5, 4, 8, 7, 5, 9, 6, 7};
   public static final int TOTAL_WEIGHT = 100;
   public static final int NONE = 0;
   public static final int PARTIAL = 1;
   public static final int PUSH = 2;
   public static final int WIN = 3;
   public static final int JACKPOT = 4;

   private WheelTable() {
   }

   public static int quarters(int var0) {
      return QUARTERS[Math.floorMod(var0, 16)];
   }

   public static int weight(int var0) {
      return WEIGHTS[Math.floorMod(var0, 16)];
   }

   public static int kindOf(int var0) {
      if (var0 <= 0) {
         return 0;
      } else if (var0 < 4) {
         return 1;
      } else if (var0 == 4) {
         return 2;
      } else {
         return var0 < 20 ? 3 : 4;
      }
   }

   public static int kindOfSegment(int var0) {
      return kindOf(quarters(var0));
   }

   public static int roll(Random var0) {
      int var1 = var0.nextInt(100);

      for (int var2 = 0; var2 < 16; var2++) {
         if (var1 < WEIGHTS[var2]) {
            return var2;
         }

         var1 -= WEIGHTS[var2];
      }

      return 15;
   }

   public static long payout(long var0, int var2, int var3) {
      int var4 = quarters(var2);
      return var0 > 0L && var4 > 0 ? var0 * var4 / var3 : 0L;
   }

   public static double rtp(int var0) {
      long var1 = 0L;

      for (int var3 = 0; var3 < 16; var3++) {
         var1 += (long)QUARTERS[var3] * WEIGHTS[var3];
      }

      return (double)var1 / (var0 * 100);
   }

   public static double hitRate() {
      int var0 = 0;

      for (int var1 = 0; var1 < 16; var1++) {
         if (QUARTERS[var1] > 0) {
            var0 += WEIGHTS[var1];
         }
      }

      return var0 / 100.0;
   }

   public static double profitRate(int var0) {
      int var1 = 0;

      for (int var2 = 0; var2 < 16; var2++) {
         if (QUARTERS[var2] > var0) {
            var1 += WEIGHTS[var2];
         }
      }

      return var1 / 100.0;
   }

   public static String multiplierText(int var0, int var1) {
      int var2 = quarters(var0);
      if (var2 <= 0) {
         return Lang.text("wheel.table.no_multiplier");
      }

      double var3 = (double)var2 / var1;
      String var5 = String.format("%.3f", var3).replaceAll("0+$", "");
      if (var5.endsWith(".")) {
         var5 = var5.substring(0, var5.length() - 1);
      }

      return Lang.text("wheel.table.multiplier", var5);
   }
}
