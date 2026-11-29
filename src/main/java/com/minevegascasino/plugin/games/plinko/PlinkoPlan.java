package com.minevegascasino.plugin.games.plinko;

public final class PlinkoPlan {
   public static final int ROWS = 8;
   public static final double CENTRE_X = 24.0;
   public static final double CHUTE_Y = 38.5;
   public static final double ROW0_Y = 36.5;
   public static final double ROW_PITCH = 3.0;
   public static final double PIN_PITCH = 4.0;
   public static final double POCKET_LEFT = 8.0;
   public static final double POCKET_Y = 12.6;
   public static final double BALL_Z = 12.0;
   static final int ENTRY = 5;
   static final int PER_ROW = 6;
   static final int TAIL = 8;
   public static final int RESULT_DELAY = 6;
   public static final int HOLD = 30;
   public static final int POINTS = 10;
   private static final double[] PX = new double[10];
   private static final double[] PY = new double[10];
   private final int path;
   private final int pocket;
   private final int landTick;
   private final int resultTick;
   private final int endTick;

   public PlinkoPlan(long var1) {
      this(var1, -1);
   }

   public PlinkoPlan(long var1, int var3) {
      PlinkoPlan.Rng var4 = new PlinkoPlan.Rng(var1);
      if (var3 >= 0 && var3 < 9) {
         this.path = var3 == 0 ? 0 : (1 << var3) - 1;
         this.pocket = var3;
      } else {
         this.path = var4.below(256);
         this.pocket = Math.min(Integer.bitCount(this.path), 8);
      }

      this.landTick = 55;
      this.resultTick = this.landTick + 6;
      this.endTick = this.resultTick + 30;
   }

   public int path() {
      return this.path;
   }

   public int pocket() {
      return this.pocket;
   }

   public boolean right(int var1) {
      return (this.path >> var1 & 1) != 0;
   }

   public int landTick() {
      return this.landTick;
   }

   public int resultTick() {
      return this.resultTick;
   }

   public int endTick() {
      return this.endTick;
   }

   public static int pinsInRow(int var0) {
      return var0 + 3;
   }

   public static double pinX(int var0, int var1) {
      return 24.0 + (var1 - (var0 + 2) / 2.0) * 4.0;
   }

   public static double rowY(int var0) {
      return 36.5 - var0 * 3.0;
   }

   public static double pocketX(int var0) {
      return 8.0 + var0 * 4.0;
   }

   public int pinStruck(int var1) {
      return 1 + Integer.bitCount(this.path & (1 << var1) - 1);
   }

   public double px(int var1) {
      if (var1 <= 0) {
         return 24.0;
      } else {
         return var1 >= 9 ? pocketX(this.pocket) : pinX(var1 - 1, this.pinStruck(var1 - 1));
      }
   }

   public double py(int var1) {
      if (var1 <= 0) {
         return 38.5;
      } else {
         return var1 >= 9 ? 12.6 : rowY(var1 - 1);
      }
   }

   private static int segStart(int var0) {
      return var0 == 0 ? 0 : 5 + (var0 - 1) * 6;
   }

   private static int segLength(int var0) {
      if (var0 == 0) {
         return 5;
      } else {
         return var0 == 8 ? 8 : 6;
      }
   }

   private double pos(int var1, double var2, int var4) {
      double var5 = var4 == 0 ? this.px(var1) : this.py(var1);
      double var7 = var4 == 0 ? this.px(var1 + 1) : this.py(var1 + 1);
      if (var4 == 0) {
         double var9 = var2 * var2 * (3.0 - 2.0 * var2);
         double var11 = Math.sin(Math.PI * var2) * (var7 > var5 ? -0.55 : 0.55) * (1.0 - var2);
         return var5 + (var7 - var5) * var9 + var11;
      } else {
         return var5 + (var7 - var5) * (var2 * var2);
      }
   }

   public double[] at(double var1) {
      double var3 = Math.max(0.0, var1);
      if (var3 >= this.landTick) {
         double var11 = pocketX(this.pocket);
         double var12 = 12.6;
         double var9 = var3 - this.landTick;
         if (var9 < 4.0) {
            var12 += 0.5 * Math.sin(Math.PI * var9 / 4.0);
         }

         return new double[]{var11, var12};
      } else {
         for (int var5 = 0; var5 < 9; var5++) {
            int var6 = segStart(var5);
            int var7 = segLength(var5);
            if (var3 < var6 + var7) {
               double var8 = (var3 - var6) / var7;
               return new double[]{this.pos(var5, var8, 0), this.pos(var5, var8, 1)};
            }
         }

         return new double[]{pocketX(this.pocket), 12.6};
      }
   }

   public int segment(double var1) {
      for (int var3 = 0; var3 < 9; var3++) {
         if (var1 < segStart(var3) + segLength(var3)) {
            return var3;
         }
      }

      return 8;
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

      int below(int var1) {
         return (int)(this.next() * var1);
      }
   }
}
