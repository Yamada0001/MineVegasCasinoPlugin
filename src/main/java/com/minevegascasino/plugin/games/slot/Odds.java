package com.minevegascasino.plugin.games.slot;

import com.minevegascasino.plugin.i18n.Lang;

import java.util.Random;

public final class Odds {
   private static final int LINEAR_PICK_LIMIT = 64;
   private final int[] weights;
   private final double[] pair;
   private final double[] triple;
   private final int totalWeight;
   private final int[] cum;
   private volatile Enumeration enumeration;

   private record Enumeration(double rtp, double hitRate) {}

   public Odds(int[] var1, double[] var2, double[] var3) {
      if (var1.length == 0) {
         throw new IllegalArgumentException(Lang.text("odds.error.no_symbols"));
      }

      if (var2.length == var1.length && var3.length == var1.length) {
         this.weights = var1.clone();
         this.pair = var2.clone();
         this.triple = var3.clone();
         int total = 0;
         this.cum = new int[this.weights.length];

         for (int i = 0; i < this.weights.length; i++) {
            int weight = this.weights[i];
            if (weight < 0) {
               throw new IllegalArgumentException(Lang.text("odds.error.negative_weight"));
            }
            if (weight > Integer.MAX_VALUE - total) {
               throw new IllegalArgumentException(Lang.text("config.warning.symbol-total-weight", Integer.MAX_VALUE));
            }

            total += weight;
            this.cum[i] = total;
         }

         if (total == 0) {
            throw new IllegalArgumentException(Lang.text("odds.error.zero_total_weight"));
         }

         this.totalWeight = total;
      } else {
         throw new IllegalArgumentException(Lang.text("odds.error.length_mismatch"));
      }
   }

   public int size() {
      return this.weights.length;
   }

   public int totalWeight() {
      return this.totalWeight;
   }

   public int weight(int var1) {
      return this.weights[var1];
   }

   public double pairPay(int var1) {
      return this.pair[var1];
   }

   public double triplePay(int var1) {
      return this.triple[var1];
   }

   public double probability(int var1) {
      return (double)this.weights[var1] / this.totalWeight;
   }

   public int pick(Random random) {
      int draw = random.nextInt(this.totalWeight);
      if (this.cum.length <= LINEAR_PICK_LIMIT) {
         for (int i = 0; i < this.cum.length; i++) {
            if (draw < this.cum[i]) return i;
         }
         return this.cum.length - 1;
      }

      // The first prefix strictly greater than draw stays in [low, high], even across zero weights.
      int low = 0, high = this.cum.length - 1;
      while (low < high) {
         int mid = (low + high) >>> 1;
         if (draw < this.cum[mid]) high = mid;
         else low = mid + 1;
      }
      return low;
   }

   public int[] spin(Random var1) {
      return new int[]{this.pick(var1), this.pick(var1), this.pick(var1)};
   }

   public double multiplier(int var1, int var2, int var3) {
      if (var1 != var2) {
         return 0.0;
      } else {
         return var2 == var3 ? this.triple[var1] : this.pair[var1];
      }
   }

   public boolean isTriple(int var1, int var2, int var3) {
      return var1 == var2 && var2 == var3;
   }

   public double rtp() {
      double var1 = 0.0;

      for (int var3 = 0; var3 < this.weights.length; var3++) {
         double var4 = this.probability(var3);
         double var6 = var4 * var4 * var4;
         double var8 = var4 * var4 - var6;
         var1 += var8 * this.pair[var3] + var6 * this.triple[var3];
      }

      return var1;
   }

   public double hitRate() {
      double var1 = 0.0;

      for (int var3 = 0; var3 < this.weights.length; var3++) {
         double var4 = this.probability(var3);
         var1 += var4 * var4;
      }

      return var1;
   }

   public double tripleRate() {
      double var1 = 0.0;

      for (int var3 = 0; var3 < this.weights.length; var3++) {
         double var4 = this.probability(var3);
         var1 += var4 * var4 * var4;
      }

      return var1;
   }

   public double rtpByEnumeration() { return enumerate().rtp(); }

   public double hitRateByEnumeration() { return enumerate().hitRate(); }

   private Enumeration enumerate() {
      Enumeration cached = this.enumeration;
      if (cached != null) return cached;
      double rtp = 0.0, hitRate = 0.0;
      // Unequal first reels always pay zero. Keep the original order of all nonzero terms.
      for (int first = 0; first < this.weights.length; first++) {
         double probability = this.probability(first);
         double firstTwo = probability * probability;
         for (int last = 0; last < this.weights.length; last++) {
            double payout = multiplier(first, first, last);
            if (payout != 0.0) {
               double outcome = firstTwo * this.probability(last);
               rtp += outcome * payout;
               hitRate += outcome;
            }
         }
      }
      cached = new Enumeration(rtp, hitRate);
      this.enumeration = cached;
      return cached;
   }
}
