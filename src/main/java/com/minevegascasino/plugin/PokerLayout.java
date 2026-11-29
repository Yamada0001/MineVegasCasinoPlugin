package com.minevegascasino.plugin;

public final class PokerLayout {
   public static final int COLUMNS = 4;
   public static final int ROWS = 3;
   public static final int SEATS = 3;
   public static final int SEAT_MIDDLE = 1;
   public static final double FELT_Y = 13.5;
   public static final double CARD_Y = 13.8;
   public static final double LAYER = 0.06;
   public static final double[] SEAT_X = new double[]{17.0, 32.0, 47.0};
   public static final double SEAT_CARD_DX = 2.9;
   public static final double SEAT_CARD_Z = 24.8;
   public static final double[] BOARD_X = new double[]{18.0, 25.0, 32.0, 39.0, 46.0};
   public static final double BOARD_Z = 16.8;
   public static final double[] DEALER_SLOT_X = new double[]{28.2, 35.8};
   public static final double DEALER_Z = 9.4;
   public static final double DEPTH = 40.0;
   public static final double CARD_YAW = -Math.PI / 2;
   public static final double SHOE_X = 32.0;
   public static final double SHOE_Y = 15.3;
   public static final double SHOE_Z = 3.4;

   private PokerLayout() {
   }

   public static double[] seatCard(int var0, int var1) {
      int var2 = clampSeat(var0);
      double var3 = SEAT_X[var2] + (var1 == 0 ? -2.9 : 2.9);
      return new double[]{var3, 13.8 + 0.06 * var1, 24.8};
   }

   public static double[] dealerCard(int var0) {
      double var1 = DEALER_SLOT_X[Math.max(0, Math.min(1, var0))];
      return new double[]{var1, 13.8 + 0.06 * var0, 9.4};
   }

   public static double[] boardCard(int var0) {
      int var1 = Math.max(0, Math.min(BOARD_X.length - 1, var0));
      return new double[]{BOARD_X[var1], 13.8 + 0.06 * var0, 16.8};
   }

   public static double[] shoe() {
      return new double[]{32.0, 15.3, 3.4};
   }

   static int clampSeat(int var0) {
      return Math.max(0, Math.min(2, var0));
   }
}
