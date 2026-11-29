package com.minevegascasino.plugin;

final class Anim {
   static final double EPS = 0.001;

   private Anim() {
   }

   static boolean moved(double var0, double var2) {
      return moved(var0, var2, 0.001);
   }

   static boolean moved(double var0, double var2, double var4) {
      return Double.isNaN(var0) ? false : Double.isNaN(var2) || Math.abs(var0 - var2) > var4;
   }
}
