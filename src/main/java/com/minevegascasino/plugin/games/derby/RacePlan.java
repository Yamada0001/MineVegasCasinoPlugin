package com.minevegascasino.plugin.games.derby;

import com.minevegascasino.plugin.i18n.Lang;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class RacePlan {
   public static final int LANES = 4;
   public static final int GATE_START = 6;
   public static final int GATE_TICKS = 10;
   public static final int GO = 24;
   public static final int RACE = 116;
   public static final int RESULT_DELAY = 14;
   public static final int HOLD = 44;
   public static final int RETURN = 36;
   public static final int GATE_CLOSE = 10;
   public static final double STRIDE_PX = 6.5;
   public static final double PITCH_MAX = 0.3;
   public static final double FULL_PACE_PX = 0.26;
   public static final double[] LANE_X = new double[]{6.0, 18.0, 30.0, 42.0};
   public static final double START_Z = 56.5;
   public static final double FINISH_Z = 6.5;
   public static final double TRAVEL = 46.0;
   public static final double DUCK_Y = 13.0;
   public static final double BED_TOP = 12.5;
   public static final double GATE_Z = 51.5;
   public static final double GATE_Y = 15.5;
   public static final double GATE_SINK = 3.6;
   private static final int SAMPLES = 480;
   private static final int ATTEMPTS = 48;
   private static final double COAST_TICKS = 5.0;

   private RacePlan() {
   }

   private static double smooth(double var0) {
      double var2 = Math.clamp(var0, 0.0, 1.0);
      return var2 * var2 * (3.0 - 2.0 * var2);
   }

   public static RacePlan.Plan plan(int var0, long var1) {
      if (var0 >= 0 && var0 < 4) {
         RacePlan.Rng var3 = new RacePlan.Rng(var1 ^ 25214903917L * (var0 + 1));
         double var4 = var3.next();
         int var6 = var4 < 0.35 ? 0 : (var4 < 0.65 ? 1 : 2);
         RacePlan.Plan var7 = null;
         double var8 = Double.NEGATIVE_INFINITY;
         RacePlan.Rng var10 = new RacePlan.Rng(var3.nextLong());

         for (int var11 = 0; var11 < 48; var11++) {
            int[] var12 = finishingTimes(var0, var3);
            double[][] var13 = new double[4][];

            for (int var14 = 0; var14 < 4; var14++) {
               boolean var15 = var14 == var0;
               double var16 = -0.65;
               double var18 = 0.65;
               if (var6 == 0) {
                  if (var15) {
                     var18 = -0.1;
                  } else {
                     var16 = -0.25;
                  }
               } else if (var6 == 1) {
                  if (var15) {
                     var16 = 0.1;
                  } else {
                     var18 = 0.25;
                  }
               }

               var13[var14] = progressTable(var3, var16, var18);
            }

            RacePlan.Plan var20 = new RacePlan.Plan(var0, var1, var12, var13, new RacePlan.Rng(var10.nextLong()));
            double var21 = score(var20, var6);
            if (var21 > var8) {
               var8 = var21;
               var7 = var20;
            }
         }

         return var7;
      } else {
         throw new IllegalArgumentException(Lang.text("race.plan.invalid_lane", var0));
      }
   }

   private static int[] finishingTimes(int var0, RacePlan.Rng var1) {
      int[] var2 = new int[3];
      int var3 = 0;

      for (int var4 = 0; var4 < 4; var4++) {
         if (var4 != var0) {
            var2[var3++] = var4;
         }
      }

      for (int var7 = var2.length - 1; var7 > 0; var7--) {
         int var5 = var1.below(var7 + 1);
         int var6 = var2[var7];
         var2[var7] = var2[var5];
         var2[var5] = var6;
      }

      int[] var8 = new int[4];
      var8[var0] = 116;
      int var9 = 5 + var1.below(10);

      for (int var10 = 0; var10 < var2.length; var10++) {
         var8[var2[var10]] = 116 + var9;
         var9 += 4 + var1.below(12 + 2 * var10);
      }

      return var8;
   }

   private static double[] progressTable(RacePlan.Rng var0, double var1, double var3) {
      double var5 = var0.range(var1, var3);
      double var7 = var0.range(0.7, 1.5);
      double var9 = var0.range(1.9, 3.4);
      double var11 = var0.range(0.14, 0.36);
      double var13 = var0.range(0.05, 0.2);
      double var15 = var0.next();
      double var17 = var0.next();
      double var19 = var0.range(-0.55, 0.85);
      double var21 = var0.range(0.18, 0.82);
      double var23 = var0.range(0.06, 0.13);
      double[] var25 = new double[481];
      double var26 = 0.0;

      for (int var28 = 0; var28 <= 480; var28++) {
         double var29 = var28 / 480.0;
         double var31 = (var29 - var21) / var23;
         double var33 = var5 * (1.0 - 2.0 * var29)
            + var11 * StrictMath.sin((Math.PI * 2) * (var7 * var29 + var15))
            + var13 * StrictMath.sin((Math.PI * 2) * (var9 * var29 + var17))
            + var19 * StrictMath.exp(-0.5 * var31 * var31);
         var33 = Math.clamp(var33, -0.9, 0.9);
         double var35 = StrictMath.exp(var33) * (0.12 + 0.88 * smooth(var29 / 0.07));
         if (var28 > 0) {
            var25[var28] = var25[var28 - 1] + 0.5 * (var26 + var35);
         }

         var26 = var35;
      }

      double var37 = var25[480];

      for (int var30 = 0; var30 <= 480; var30++) {
         var25[var30] /= var37;
      }

      var25[480] = 1.0;
      return var25;
   }

   private static double score(RacePlan.Plan var0, int var1) {
      int var2 = -1;
      int var3 = 0;
      double[] var4 = new double[4];
      int[] var5 = new int[4];
      int var6 = 0;
      int var7 = 0;
      double var8 = 0.0;

      for (int var10 = 1; var10 <= 116; var10++) {
         double var12 = -1.0;
         double var14 = 2.0;
         int var16 = 0;

         for (int var11 = 0; var11 < 4; var11++) {
            var4[var11] = var0.raceProgress(var11, var10);
            if (var4[var11] > var12) {
               var12 = var4[var11];
               var16 = var11;
            }

            var14 = Math.min(var14, var4[var11]);
         }

         if (var10 < 104.4 && var12 - var14 > 0.5) {
            return Double.NEGATIVE_INFINITY;
         }

         if (var10 >= 34.8) {
            var7++;
            if (var16 == var0.winner()) {
               var6++;
            }
         }

         if (var10 >= 63.800000000000004 && var10 <= 106.72) {
            var8 = Math.max(var8, var12 - var4[var0.winner()]);
         }

         if (var10 >= 12) {
            if (var2 < 0) {
               var2 = var16;
            } else if (var16 != var2 && var4[var16] - var4[var2] >= 0.012) {
               var2 = var16;
               var3++;
            }

            if (var10 == 58) {
               for (int var20 = 0; var20 < 4; var20++) {
                  int var17 = 0;

                  for (int var18 = 0; var18 < 4; var18++) {
                     if (var4[var18] > var4[var20]) {
                        var17++;
                     }
                  }

                  var5[var20] = var17;
               }
            }
         }
      }

      double var19 = 0.0;

      for (int var21 = 0; var21 < 4; var21++) {
         if (var21 != var0.winner()) {
            var19 = Math.max(var19, var4[var21]);
         }
      }

      if (var19 < 0.8) {
         return Double.NEGATIVE_INFINITY;
      }

      int var22 = 0;

      for (int var13 = 0; var13 < 4; var13++) {
         if (var5[var13] != var0.rank(var13)) {
            var22++;
         }
      }

      double var23 = 2.5 * Math.min(var3, 3) - 2.0 * Math.max(0, var3 - 4) + 6.0 * var19 + 0.4 * var22 - (var3 < 2 ? 6.0 : 0.0);
      double var15 = (double)var6 / var7;
      if (var1 == 0) {
         var23 += var8 >= 0.03 ? 6.0 : -6.0;
      } else if (var1 == 1) {
         var23 += var15 >= 0.7 ? 6.0 : -8.0 * (0.7 - var15);
      } else {
         var23 += var19 >= 0.94 ? 6.0 : -20.0 * (0.94 - var19);
      }

      return var23;
   }

   public static final class Plan {
      private final int winner;
      private final long seed;
      private final int[] finish;
      private final double[][] table;
      private final double[] coast;
      private final double[] tau;
      private final int[] rank;
      private final List<RacePlan.Quack> quacks;

      private Plan(int var1, long var2, int[] var4, double[][] var5, RacePlan.Rng var6) {
         this.winner = var1;
         this.seed = var2;
         this.finish = var4;
         this.table = var5;
         this.coast = new double[4];
         this.tau = new double[4];
         this.rank = new int[4];

         for (int var7 = 0; var7 < 4; var7++) {
            int var8 = 0;

            for (int var9 = 0; var9 < 4; var9++) {
               if (var4[var9] < var4[var7]) {
                  var8++;
               }
            }

            this.rank[var7] = var8;
            double[] var14 = var5[var7];
            double var10 = (var14[480] - var14[479]) * 480.0 / var4[var7];
            double var12 = 0.05434782608695652;
            this.coast[var7] = Math.min(var12, var10 * 5.0);
            this.tau[var7] = this.coast[var7] / var10;
         }

         this.quacks = Collections.unmodifiableList(this.makeQuacks(var6));
      }

      public int winner() {
         return this.winner;
      }

      public long seed() {
         return this.seed;
      }

      public int rank(int var1) {
         return this.rank[var1];
      }

      public int finishTick(int var1) {
         return 24 + this.finish[var1];
      }

      public int winnerFinishTick() {
         return 24 + this.finish[this.winner];
      }

      public int lastFinishTick() {
         int var1 = 0;

         for (int var5 : this.finish) {
            var1 = Math.max(var1, var5);
         }

         return 24 + var1;
      }

      public int resultTick() {
         return this.winnerFinishTick() + 14;
      }

      public int returnStartTick() {
         return this.lastFinishTick() + 44;
      }

      public int returnEndTick() {
         return this.returnStartTick() + 36;
      }

      public int endTick() {
         return this.returnEndTick() + 10;
      }

      public List<RacePlan.Quack> quacks() {
         return this.quacks;
      }

      public double raceProgress(int var1, double var2) {
         if (var2 <= 0.0) {
            return 0.0;
         } else {
            int var4 = this.finish[var1];
            if (var2 < var4) {
               double var5 = var2 / var4 * 480.0;
               int var7 = Math.min(479, (int)var5);
               double var8 = var5 - var7;
               return this.table[var1][var7] + (this.table[var1][var7 + 1] - this.table[var1][var7]) * var8;
            } else {
               return 1.0 + this.coast[var1] * (1.0 - StrictMath.exp(-(var2 - var4) / this.tau[var1]));
            }
         }
      }

      public double progress(int var1, double var2) {
         int var4 = this.returnStartTick();
         if (var2 < var4) {
            return this.raceProgress(var1, var2 - 24.0);
         }

         double var5 = this.raceProgress(var1, var4 - 24);
         return var5 * (1.0 - RacePlan.smooth((var2 - var4) / 36.0));
      }

      public double pace(int var1, double var2) {
         double var4 = 0.5;
         return (this.progress(var1, var2 + var4) - this.progress(var1, var2 - var4)) / (2.0 * var4);
      }

      public double gate(double var1) {
         double var3 = Math.clamp((var1 - 6.0) / 10.0, 0.0, 1.0);
         double var5 = Math.clamp((var1 - this.returnEndTick()) / 10.0, 0.0, 1.0);
         return (1.0 - (1.0 - var3) * (1.0 - var3)) * (1.0 - var5 * var5);
      }

      public void pose(int var1, double var2, RacePlan.Pose var4) {
         double var5 = this.progress(var1, var2);
         var4.z = 56.5 - var5 * 46.0;
         var4.pitch = 0.0;
         var4.lift = 0.0;
         int var7 = this.returnStartTick();
         byte var8 = 10;
         if (!(var2 < var8)) {
            if (var2 < 24.0) {
               double var15 = RacePlan.smooth((var2 - var8) / (24 - var8));
               double var16 = StrictMath.sin(var2 * 1.1 + var1 * 1.9);
               var4.pitch = 0.07 * var15 * var16;
               var4.lift = 0.12 * var15 * Math.abs(var16);
            } else {
               if (var2 < var7) {
                  double var9 = Math.abs(this.pace(var1, var2)) * 46.0;
                  double var11 = 0.3 * RacePlan.smooth(var9 / 0.26);
                  double var13 = var5 * 46.0 * 0.966643893412244 + var1 * 1.3;
                  var4.pitch = var11 * StrictMath.sin(var13);
                  if (var1 == this.winner && var2 >= this.finishTick(var1)) {
                     this.celebrate(var2 - this.finishTick(var1), var2, var7, var4);
                  }
               }
            }
         }
      }

      private void celebrate(double var1, double var3, int var5, RacePlan.Pose var6) {
         double var7 = RacePlan.smooth(var1 / 6.0);
         double var9 = 1.0 - RacePlan.smooth((var3 - (var5 - 14)) / 10.0);
         var6.pitch += 0.24 * var7 * var9;
         if (var1 < 33.0) {
            var6.lift = var6.lift + 2.0 * Math.abs(StrictMath.sin(Math.PI * var1 / 11.0)) * (1.0 - RacePlan.smooth((var1 - 22.0) / 11.0));
         }
      }

      private List<RacePlan.Quack> makeQuacks(RacePlan.Rng var1) {
         double[] var2 = new double[]{1.14, 0.97, 1.26, 0.8};
         ArrayList<RacePlan.Quack> var3 = new ArrayList<>();
         ArrayList<RacePlan.Quack> var4 = new ArrayList<>();

         for (int var5 = 0; var5 < 4; var5++) {
            if (this.rank[var5] == 0) {
               var3.add(new RacePlan.Quack(this.finishTick(var5), var5, 1.0F, voice(var1, var2[var5] * 1.05)));
            }

            if (this.rank[var5] == 1) {
               var3.add(new RacePlan.Quack(this.finishTick(var5), var5, 0.75F, voice(var1, var2[var5])));
            }
         }

         int[] var15 = shuffled(var1);

         for (int var6 = 0; var6 < 3; var6++) {
            var3.add(new RacePlan.Quack(10 + var6 * 3 + var1.below(3), var15[var6], 0.8F, voice(var1, var2[var15[var6]])));
         }

         for (int var16 = 0; var16 < 4; var16++) {
            double var9 = 24.0 + var1.range(10.0, 30.0);

            while (var9 < 24 + this.finish[var16] - 8) {
               var4.add(new RacePlan.Quack((int)var9, var16, (float)var1.range(0.62, 0.85), voice(var1, var2[var16])));
               double var7 = this.progressAt(var16, var9 - 24.0);
               var9 += var1.range(24.0, 42.0) * (1.0 - 0.35 * var7);
            }
         }

         ArrayList<RacePlan.Quack> var17 = new ArrayList<>();

         for (List<RacePlan.Quack> var20 : List.of(var3, var4)) {
            for (RacePlan.Quack var11 : var20) {
               boolean var12 = false;

               for (RacePlan.Quack var14 : var17) {
                  var12 |= Math.abs(var14.tick() - var11.tick()) < 3;
               }

               if (!var12) {
                  var17.add(var11);
               }
            }
         }

         var17.sort(java.util.Comparator.comparingInt(RacePlan.Quack::tick));
         return var17;
      }

      private double progressAt(int var1, double var2) {
         return Math.min(1.0, this.raceProgress(var1, var2));
      }

      private static float voice(RacePlan.Rng var0, double var1) {
         return (float)(var1 * var0.range(0.96, 1.04));
      }

      private static int[] shuffled(RacePlan.Rng var0) {
         int[] var1 = new int[]{0, 1, 2, 3};

         for (int var2 = 3; var2 > 0; var2--) {
            int var3 = var0.below(var2 + 1);
            int var4 = var1[var2];
            var1[var2] = var1[var3];
            var1[var3] = var4;
         }

         return var1;
      }
   }

   public static final class Pose {
      public double z;
      public double pitch;
      public double lift;

      public void set(double var1, double var3, double var5) {
         this.z = var1;
         this.pitch = var3;
         this.lift = var5;
      }
   }

   public record Quack(int tick, int lane, float volume, float pitch) {
   }

   static final class Rng {
      private long state;

      Rng(long var1) {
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

      double range(double var1, double var3) {
         return var1 + (var3 - var1) * this.next();
      }

      int below(int var1) {
         return (int)(this.next() * var1);
      }
   }
}
