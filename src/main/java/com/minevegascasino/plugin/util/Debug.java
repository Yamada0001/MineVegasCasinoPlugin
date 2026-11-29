package com.minevegascasino.plugin.util;

import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.config.SymbolDef;
import com.minevegascasino.plugin.games.plinko.PlinkoTable;
import com.minevegascasino.plugin.games.roulette.RouletteTable;
import com.minevegascasino.plugin.games.wheel.WheelTable;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.machine.Machine;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

public final class Debug {
   public static final int MAX = -1;
   public static final int FOLLOW = -2;
   private final Map<UUID, Debug.Entry> pending = new LinkedHashMap<>();

   public void put(Debug.Entry var1) {
      this.pending.put(var1.id, var1);
   }

   public boolean remove(UUID var1) {
      return this.pending.remove(var1) != null;
   }

   public void clear() {
      this.pending.clear();
   }

   public List<Debug.Entry> all() {
      return new ArrayList<>(this.pending.values());
   }

   public Debug.Entry peek(UUID var1) {
      return this.pending.get(var1);
   }

   public Debug.Entry take(UUID var1, Machine var2) {
      Iterator<Map.Entry<UUID, Debug.Entry>> var3 = this.pending.entrySet().iterator();

      while (var3.hasNext()) {
         Debug.Entry var4 = var3.next().getValue();
         if (var4.id.equals(var1) && var4.machine.equalsIgnoreCase(var2.name) && var4.kind == var2.kind) {
            var3.remove();
            return var4;
         }
      }

      return null;
   }

   public static Debug.Entry make(UUID var0, String var1, Machine var2, SlotConfig var3, String var4) {
      String var5 = var4 == null ? "" : var4.trim().toLowerCase(Locale.ROOT);
      if (var5.isEmpty()) {
         var5 = "max";
      }

      boolean var6 = var5.equals("max") || var5.equals("最高") || var5.equals("必中");
      boolean var7 = var5.equals("hit") || var5.equals("押");
      int var8;
      Supplier<String> var9;
      switch (var2.kind) {
         case SLOT:
            int var15 = var3.symbols.size();
            int var11 = !var6 && !var7 ? symbolIndex(var3, var5) : bestTriple(var3);
            if (var11 < 0 || var11 >= var15) {
               throw new IllegalArgumentException(Lang.text("debug.error.slot_target", var15));
            }

            var8 = var11;
            var9 = () -> Lang.text("debug.label.slot", var3.symbols.get(var11).coloredName(), trim(var3.odds.triplePay(var11)));
            break;
         case WHEEL:
            int var14 = !var6 && !var7 ? number(var5, 1, 16) - 1 : bestWheel();
            var8 = var14;
            var9 = () -> Lang.text("debug.label.wheel", var14 + 1, WheelTable.multiplierText(var14, var3.wheelDivisor));
            break;
         case PLINKO:
            int var13 = !var6 && !var7 ? number(var5, 1, 9) - 1 : bestPlinko();
            var8 = var13;
            var9 = () -> Lang.text("debug.label.plinko", var13 + 1, PlinkoTable.multiplierText(var13));
            break;
         case ROULETTE:
            if (var7) {
               var8 = -2;
               var9 = () -> Lang.text("debug.label.roulette_follow");
            } else {
               int var12 = var6 ? 2 : rouletteColor(var5);
               var8 = var12;
               var9 = () -> Lang.text("debug.label.roulette_color", RouletteTable.colorTag(var12) + RouletteTable.betName(var12), RouletteTable.multiplierText(var12));
            }
            break;
         case DERBY:
            if (!var6 && !var7) {
               int var10 = number(var5, 1, 4) - 1;
               var8 = var10;
               var9 = () -> Lang.text("debug.label.derby_lane", var10 + 1);
            } else {
               var8 = -2;
               var9 = () -> Lang.text("debug.label.derby_follow", var3.derbyChampion / 100.0);
            }
            break;
         case BLACKJACK:
            var8 = -1;
            var9 = () -> Lang.text("debug.label.blackjack");
            break;
         default:
            throw new IllegalArgumentException(Lang.text("debug.error.unsupported"));
      }

      return new Debug.Entry(var0, var1, var2.name, var2.kind, var8, var9);
   }

