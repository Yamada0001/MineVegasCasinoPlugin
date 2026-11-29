package com.minevegascasino.plugin;

final class SpinPlan {
   static final int[] START = new int[]{6, 8, 10};
   private static final int[] CRUISE = new int[]{16, 30, 44};
   private static final int GAP = 8;
   static final int RESULT_DELAY = 10;
   static final int[] CELEBRATION = new int[]{24, 30, 44, 60, 96};
   private static final int LEVER_DOWN = 8;
   private static final int LEVER_HOLD = 2;
   private static final int LEVER_BACK = 16;
   static final double LEVER_REST = -14.0;
   static final double LEVER_PULLED = 95.0;
   static final double SPEED = 0.85;
   private final SpinPlan.Reel[] reels = new SpinPlan.Reel[3];
   final boolean tease;
   final int resultTick;
   final int endTick;

   SpinPlan(double[] var1, int[] var2, int var3, long var4) {
      this.tease = var2[0] == var2[1];
      SpinPlan.Rng var6 = new SpinPlan.Rng(var4);
      double var7 = -1.0E9;

      for (int var9 = 0; var9 < 3; var9++) {
         int var10 = Math.floorMod((int)Math.round(var1[var9]), 8);
         int var11 = CRUISE[var9] + var6.below(5);
         boolean var12 = this.tease && var9 == 2;
         SpinPlan.Reel var13 = build(var9, var10, Math.floorMod(var2[var9], 8), var11, var12);

         while (var13.land < var7 + 8.0) {
            var13 = build(var9, var10, Math.floorMod(var2[var9], 8), ++var11, var12);
         }

         this.reels[var9] = var13;
         var7 = var13.land;
      }

      this.resultTick = (int)Math.ceil(this.reels[2].land) + 10;
      this.endTick = this.resultTick + CELEBRATION[Math.max(0, Math.min(CELEBRATION.length - 1, var3))];
   }

   private static SpinPlan.Reel build(int var0, int var1, int var2, int var3, boolean var4) {
      SpinPlan.Reel var5 = new SpinPlan.Reel(START[var0], var1);
      var5.add(6.0, 0.14166666666666666);
      var5.add(var3, 0.0);
      if (!var4) {
         double var6 = 3.4;
         double var8 = var6 + align(var5.turn + var6, var2);
         double var10 = 2.0 * var8 / 0.85;
         var5.add(var10, -0.85 / var10);
      } else {
         double var16 = 2.55;
         double var17 = 26.0;
         double var18 = var16 + 0.2 * var17;
         double var12 = var18 + align(var5.turn + var18, var2);
         double var14 = (var12 - var16) / var17;
         var5.add(6.0, (var14 - 0.85) / 6.0);
         var5.add(20.0, 0.0);
         var5.add(6.0, -var14 / 6.0);
      }

      var5.finish();
      return var5;
   }

   private static double align(double var0, int var2) {
      double var3 = (var2 - var0) % 8.0;
      return var3 < 0.0 ? var3 + 8.0 : var3;
   }

   double turn(int var1, double var2) {
      return this.reels[var1].turnAt(var2);
   }

   double speed(int var1, double var2) {
      return this.reels[var1].speedAt(var2);
   }

   int landTick(int var1) {
      return (int)Math.ceil(this.reels[var1].land);
   }

   double finalTurn(int var1) {
      return this.reels[var1].finalTurn;
   }

   boolean landed(int var1, double var2) {
      return var2 >= this.reels[var1].land;
   }

   int allLandedTick() {
      return this.landTick(2);
   }

   double lever(double var1) {
      if (var1 <= 0.0) {
         return -14.0;
      }

      if (var1 < 8.0) {
         double var7 = var1 / 8.0;
         return -14.0 + 109.0 * var7 * var7 * (3.0 - 2.0 * var7);
      }

      if (var1 < 10.0) {
         return 95.0;
      }

      double var3 = (var1 - 8.0 - 2.0) / 16.0;
      if (var3 >= 1.0) {
         return -14.0;
      }

      double var5 = 1.0 - (1.0 - var3) * (1.0 - var3) * (1.0 - var3);
      return 95.0 + -109.0 * var5;
   }

