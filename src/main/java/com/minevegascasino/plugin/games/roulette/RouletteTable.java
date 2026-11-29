package com.minevegascasino.plugin.games.roulette;

import com.minevegascasino.plugin.i18n.Lang;

public final class RouletteTable {
   public static final int POCKETS = 37;
   public static final int RED = 0;
   public static final int BLACK = 1;
   public static final int GREEN = 2;
   static final String SLOT_COLOR = "RKRKRKRKRKRKRKRKRKRKRKRKRKRKGRKRKRKRK";
   static final int SLOT_OFFSET = 28;
   public static final double MULT_EVEN = 1.54;
   public static final double MULT_GREEN = 27.75;

   private RouletteTable() {
   }

   public static char slotColor(int var0) {
      return "RKRKRKRKRKRKRKRKRKRKRKRKRKRKGRKRKRKRK".charAt(Math.floorMod(var0, 37));
   }

   public static int color(int var0) {
      char var1 = slotColor(slotOf(var0));
      return var1 == 82 ? 0 : (var1 == 75 ? 1 : 2);
   }

   public static int slotOf(int var0) {
      return Math.floorMod(Math.floorMod(var0, 37) + 28, 37);
   }

   public static double multiplier(int var0) {
      return var0 == 2 ? 27.75 : 1.54;
   }

   public static double probability(int color) {
      return count(color) / 37.0;
   }

   public static int count(int var0) {
      int var1 = 0;

      for (int var2 = 0; var2 < 37; var2++) {
         if (color(var2) == var0) {
            var1++;
         }
      }

      return var1;
   }

   public static double rtp(int var0) {
      return probability(var0) * multiplier(var0);
   }

   public static long payout(int var0, int var1, int var2) {
      return var0 > 0 && color(var2) == var1 ? Math.round(var0 * multiplier(var1)) : 0L;
   }

   public static String colorName(int var0) {
      return switch (var0) {
         case 0 -> Lang.text("roulette.table.color.red");
         case 1 -> Lang.text("roulette.table.color.black");
         default -> Lang.text("roulette.table.color.green");
      };
   }

   public static String colorTag(int var0) {
      return switch (var0) {
         case 0 -> "&c";
         case 1 -> "&8";
         default -> "&a";
      };
   }

   public static String betName(int var0) {
      return switch (var0) {
         case 0 -> Lang.text("roulette.table.color.red");
         case 1 -> Lang.text("roulette.table.color.black");
         default -> Lang.text("roulette.table.color.green_zero");
      };
   }

   public static String multiplierText(int var0) {
      double var1 = multiplier(var0);
      return var1 == Math.rint(var1) ? String.valueOf((long)var1) : String.format("%.2f", var1);
   }
}