   private static int clamp(int var0, int var1, int var2) {
      return Math.clamp(var0, var1, var2);
   }

   private static int number(String var0, int var1, int var2) {
      int var3;
      try {
         var3 = Integer.parseInt(var0);
      } catch (NumberFormatException var5) {
         throw new IllegalArgumentException(Lang.text("debug.error.number_target", var1, var2));
      }

      if (var3 >= var1 && var3 <= var2) {
         return var3;
      } else {
         throw new IllegalArgumentException(Lang.text("debug.error.number_range", var1, var2));
      }
   }

   private static int symbolIndex(SlotConfig var0, String var1) {
      int var2;
      try {
         var2 = Integer.parseInt(var1);
      } catch (NumberFormatException var6) {
         for (int var4 = 0; var4 < var0.symbols.size(); var4++) {
            SymbolDef var5 = var0.symbols.get(var4);
            if (var5.id().equalsIgnoreCase(var1) || var5.coloredName().toLowerCase(Locale.ROOT).contains(var1)) {
               return var4;
            }
         }

         return -1;
      }

      return var2 - 1;
   }

   private static int rouletteColor(String var0) {
      return switch (var0) {
         case "红", "red", "1" -> 0;
         case "黑", "black", "2" -> 1;
         case "绿", "green", "0", "3" -> 2;
         default -> throw new IllegalArgumentException(Lang.text("debug.error.roulette_target"));
      };
   }

   private static int bestTriple(SlotConfig var0) {
      int var1 = 0;
      double var2 = -1.0;

      for (int var4 = 0; var4 < var0.symbols.size(); var4++) {
         double var5 = var0.odds.triplePay(var4);
         if (var5 > var2) {
            var2 = var5;
            var1 = var4;
         }
      }

      return var1;
   }

   private static int bestWheel() {
      int var0 = 0;
      int var1 = -1;

      for (int var2 = 0; var2 < 16; var2++) {
         if (WheelTable.quarters(var2) > var1) {
            var1 = WheelTable.quarters(var2);
            var0 = var2;
         }
      }

      return var0;
   }

   private static int bestPlinko() {
      int var0 = 0;
      double var1 = -1.0;

      for (int var3 = 0; var3 < 9; var3++) {
         if (PlinkoTable.multiplier(var3) > var1) {
            var1 = PlinkoTable.multiplier(var3);
            var0 = var3;
         }
      }

      return var0;
   }

   public static int[] slotResult(SlotConfig var0, Debug.Entry var1) {
      int var2 = clamp(var1.pick, 0, var0.symbols.size() - 1);
      return new int[]{var2, var2, var2};
   }

   public static int wheelSegment(Debug.Entry var0) {
      return var0 == null ? -1 : clamp(var0.pick, 0, 15);
   }

   public static int plinkoPocket(Debug.Entry var0) {
      return var0 == null ? -1 : clamp(var0.pick, 0, 8);
   }

   public static int roulettePocket(Debug.Entry var0, int var1) {
      if (var0 == null) {
         return -1;
      }

      int var2 = var0.pick == -2 ? var1 : clamp(var0.pick, 0, 2);

      for (int var3 = 0; var3 < 37; var3++) {
         if (RouletteTable.color(var3) == var2) {
            return var3;
         }
      }

      return -1;
   }

   public static int derbyWinner(Debug.Entry var0, int var1) {
      if (var0 == null) {
         return -1;
      } else {
         return var0.pick == -2 ? var1 : clamp(var0.pick, 0, 3);
      }
   }

   public static boolean blackjackNatural(Debug.Entry var0) {
      return var0 != null;
   }

   private static String trim(double var0) {
      return var0 == Math.rint(var0) ? String.valueOf((long)var0) : String.valueOf(var0);
   }

   public static final class Entry {
      public final UUID id;
      public final String playerName;
      public final String machine;
      public final Machine.Kind kind;
      public final int pick;
      private final Supplier<String> label;

      Entry(UUID var1, String var2, String var3, Machine.Kind var4, int var5, Supplier<String> var6) {
         this.id = var1;
         this.playerName = var2;
         this.machine = var3;
         this.kind = var4;
         this.pick = var5;
         this.label = var6;
      }

      public String label() {
         return this.label.get();
      }
   }
}
