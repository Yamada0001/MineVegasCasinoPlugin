package com.minevegascasino.plugin.games.slot;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.config.SymbolDef;
import com.minevegascasino.plugin.games.shared.GameResults;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.machine.Payouts;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

public final class SpinTask extends GameResults.Animation {
   private static final double LEVER_SWING = -38.0;
   private static final int LAMP_LIT = 0;
   private static final int LAMP_MID = 1;
   private static final int LAMP_DIM = 2;
   private final MineVegasCasinoPlugin plugin;
   private final Machine machine;
   private final MachineRef machineRef;
   private final SymbolDef[] syms;
   private final double multiplier;
   private final long pay;
   private final int kind;
   private final SpinPlan plan;
   private final boolean[] stopped = new boolean[]{false, false, false};
   private final int[] lastWhole = new int[3];
   private final double[] lastAngle = new double[]{Double.NaN, Double.NaN, Double.NaN};
   private double lastLever = Double.NaN;
   private int lastLamp = -1;
   private volatile boolean done;

   public SpinTask(MineVegasCasinoPlugin var1, Machine var2, Player var3, int var4, int[] var5, double var6, long var8) {
      super(var3, var4);
      this.plugin = var1;
      this.machine = var2;
      this.machineRef = MachineRef.capture(var2);
      double payoutFactor = var2.payoutFactor(playerId());
      this.multiplier = var6 * payoutFactor;
      this.syms = new SymbolDef[3];
      int[] faces = new int[3];

      for (int var10 = 0; var10 < 3; var10++) {
         int var11 = Math.clamp(var5[var10], 0, var1.cfg().symbols.size() - 1);
         this.syms[var10] = var1.cfg().symbols.get(var11);
         faces[var10] = this.syms[var10].face();
      }

      this.pay = Payouts.scale(var8, payoutFactor);
      boolean var14 = var5[0] == var5[1] && var5[1] == var5[2];
      boolean var15 = var5[0] == var5[1];
      this.kind = var14 ? 4 : (var15 ? 2 : 0);
      double[] var12 = new double[3];

      for (int var13 = 0; var13 < 3; var13++) {
         var12[var13] = var2.reelTurn[var13];
         this.lastWhole[var13] = (int)Math.round(var12[var13]);
      }

      this.plan = new SpinPlan(var12, faces, this.kind, System.nanoTime());
   }

   @Override public Machine machine() { return machine; }
   @Override protected MineVegasCasinoPlugin plugin() { return plugin; }
   @Override protected MachineRef machineRef() { return machineRef; }
   @Override protected boolean done() { return done; }
   @Override protected void markDone() { done = true; }
   @Override protected long pay() { return pay; }

   @Override
   protected void start() {
      this.plugin.machines().setLabel(this.machine, Lang.text("game.slot.label-spinning"));
      this.plugin.machines().setLever(this.machine, 0.0, 3);
      this.plugin.machines().setLights(this.machine, 0);
      this.play(Sound.BLOCK_IRON_TRAPDOOR_OPEN, 0.7F, 1.4F);
   }

   @Override
   protected void tick() {
      double var1 = this.frame;

      for (int var3 = 0; var3 < 3; var3++) {
         double var4 = this.plan.turn(var3, var1);
         this.applyReel(var3, var4);
         if (!this.stopped[var3] && this.plan.landed(var3, var1)) {
            this.stopped[var3] = true;
            this.play(Sound.BLOCK_NOTE_BLOCK_PLING, 0.9F, 0.94F + 0.05F * var3);
            this.lastWhole[var3] = (int)Math.round(var4);
         } else if (!this.stopped[var3]) {
            int var6 = (int)Math.floor(var4);
            if (var6 != this.lastWhole[var3]) {
               this.lastWhole[var3] = var6;
               if (this.plan.tease && var3 == 2 || var4 > this.plan.finalTurn(var3) - 5.0) {
                  this.play(Sound.BLOCK_STONE_BUTTON_CLICK_ON, 0.3F, 0.9F + 0.12F * var3);
               }
            }
         }
      }

      double var7 = this.leverAngle(this.plan.lever(var1));
      if (Double.isNaN(this.lastLever) || Math.abs(var7 - this.lastLever) > 0.4) {
         this.lastLever = var7;
         this.plugin.machines().setLever(this.machine, var7, 1);
      }

      if (this.frame % 2 == 0) {
         int var5 = levelOf(this.plan.lamp(var1, this.kind));
         if (var5 != this.lastLamp) {
            this.lastLamp = var5;
            this.plugin.machines().setLights(this.machine, var5);
         }
      }

      int var8 = Math.max(0, this.plan.allLandedTick() - 12);
      if (this.frame >= SpinPlan.START[0] + 2 && this.frame % 7 == 0 && this.frame < var8) {
         this.play(Sound.BLOCK_NOTE_BLOCK_HAT, 0.32F, this.frame / 7 % 2 == 0 ? 1.0F : 0.96F);
      }

      advance(plan.resultTick, plan.endTick);
   }

