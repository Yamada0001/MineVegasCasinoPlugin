package com.minevegascasino.plugin.games.slot;

import com.minevegascasino.plugin.i18n.Lang;

import java.util.Random;

public final class Odds {
   private final int[] weights;
   private final double[] pair;
   private final double[] triple;
   private final int totalWeight;
   private final int[] cum;

   public Odds(int[] var1, double[] var2, double[] var3) {
      if (var1.length == 0) {
         throw new IllegalArgumentException(Lang.text("odds.error.no_symbols"));
      }

      if (var2.length == var1.length && var3.length == var1.length) {
         this.weights = var1.clone();
         this.pair = var2.clone();
         this.triple = var3.clone();
         int var4 = 0;
         this.cum = new int[var1.length];

         for (int var5 = 0; var5 < var1.length; var5++) {
            if (var1[var5] < 0) {
               throw new IllegalArgumentException(Lang.text("odds.error.negative_weight"));
            }

            var4 += var1[var5];
            this.cum[var5] = var4;
         }

         if (var4 <= 0) {
            throw new IllegalArgumentException(Lang.text("odds.error.zero_total_weight"));
         }

         this.totalWeight = var4;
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

   public int pick(Random var1) {
      int var2 = var1.nextInt(this.totalWeight);

      for (int var3 = 0; var3 < this.cum.length; var3++) {
         if (var2 < this.cum[var3]) {
            return var3;
         }
      }

      return this.cum.length - 1;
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

   public double rtpByEnumeration() {
      double var1 = 0.0;

      for (int var3 = 0; var3 < this.weights.length; var3++) {
         double var4 = this.probability(var3);

         for (int var6 = 0; var6 < this.weights.length; var6++) {
            double var7 = this.probability(var6);

            for (int var9 = 0; var9 < this.weights.length; var9++) {
               double var10 = this.probability(var9);
               double var12 = this.multiplier(var3, var6, var9);
               if (var12 != 0.0) {
                  var1 += var4 * var7 * var10 * var12;
               }
            }
         }
      }

      return var1;
   }

   public double hitRateByEnumeration() {
      double var1 = 0.0;

      for (int var3 = 0; var3 < this.weights.length; var3++) {
         double var4 = this.probability(var3);

         for (int var6 = 0; var6 < this.weights.length; var6++) {
            double var7 = this.probability(var6);

            for (int var9 = 0; var9 < this.weights.length; var9++) {
               if (this.multiplier(var3, var6, var9) != 0.0) {
                  var1 += var4 * var7 * this.probability(var9);
               }
            }
         }
      }

      return var1;
   }
}
