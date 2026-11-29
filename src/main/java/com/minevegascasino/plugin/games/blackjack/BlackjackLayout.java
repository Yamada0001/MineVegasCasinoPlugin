package com.minevegascasino.plugin.games.blackjack;

public final class BlackjackLayout {
   public static final int COLUMNS = 4;
   public static final int ROWS = 2;
   public static final double FELT_Y = 13.5;
   public static final double CARD_Y = 13.8;
   public static final double LAYER = 0.06;
   public static final double[] DEALER_SLOT_X = new double[]{28.2, 35.8};
   public static final double DEALER_Z = 9.4;
   public static final double DEALER_FAN_START = 41.2;
   public static final double DEALER_FAN = 3.4;
   public static final double SHOE_X = 50.5;
   public static final double SHOE_Z = 3.0;
   public static final double SHOE_Y = 15.3;
   public static final double TRAY_X = 32.0;
   public static final double TRAY_Z = 3.4;
   public static final double SEAT_X = 32.0;
   public static final double SEAT_Z = 16.7;
   public static final double FAN = 3.0;

   private BlackjackLayout() {
   }

   public static double[] playerCard(int var0) {
      return new double[]{32.0 + (var0 - 0.5) * 3.0, 13.8 + 0.06 * var0, 16.7};
   }

   public static double[] dealerCard(int var0) {
      double var1 = var0 < 2 ? DEALER_SLOT_X[var0] : 41.2 + 3.4 * (var0 - 2);
      return new double[]{var1, 13.8 + 0.06 * var0, 9.4};
   }

   public static double[] card(boolean var0, int var1) {
      return var0 ? dealerCard(var1) : playerCard(var1);
   }

   public static double[] shoe() {
      return new double[]{50.5, 15.3, 3.0};
   }
}