   private double leverAngle(double var1) {
      double var3 = (var1 + 14.0) / 109.0;
      return var3 * -38.0;
   }

   private static int levelOf(double var0) {
      return var0 >= 0.75 ? 0 : (var0 >= 0.45 ? 1 : 2);
   }

   private void applyReel(int var1, double var2) {
      long var4 = Math.round(var2);
      int var6 = (int)Math.floorMod(var4, 8L);
      double var7 = -(var2 - var4) * 45.0;
      double var9 = Math.abs(this.plan.speed(var1, this.frame)) / 0.85;
      int var11 = var9 < 0.35 ? 0 : (var9 < 0.62 ? 1 : 2);
      this.machine.reelTurn[var1] = var2;
      if (Double.isNaN(this.lastAngle[var1])
         || !(Math.abs(var7 - this.lastAngle[var1]) < 0.05)
         || this.machine.reelFace[var1] != var6
         || this.machine.reelLevel[var1] != var11) {
         this.lastAngle[var1] = var7;
         this.plugin.machines().setDrum(this.machine, var1, var6, var11, var7, 1);
      }
   }

   @Override protected double multiplier() { return multiplier; }

   @Override
   protected String ledgerNote(boolean failed) {
      String names = syms[0].id() + "-" + syms[1].id() + "-" + syms[2].id();
      return Lang.text(failed ? "game.slot.ledger-payout-failed" : "game.slot.ledger-result", names, WheelGui.fmt(multiplier));
   }

   @Override
   protected void result(boolean broadcast) {
      var cfg = plugin.cfg();
      Machine source = machine;
      if (pay == 0) {
         announce(cfg.msgLose, Lang.text("game.slot.loss-result"), Lang.text("game.slot.loss-info"),
             player -> player.playSound(source.center(player.getWorld()), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7F, 0.7F));
         return;
      }
      boolean triple = kind == 4;
      String line = Msg.c(Msg.fill(triple ? cfg.msgTriple : cfg.msgPair, "name", syms[0].coloredName()));
      Sound sound = multiplier >= cfg.broadcastMin ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_PLAYER_LEVELUP;
      announce(winMessage(line), Lang.text(triple ? "game.slot.triple-result" : "game.slot.pair-result"),
          Lang.text("game.slot.win-result", syms[0].name(), pay),
          player -> player.playSound(source.center(player.getWorld()), sound, 0.9F, 1.0F));
      if (broadcast) broadcast(Lang.text("game.slot.broadcast", playerName, machine.name, line, WheelGui.fmt(multiplier), pay));
   }

   @Override
   protected void reset(boolean aborted) {
      if (aborted) {
         plugin.machines().setLights(machine, 0);
         plugin.machines().resetReels(machine);
         return;
      }
      plugin.machines().setLever(machine, 0.0, 4);
      plugin.machines().setLights(machine, 0);
      for (int reel = 0; reel < 3; reel++) {
         int face = (int)Math.floorMod(Math.round(machine.reelTurn[reel]), 8L);
         machine.reelTurn[reel] = face;
         plugin.machines().setDrum(machine, reel, face, 0, 0.0, 2);
      }
   }
}
