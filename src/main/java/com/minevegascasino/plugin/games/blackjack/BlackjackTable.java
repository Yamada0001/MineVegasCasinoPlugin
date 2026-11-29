package com.minevegascasino.plugin.games.blackjack;

import com.minevegascasino.plugin.i18n.Lang;

public final class BlackjackTable {
   public static final int DECKS = 6;
   public static final int CARDS = 52;
   public static final double MULT_WIN = 1.45;
   public static final double MULT_NATURAL = 2.0;
   public static final double MULT_PUSH = 1.0;
   public static final int LOSE = 0;
   public static final int PUSH = 1;
   public static final int WIN = 2;
   public static final int NATURAL = 3;
   public static final int DEALER_STAND = 17;
   private static final String[] RANK_NAME = new String[]{"A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K"};
   private static final String[] SUIT_NAME = new String[]{"♠", "♥", "♦", "♣"};
   private static final String[] SUIT_TAG = new String[]{"&f", "&c", "&c", "&f"};

   private BlackjackTable() {
   }

   public static int rank(int var0) {
      return Math.floorMod(var0, 13);
   }

   public static int suit(int var0) {
      return Math.floorMod(var0, 52) / 13;
   }

   public static int points(int var0) {
      int var1 = rank(var0);
      return var1 == 0 ? 11 : Math.min(var1 + 1, 10);
   }

   public static int total(int[] var0, int var1) {
      int var2 = 0;
      int var3 = 0;

      for (int var4 = 0; var4 < var1; var4++) {
         int var5 = points(var0[var4]);
         var2 += var5;
         if (var5 == 11) {
            var3++;
         }
      }

      while (var2 > 21 && var3 > 0) {
         var2 -= 10;
         var3--;
      }

      return var2;
   }

   public static boolean soft(int[] var0, int var1) {
      int var2 = 0;
      int var3 = 0;

      for (int var4 = 0; var4 < var1; var4++) {
         int var5 = points(var0[var4]);
         var2 += var5;
         if (var5 == 11) {
            var3++;
         }
      }

      while (var2 > 21 && var3 > 0) {
         var2 -= 10;
         var3--;
      }

      return var3 > 0;
   }

   public static boolean blackjack(int[] var0, int var1) {
      return var1 == 2 && total(var0, var1) == 21;
   }

   public static boolean bust(int[] var0, int var1) {
      return total(var0, var1) > 21;
   }

   public static boolean dealerHits(int[] var0, int var1) {
      return total(var0, var1) < 17;
   }

   public static int result(int[] var0, int var1, int[] var2, int var3) {
      int var4 = total(var0, var1);
      int var5 = total(var2, var3);
      boolean var6 = blackjack(var0, var1);
      boolean var7 = blackjack(var2, var3);
      if (var4 > 21) {
         return 0;
      } else if (var6 && var7) {
         return 1;
      } else if (var6) {
         return 3;
      } else if (var7) {
         return 0;
      } else if (var5 > 21) {
         return 2;
      } else if (var4 > var5) {
         return 2;
      } else {
         return var4 == var5 ? 1 : 0;
      }
   }

   public static double multiplier(int var0) {
      return switch (var0) {
         case 1 -> 1.0;
         case 2 -> 1.45;
         case 3 -> 2.0;
         default -> 0.0;
      };
   }

   public static long payout(int var0, int var1) {
      return var0 <= 0 ? 0L : Math.round(var0 * multiplier(var1));
   }

   public static String resultName(int var0) {
      return switch (var0) {
         case 1 -> Lang.text("blackjack.table.result.push");
         case 2 -> Lang.text("blackjack.table.result.win");
         case 3 -> Lang.text("blackjack.table.result.natural");
         default -> Lang.text("blackjack.table.result.loss");
      };
   }

   public static String resultTag(int var0) {
      return switch (var0) {
         case 1 -> "&e";
         case 2 -> "&a";
         case 3 -> "&6";
         default -> "&c";
      };
   }

   public static String cardName(int var0) {
      return SUIT_TAG[suit(var0)] + SUIT_NAME[suit(var0)] + RANK_NAME[rank(var0)];
   }

   public static String handName(int[] var0, int var1) {
      StringBuilder var2 = new StringBuilder();

      for (int var3 = 0; var3 < var1; var3++) {
         if (var3 > 0) {
            var2.append(' ');
         }

         var2.append(cardName(var0[var3]));
      }

      return var2.toString();
   }

   public static String totalName(int[] var0, int var1) {
      int var2 = total(var0, var1);
      if (var2 > 21) {
         return Lang.text("blackjack.table.total.bust", var2);
      }

      return Lang.text(soft(var0, var1) ? "blackjack.table.total.soft" : "blackjack.table.total.hard", var2);
   }

   public static final class Rng {
      private long state;

      public Rng(long var1) {
         this.state = var1;
      }

      long nextLong() {
         long var1 = this.state -= 7046029254386353131L;
         var1 = (var1 ^ var1 >>> 30) * -4658895280553007687L;
         var1 = (var1 ^ var1 >>> 27) * -7723592293110705685L;
         return var1 ^ var1 >>> 31;
      }

      double next() {
         return (this.nextLong() >>> 11) * 0x1.0p-53;
      }

      public int below(int var1) {
         return (int)(this.next() * var1);
      }
   }

   public static final class Shoe {
      private final int[] cards = new int[312];
      private final long seed;
      private final BlackjackTable.Rng rng;
      private int next;
      private int[] forced = new int[0];
      private int forcedNext;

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

      private void shuffle() {
         for (int var1 = 0; var1 < 6; var1++) {
            int var2 = 0;

            while (var2 < 52) {
               this.cards[var1 * 52 + var2] = var2++;
            }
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
         if (this.forcedNext < this.forced.length) {
            return this.forced[this.forcedNext++];
         }

         if (this.next >= this.cards.length) {
            this.shuffle();
         }

         return this.cards[this.next++];
      }

      public void forceNext(int... var1) {
         this.forced = var1 == null ? new int[0] : var1.clone();
         this.forcedNext = 0;
      }
   }
}
