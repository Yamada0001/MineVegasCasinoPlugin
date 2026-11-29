package com.minevegascasino.plugin.util;

public final class Anim {
   static final double EPS = 0.001;

   private Anim() {
   }

   public static boolean moved(double var0, double var2) {
      return moved(var0, var2, 0.001);
   }

   public static boolean moved(double var0, double var2, double var4) {
      return !Double.isNaN(var0) && (Double.isNaN(var2) || Math.abs(var0 - var2) > var4);
   }
}
