package com.minevegascasino.plugin;

public final class WheelPlan {
   public static final int SEGMENTS = 16;
   public static final double DEGREES = 22.5;
   public static final int START = 4;
   public static final int ACCEL = 16;
   public static final double SPEED = 1.05;
   private static final int CRUISE = 16;
   private static final int JITTER = 6;
   private static final double MIN_BRAKE = 64.0;
   private static final double POWER_MIN = 2.2;
   private static final double POWER_MAX = 2.7;
   private static final double EPSILON = 3.0E-4;
   public static final double RECOIL = 0.06;
   public static final int RECOIL_TICKS = 12;
   public static final double CLICK_SPEED = 0.6;
   public static final int RESULT_DELAY = 8;
   private static final int[] CELEBRATION = new int[]{24, 30, 32, 56, 110};
   private static final int[] READY = new int[]{0, 0, 0, 10, 40};
   private final int from;
   private final int stop;
   private final long seed;
   private final int cruise;
   private final double power;
   private final double x0;
   private final double tb;
   private final double xb;
   private final double distance;
   private final double brakeTime;
   private final double land;
   private final double finalTurn;
   private final int resultTick;
   private final int endTick;
   private final int kind;

   WheelPlan(int var1, int var2, long var3, int var5) {
      this.from = Math.floorMod(var1, 16);
      this.stop = Math.floorMod(var2, 16);
      this.seed = var3;
      this.kind = var5;
      WheelPlan.Rng var6 = new WheelPlan.Rng(var3);
      this.cruise = 16 + var6.below(7);
      this.power = 2.2 + 0.5 * var6.next();
      this.x0 = restTurn(this.from);
      this.tb = 20 + this.cruise;
      this.xb = this.x0 + 8.4 + 1.05 * this.cruise;
      double var7 = restTurn(this.stop);
      double var9 = (var7 - (this.xb + 64.0)) % 16.0;
      if (var9 < 0.0) {
         var9 += 16.0;
      }

      this.distance = 64.0 + var9;
      this.brakeTime = this.distance * this.power / 1.049685;
      this.land = this.tb + this.brakeTime * (1.0 - StrictMath.pow(3.0E-4, 1.0 / this.power));
      this.finalTurn = Math.rint(this.xb + this.distance);
      this.resultTick = (int)Math.ceil(this.land) + 8;
      this.endTick = this.resultTick + CELEBRATION[var5];
   }

   public static double restTurn(int var0) {
      return -Math.floorMod(var0, 16);
   }

   private static double smooth(double var0) {
      double var2 = Math.max(0.0, Math.min(1.0, var0));
      return var2 * var2 * (3.0 - 2.0 * var2);
   }

   private static double recoil(double var0) {
      return !(var0 <= 0.0) && !(var0 >= 12.0) ? -0.06 * StrictMath.exp(-var0 / 2.4) * StrictMath.sin((Math.PI * 2) * var0 / 4.6) : 0.0;
   }

   public double turn(double var1) {
      if (var1 <= 4.0) {
         return this.x0;
      } else if (var1 < 20.0) {
         double var5 = (var1 - 4.0) / 16.0;
         return this.x0 + 16.8 * (var5 * var5 * var5 - 0.5 * var5 * var5 * var5 * var5);
      } else if (var1 < this.tb) {
         return this.x0 + 8.4 + 1.05 * (var1 - 4.0 - 16.0);
      } else if (var1 < this.land) {
         double var3 = (var1 - this.tb) / this.brakeTime;
         return this.xb + this.distance * (1.0 - StrictMath.pow(1.0 - var3, this.power)) / 0.9997;
      } else {
         return this.finalTurn + recoil(var1 - this.land);
      }
   }

   public double speed(double var1) {
      if (var1 <= 4.0 || var1 >= this.land) {
         return 0.0;
      } else if (var1 < 20.0) {
         return 1.05 * smooth((var1 - 4.0) / 16.0);
      } else {
         return var1 < this.tb ? 1.05 : 1.05 * StrictMath.pow(1.0 - (var1 - this.tb) / this.brakeTime, this.power - 1.0);
      }
   }

   public double angle(double var1) {
      return this.turn(var1) * 22.5;
   }

   public int from() {
      return this.from;
   }

   public int stop() {
      return this.stop;
   }

   public long seed() {
      return this.seed;
   }

   public int kind() {
      return this.kind;
   }

   public int landTick() {
      return (int)Math.ceil(this.land);
   }

   public boolean landed(double var1) {
      return var1 >= this.land;
   }

   public int resultTick() {
      return this.resultTick;
   }

   public int endTick() {
      return this.endTick;
   }

   public int readyTick() {
      return this.resultTick + READY[this.kind];
   }

   public int celebration() {
      return CELEBRATION[this.kind];
   }

   public boolean celebrating(double var1) {
      double var3 = var1 - this.resultTick;
      return var3 >= 0.0 && var3 < CELEBRATION[this.kind] && this.kind >= 3;
   }

   public boolean flash(double var1) {
      return this.celebrating(var1) && (int)Math.floor((var1 - this.resultTick) / 4.0) % 2 != 0;
   }

   public int bulbs(double var1) {
      if (var1 >= 0.0 && var1 < this.land) {
         long var6 = (long)Math.floor(this.turn(var1) / 2.0);
         return (int)Math.floorMod(var6, 4L);
      }

      if (this.celebrating(var1)) {
         double var3 = var1 - this.resultTick;
         if (this.kind == 4) {
            int var7 = (int)Math.floor(var3 / 3.0);
            return var7 % 2 == 0 ? 6 : 7;
         } else {
            int var5 = (int)Math.floor(var3 / 4.0);
            return var5 % 2 == 0 ? 4 : 5;
         }
      } else {
         return 4;
      }
   }

   static final class Rng {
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
         return (this.nextLong() >>> 11) * 0x1.0p-53;
      }

      int below(int var1) {
         return (int)(this.next() * var1);
      }
   }
}
