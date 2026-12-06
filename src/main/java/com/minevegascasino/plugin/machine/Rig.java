package com.minevegascasino.plugin.machine;

import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.key.Key;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class Rig {
   static final String[] BODY = new String[]{"lower", "upper", "top"};
   static final double[] DRUM_X0 = new double[]{-0.5, 5.5, 11.5};
   static final double DRUM_WIDTH = 5.0;
   static final double AXIS_Y = 25.75;
   static final double AXIS_Z = 4.497182503956605;
   static final double[] LEVER_PIVOT = new double[]{20.6, 9.5, 8.0};
   static final double[] LIGHTS_PIVOT = new double[]{8.0, 40.0, 8.0};
   static final int FACES = 8;
   static final double DEGREES_PER_FACE = 45.0;
   static final double LEVER_REST = 0.0;
   static final Quaternionf R180 = new Quaternionf().rotationY((float) Math.PI);
   static final double WHEEL_AXLE_X = 8.0;
   static final double WHEEL_AXLE_Y = 11.0;
   static final double WHEEL_PLATE_Z = 11.0;
   static final double WHEEL_HINGE_X = 8.0;
   static final double WHEEL_HINGE_Y = 30.0;
   static final double ROULETTE_CENTRE = 16.0;

   private Rig() {
   }

   static ItemStack model(String var0) {
      ItemStack var1 = ItemStack.of(Material.PAPER);
      var1.setData(DataComponentTypes.ITEM_MODEL, Key.key(var0));
      return var1;
   }

   static String bodyKey(int var0) {
      return "roulettecasino:block/slot_machine_" + BODY[var0];
   }

   static String drumKey(int var0, int var1, int var2) {
      return "minevegascasino:block/drum_" + var0 + "_" + var1 + "_" + var2;
   }

   static String leverKey() {
      return "minevegascasino:block/lever";
   }

   static String lightsKey(int var0) {
      return "minevegascasino:block/lights_" + Math.floorMod(var0, 3);
   }

   static String wheelBodyKey(int var0) {
      return "roulettecasino:block/fortune_wheel_" + var0;
   }

   static String wheelFaceKey(int var0) {
      return "minevegascasino:block/wheel_face_" + Math.floorMod(var0, 3);
   }

   static String wheelBulbsKey(int var0) {
      return "minevegascasino:block/wheel_bulbs_" + Math.floorMod(var0, 8);
   }

   static String wheelPennantKey() {
      return "minevegascasino:block/wheel_pennant";
   }

   static String derbyBodyKey(int var0) {
      return "roulettecasino:block/duck_derby_" + var0;
   }

   static String derbyDuckKey(int var0) {
      return "minevegascasino:block/derby_duck_" + Math.floorMod(var0, 4);
   }

   static String derbyGateKey() {
      return "minevegascasino:block/derby_gate";
   }

   static String derbySignKey(int var0) {
      return "minevegascasino:block/derby_sign_" + Math.floorMod(var0, 4);
   }

   static String rouletteBodyKey(int var0) {
      return "roulettecasino:block/roulette_body_" + Math.floorMod(var0, 4);
   }

   static String rouletteRotorKey() {
      return "minevegascasino:block/roulette_rotor";
   }

   static String rouletteBallKey() {
      return "minevegascasino:block/roulette_ball";
   }

   static Vector3f rouletteCell(int var0) {
      return new Vector3f(var0 & 1, 0.0F, var0 >> 1);
   }

   static String blackjackBodyKey(int var0) {
      return "roulettecasino:block/blackjack_" + Math.floorMod(var0, 8);
   }

   static String blackjackCardKey(int var0) {
      return var0 < 0 ? "minevegascasino:block/bj_card_back" : "minevegascasino:block/bj_card_" + var0;
   }

   static Vector3f blackjackCell(int var0) {
      int row = var0 / 4;
      return new Vector3f(var0 % 4 - 1, 0.0F, (float) row);
   }

   static Vector3f bjPoint(double var0, double var2, double var4) {
      return point(var0 - 16.0, var2, var4);
   }

   static String pokerBodyKey(int var0) {
      return "roulettecasino:block/poker_" + Math.floorMod(var0, 12);
   }

   static Vector3f pokerCell(int var0) {
      int row = var0 / 4 - 1;
      return new Vector3f(var0 % 4 - 1, 0.0F, (float) row);
   }

   static Vector3f pokerPoint(double var0, double var2, double var4) {
      return point(var0 - 16.0, var2, var4 - 16.0);
   }

   static Transformation pokerCard(int var0, Vector3f var1, float var2) {
      Quaternionf var3 = facing(var0);
      Vector3f var4 = var3.transform(new Vector3f(var1), new Vector3f());
      Quaternionf var5 = new Quaternionf().rotationY((float) (-Math.PI / 2));
      return new Transformation(var4, new Quaternionf(var3).mul(var5).mul(R180), new Vector3f(var2, 1.0F, var2), new Quaternionf());
   }

   static Transformation card(int var0, Vector3f var1, float var2) {
      Quaternionf var3 = facing(var0);
      Vector3f var4 = var3.transform(new Vector3f(var1), new Vector3f());
      return new Transformation(var4, new Quaternionf(var3).mul(R180), new Vector3f(var2, 1.0F, var2), new Quaternionf());
   }

   static String plinkoBodyKey(int var0) {
      return "roulettecasino:block/plinko_" + var0;
   }

   static String plinkoBallKey() {
      return "minevegascasino:block/plinko_ball";
   }

   static String plinkoRimKey(boolean var0) {
      return "minevegascasino:block/plinko_rim_" + (var0 ? "on" : "off");
   }

   static Vector3f plinkoPoint(double var0, double var2, double var4) {
      // The board grid now starts at the anchor block; pin/pocket coordinates stay in board space.
      return point(var0 - 16.0, var2, var4);
   }

   static Vector3f plinkoCell(int cell) {
      return wheelCell(cell);
   }

   static Vector3f dpoint(double var0, double var2, double var4) {
      return point(var0 - 16.0, var2, var4 - 48.0);
   }

   static Vector3f wheelCell(int var0) {
      // Rows run upward from the anchor so the stacked body never sinks below its base block.
      int row = var0 / 3;
      return new Vector3f(var0 % 3 - 1, (float) row, 0.0F);
   }

   static Vector3f derbyCell(int var0) {
      int row = var0 / 3 - 3;
      return new Vector3f(var0 % 3 - 1, 0.0F, (float) row);
   }

   static double drumCentreX(int var0) {
      return DRUM_X0[var0] + 2.5;
   }

   static int turns(float var0) {
      return Math.floorMod(Math.round(var0 / 90.0F), 4);
   }

   static Quaternionf facing(int var0) {
      return new Quaternionf().rotationY((float)(-var0 * Math.PI / 2.0));
   }

   static Vector3f point(double var0, double var2, double var4) {
      return new Vector3f((float)((var0 - 8.0) / 16.0), (float)(var2 / 16.0), (float)((var4 - 8.0) / 16.0));
   }

   static Transformation part(int var0, Vector3f var1, Quaternionf var2, float var3) {
      Quaternionf var4 = facing(var0);
      Vector3f var5 = var4.transform(new Vector3f(var1), new Vector3f());
      Quaternionf var6 = new Quaternionf(var4).mul(var2).mul(R180);
      return new Transformation(var5, var6, new Vector3f(var3, var3, var3), new Quaternionf());
   }

   static Transformation part(int var0, Vector3f var1) {
      return part(var0, var1, new Quaternionf(), 1.0F);
   }
}