   private boolean spinning(double var1) {
      return var1 >= 0.0 && var1 < this.reels[2].land;
   }

   private boolean celebrating(double var1, int var3) {
      double var4 = var1 - this.resultTick;
      return var4 >= 0.0 && var4 < CELEBRATION[Math.max(0, Math.min(CELEBRATION.length - 1, var3))] && var3 >= 2;
   }

   double lamp(double var1, int var3) {
      if (this.spinning(var1)) {
         return (int)Math.floor(var1 / 4.0) % 2 == 0 ? 1.0 : 0.4;
      } else if (this.celebrating(var1, var3)) {
         int var4 = var3 >= 4 ? 2 : 4;
         return (int)Math.floor((var1 - this.resultTick) / var4) % 2 == 0 ? 1.0 : 0.3;
      } else {
         return 1.0;
      }
   }

   double bulb(int var1, double var2, int var4) {
      if (this.spinning(var2)) {
         return ((int)Math.floor(var2 / 2.0) + var1) % 3 == 0 ? 1.0 : 0.22;
      }

      if (this.celebrating(var2, var4)) {
         int var5 = (int)Math.floor((var2 - this.resultTick) / (var4 >= 4 ? 3.0 : 4.0));
         if (var4 >= 4) {
            return (var5 + var1) % 2 == 0 ? 1.0 : 0.22;
         } else {
            return var5 % 2 == 0 ? 1.0 : 0.22;
         }
      } else {
         return 1.0;
      }
   }

   private static double recoil(double var0) {
      return !(var0 <= 0.0) && !(var0 >= 12.0) ? -0.1 * StrictMath.exp(-var0 / 2.2) * StrictMath.sin((Math.PI * 2) * var0 / 4.5) : 0.0;
   }

   private static final class Reel {
      final double[] t0 = new double[8];
      final double[] turn0 = new double[8];
      final double[] v0 = new double[8];
      final double[] acc = new double[8];
      int count;
      double land;
      double finalTurn;
      private double t;
      private double turn;
      private double v;

      Reel(double var1, double var3) {
         this.t = var1;
         this.turn = var3;
         this.t0[0] = var1;
         this.turn0[0] = var3;
      }

      void add(double var1, double var3) {
         this.t0[this.count] = this.t;
         this.turn0[this.count] = this.turn;
         this.v0[this.count] = this.v;
         this.acc[this.count] = var3;
         this.count++;
         this.turn = this.turn + (this.v * var1 + 0.5 * var3 * var1 * var1);
         this.v += var3 * var1;
         this.t += var1;
      }

      void finish() {
         this.land = this.t;
         this.finalTurn = Math.rint(this.turn);
      }

      double turnAt(double var1) {
         if (var1 <= this.t0[0]) {
            return this.turn0[0];
         }

         if (var1 >= this.land) {
            return this.finalTurn + SpinPlan.recoil(var1 - this.land);
         }

         int var3 = this.count - 1;

         while (var3 > 0 && var1 < this.t0[var3]) {
            var3--;
         }

         double var4 = var1 - this.t0[var3];
         return this.turn0[var3] + this.v0[var3] * var4 + 0.5 * this.acc[var3] * var4 * var4;
      }

      double speedAt(double var1) {
         if (!(var1 <= this.t0[0]) && !(var1 >= this.land)) {
            int var3 = this.count - 1;

            while (var3 > 0 && var1 < this.t0[var3]) {
               var3--;
            }

            return this.v0[var3] + this.acc[var3] * (var1 - this.t0[var3]);
         } else {
            return 0.0;
         }
      }
   }

   private static final class Rng {
      private long state;

      Rng(long var1) {
         this.state = var1;
      }

      long nextLong() {
         long var1 = this.state += -7046029254386353131L;
         var1 = (var1 ^ var1 >>> 30) * -4658895280553007687L;
         var1 = (var1 ^ var1 >>> 27) * -7723592293110705685L;
         return var1 ^ var1 >>> 31;
      }

      double next() {
         return (this.nextLong() >>> 11) * 1.110223E-16;
      }

      int below(int var1) {
         return (int)(this.next() * var1);
      }
   }
}
