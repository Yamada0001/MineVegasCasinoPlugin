package com.minevegascasino.plugin.games.roulette;

public final class RoulettePlan {
   public static final int POCKETS = 37;
   public static final double ANGLE = 0.16981581911296179;
   public static final double STOP_ANGLE = -Math.PI / 2;
   public static final int DURATION = 150;
   static final int BALL_REVS = 4;
   static final int ROTOR_REVS = 3;
   public static final int RESULT_DELAY = 8;
   public static final int HOLD = 26;
   private final int pocket;
   private final int color;
   private final int slot;
   private final double rotorFrom;
   private final double rotorTo;
   private final double ballFrom;
   private final int resultTick;
   private final int endTick;

   public RoulettePlan(int var1, double var2) {
      this.pocket = Math.floorMod(var1, 37);
      this.color = RouletteTable.color(this.pocket);
      this.slot = RouletteTable.slotOf(this.pocket);
      double var4 = (this.slot + 0.5) * 0.16981581911296179;
      this.rotorFrom = var2;
      double var6 = var4 - (-Math.PI / 2);
      double var8 = (var6 - var2) % (Math.PI * 2);
      if (var8 < 0.0) {
         var8 += Math.PI * 2;
      }

      var8 += Math.PI * 6;
      this.rotorTo = var2 + var8;
      this.ballFrom = 23.561944901923447;
      this.resultTick = 158;
      this.endTick = this.resultTick + 26;
   }

   public int pocket() {
      return this.pocket;
   }

   public int color() {
      return this.color;
   }

   public int slot() {
      return this.slot;
   }

   public int resultTick() {
      return this.resultTick;
   }

   public int endTick() {
      return this.endTick;
   }

   public double rotorFrom() {
      return this.rotorFrom;
   }

   public double rotorTo() {
      return this.rotorTo;
   }

   public double rotor(double var1) {
      double var3 = clamp(var1 / 150.0);
      double var5 = 1.0 - Math.pow(1.0 - var3, 3.0);
      return this.rotorFrom + (this.rotorTo - this.rotorFrom) * var5;
   }

   public double ball(double var1) {
      double var3 = clamp(var1 / 150.0);
      double var5 = 1.0 - Math.pow(1.0 - var3, 2.6);
      return this.ballFrom - (this.ballFrom - (-Math.PI / 2)) * var5;
   }

   public double track(double var1) {
      double var3 = clamp((var1 / 150.0 - 0.55) / 0.3);
      return 1.0 - var3 * var3 * (3.0 - 2.0 * var3);
   }

   public double ballHeight(double var1) {
      double var3 = this.track(var1);
      double var5 = Math.pow(Math.sin(Math.PI * clamp(var1 / 150.0)), 2.0);
      return 12.85 + 0.55 * var3 + 0.22 * (1.0 - var3) * var5;
   }

   public double ballRadius(double var1) {
      return 8.0 + 2.1 * this.track(var1);
   }

   public double[] ballXZ(double var1) {
      double var3 = this.ball(var1);
      double var5 = this.ballRadius(var1);
      return new double[]{16.0 + var5 * Math.cos(var3), 16.0 + var5 * Math.sin(var3)};
   }

   public boolean landed(double var1) {
      return var1 >= 150.0;
   }

   public static double norm(double var0) {
      double var2 = var0 % (Math.PI * 2);
      return var2 < 0.0 ? var2 + (Math.PI * 2) : var2;
   }

   private static double clamp(double var0) {
      return var0 == 0.0 ? var0 : Math.clamp(var0, 0.0, 1.0);
   }
}
