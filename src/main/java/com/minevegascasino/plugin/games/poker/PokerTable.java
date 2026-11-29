package com.minevegascasino.plugin.games.poker;

import com.minevegascasino.plugin.games.blackjack.BlackjackTable;
import com.minevegascasino.plugin.i18n.Lang;

public final class PokerTable {
   public static final int HIGH_CARD = 0;
   public static final int PAIR = 1;
   public static final int TWO_PAIR = 2;
   public static final int THREE_OF_A_KIND = 3;
   public static final int STRAIGHT = 4;
   public static final int FLUSH = 5;
   public static final int FULL_HOUSE = 6;
   public static final int FOUR_OF_A_KIND = 7;
   public static final int STRAIGHT_FLUSH = 8;
   public static final int ROYAL_FLUSH = 9;
   public static final int CATEGORIES = 10;
   public static final int QUALIFY_SCORE = 1310720;
   private static final String[] CATEGORY_KEYS = {
      "high_card", "pair", "two_pair", "three_of_a_kind", "straight", "flush", "full_house", "four_of_a_kind", "straight_flush", "royal_flush"
   };
   public static final int WIN = 1;
   public static final int NO_QUALIFY = 2;
   public static final int PUSH = 3;
   public static final int LOSE = 4;
   public static final int FOLD = 5;
   public static final int UNITS_WIN = 5;
   public static final double MULTI_PAYOUT = 0.8;
   public static final int UNITS_NO_QUALIFY = 3;
   public static final int UNITS_PUSH = 3;

   private PokerTable() {
   }

   public static int value(int var0) {
      int var1 = BlackjackTable.rank(var0);
      return var1 == 0 ? 14 : var1 + 1;
   }

   public static int category(int var0) {
      return var0 >>> 20;
   }

   public static String categoryName(int var0) {
      return categoryNameByIndex(category(var0));
   }

   public static String categoryNameByIndex(int index) {
      return Lang.text("poker.category." + CATEGORY_KEYS[Math.clamp(index, 0, CATEGORY_KEYS.length - 1)]);
   }

   public static boolean qualifies(int var0) {
      return var0 >= 1310720;
   }

   public static int antePays(int var0) {
      return switch (category(var0)) {
         case 5 -> 1;
         case 6 -> 3;
         case 7 -> 8;
         case 8 -> 15;
         case 9 -> 50;
         default -> 0;
      };
   }

   public static int antePaysByCategory(int var0) {
      return antePays(Math.clamp(var0, 0, 9) << 20);
   }

   public static int payoutUnits(int var0, int var1) {
      return switch (var0) {
         case 1 -> 5 + antePays(var1);
         case 2 -> 3 + antePays(var1);
         case 3 -> 3;
         default -> 0;
      };
   }

   public static long payout(int var0, int var1, int var2) {
      return var0 <= 0 ? 0L : (long)var0 * payoutUnits(var1, var2);
   }

   public static long[] multiPayout(long var0, int var2) {
      int var3 = Math.max(1, var2);
      long pot = Math.max(0L, var0);
      long var4 = pot / 5 * 4 + pot % 5 * 4 / 5;
      long var6 = var4 / var3;
      long var8 = var4 % var3;
      long[] var10 = new long[var3];

      for (int var11 = 0; var11 < var3; var11++) {
         var10[var11] = var6 + (var11 == 0 ? var8 : 0L);
      }

      return var10;
   }

   public static String resultName(int var0) {
      return switch (var0) {
         case 1 -> Lang.text("poker.result.win");
         case 2 -> Lang.text("poker.result.dealer_not_qualified");
         case 3 -> Lang.text("poker.result.push");
         case 5 -> Lang.text("poker.result.fold");
         default -> Lang.text("poker.result.loss");
      };
   }

   public static String resultTag(int var0) {
      return switch (var0) {
         case 1, 2 -> "&a";
         case 3 -> "&e";
         case 5 -> "&7";
         default -> "&c";
      };
   }

   public static int result(int var0, int var1) {
      if (!qualifies(var1)) {
         return 2;
      } else if (var0 > var1) {
         return 1;
      } else {
         return var0 == var1 ? 3 : 4;
      }
   }

   public static int score(int[] var0, int var1) {
      int[] var2 = new int[15];
      int[] var3 = new int[4];
      int[] var4 = new int[4];
      int var5 = 0;
      int var6 = 0;

      for (int var7 = 0; var7 < var1; var7++) {
         int var8 = var0[var7];
         if (var8 >= 0 && var8 < 52) {
            int var9 = value(var8);
            int var10 = BlackjackTable.suit(var8);
            var2[var9]++;
            var3[var10]++;
            var4[var10] |= 1 << var9;
            var5 |= 1 << var9;
            var6++;
         }
      }

      if (var6 >= 5) {
         for (int var13 = 0; var13 < 4; var13++) {
            if (var3[var13] >= 5) {
               int var15 = straightHigh(var4[var13]);
               if (var15 > 0) {
                  return (var15 == 14 ? 9 : 8) << 20 | var15 << 16;
               }
            }
         }
      }

      int var14 = 0;
      int var16 = 0;
      int var17 = 0;
      int var18 = 0;
      int var11 = 0;

      for (int var12 = 14; var12 >= 2; var12--) {
         switch (var2[var12]) {
            case 2:
               if (var18 == 0) {
                  var18 = var12;
               } else if (var11 == 0) {
                  var11 = var12;
               }
               break;
            case 3:
               if (var16 == 0) {
                  var16 = var12;
               } else if (var17 == 0) {
                  var17 = var12;
               }
               break;
            case 4:
               var14 = var12;
         }
      }

      if (var14 > 0) {
         return 7340032 | var14 << 16 | highest(var5 & ~(1 << var14), 1) << 12;
      }

      if (var16 == 0 || var17 == 0 && var18 == 0) {
         if (var6 >= 5) {
            for (int var20 = 0; var20 < 4; var20++) {
               if (var3[var20] >= 5) {
                  return 5242880 | highest(var4[var20], 5);
               }
            }

            int var21 = straightHigh(var5);
            if (var21 > 0) {
               return 4194304 | var21 << 16;
            }
         }

         if (var16 > 0) {
            return 3145728 | var16 << 16 | highest(var5 & ~(1 << var16), 2) << 8;
         } else if (var18 > 0 && var11 > 0) {
            return 2097152 | var18 << 16 | var11 << 12 | highest(var5 & ~(1 << var18) & ~(1 << var11), 1) << 8;
         } else {
            return var18 > 0 ? 1048576 | var18 << 16 | highest(var5 & ~(1 << var18), 3) << 4 : highest(var5, 5);
         }
      } else {
         int var19 = Math.max(var17, var18);
         return 6291456 | var16 << 16 | var19 << 12;
      }
   }

   private static int highest(int var0, int var1) {
      int var2 = 0;
      int var3 = 0;

      for (int var4 = 14; var4 >= 2 && var3 < var1; var4--) {
         if ((var0 & 1 << var4) != 0) {
            var2 = var2 << 4 | var4;
            var3++;
         }
      }

      return var2 << 4 * (var1 - var3);
   }

   private static int straightHigh(int var0) {
      if ((var0 & 16384) != 0) {
         var0 |= 2;
      }

      for (int var1 = 14; var1 >= 5; var1--) {
         if ((var0 >> var1 - 4 & 31) == 31) {
            return var1;
         }
      }

      return 0;
   }

   public static final class Shoe {
      public static final int DECKS = 1;
      private final int[] cards = new int[52];
      private final long seed;
      private final BlackjackTable.Rng rng;
      private int next;

      public Shoe(long var1) {
         this.seed = var1;
         this.rng = new BlackjackTable.Rng(var1);
         this.shuffle();
      }

      public long seed() {
         return this.seed;
      }

      public int left() {
         return this.cards.length - this.next;
      }

      public void ensure(int var1) {
         if (this.left() < var1) {
            this.shuffle();
         }
      }

      public boolean needsShuffle(int var1) {
         return this.left() < var1;
      }

      public void shuffle() {
         for (int card = 0; card < this.cards.length; card++) {
            this.cards[card] = card;
         }

         for (int var4 = this.cards.length - 1; var4 > 0; var4--) {
            int var5 = this.rng.below(var4 + 1);
            int var3 = this.cards[var4];
            this.cards[var4] = this.cards[var5];
            this.cards[var5] = var3;
         }

         this.next = 0;
      }

      public int draw() {
         if (this.next >= this.cards.length) {
            this.shuffle();
         }

         return this.cards[this.next++];
      }
   }
}
