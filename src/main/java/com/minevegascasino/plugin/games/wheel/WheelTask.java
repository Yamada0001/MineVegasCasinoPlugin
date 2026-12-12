package com.minevegascasino.plugin.games.wheel;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.games.shared.GameResults;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.machine.Payouts;
import com.minevegascasino.plugin.util.Anim;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

public final class WheelTask extends GameResults.Animation {
   private final MineVegasCasinoPlugin plugin;
   private final Machine machine;
   private final MachineRef machineRef;
   private final int segment;
   private final long pay;
   private final WheelPlan plan;
   private int lastBulbs = -1;
   private double lastWhole = Double.NEGATIVE_INFINITY;
   private double lastPennant = Double.NaN;
   private double lastPlateTurn = Double.NaN;
   private int lastPlateFace = -1;
   private volatile boolean done;

   public WheelTask(MineVegasCasinoPlugin var1, Machine var2, Player var3, int var4, int var5, long var6) {
      super(var3, var4);
      this.plugin = var1;
      this.machine = var2;
      this.machineRef = MachineRef.capture(var2);
      double payoutFactor = var2.payoutFactor(playerId());
      this.segment = var5;
      int quarters = WheelTable.quarters(var5);
      this.pay = Payouts.scale(var6, payoutFactor);
      this.plan = new WheelPlan(var2.wheelStop, var5, System.nanoTime(), WheelTable.kindOf(quarters));
   }

   @Override public Machine machine() { return machine; }
   @Override protected MineVegasCasinoPlugin plugin() { return plugin; }
   @Override protected MachineRef machineRef() { return machineRef; }
   @Override protected boolean done() { return done; }
   @Override protected void markDone() { done = true; }
   @Override protected long pay() { return pay; }

   @Override
   protected void start() {
      this.plugin.machines().setLabel(this.machine, Lang.text("game.wheel.label-spinning"));
      this.plugin.machines().setPennant(this.machine, 0.0, 0);
      this.play(Sound.BLOCK_IRON_TRAPDOOR_OPEN, 0.7F, 1.2F);
   }

   @Override
   protected void tick() {
      double var1 = this.frame;
      double var3 = this.plan.turn(var1);
      double var5 = this.plan.speed(var1);
      int var7 = var5 >= 0.85 ? 2 : (var5 >= 0.6 ? 1 : 0);
      if (Anim.moved(var3, this.lastPlateTurn) || var7 != this.lastPlateFace) {
         this.lastPlateTurn = var3;
         this.lastPlateFace = var7;
         this.plugin.machines().setWheelPlate(this.machine, var3, var7, 1);
      }

      this.machine.busy = true;
      int var8 = this.plan.bulbs(var1);
      if (var8 != this.lastBulbs) {
         this.lastBulbs = var8;
         this.plugin.machines().setWheelBulbs(this.machine, var8);
      }

      double var9 = this.pennantAngle(var1, var5);
      if (Anim.moved(var9, this.lastPennant, 0.4)) {
         this.lastPennant = var9;
         this.plugin.machines().setPennant(this.machine, var9, 1);
      }

      if (this.frame % 7 == 0 && var5 > 0.3) {
         this.play(Sound.BLOCK_FIRE_EXTINGUISH, 0.16F, 0.55F + 0.5F * (float)Math.min(1.0, var5 / 1.05));
      }

      double var11 = Math.floor(var3);
      if (var11 != this.lastWhole && var5 > 0.0 && var5 < 0.6) {
         this.lastWhole = var11;
         this.play(Sound.BLOCK_NOTE_BLOCK_HAT, 0.35F, 1.1F);
      }

      if (frame == plan.resultTick()) machine.wheelStop = segment;
      advance(plan.resultTick(), plan.endTick());
   }

   private double pennantAngle(double var1, double var3) {
      if (this.plan.landed(var1)) {
         double var9 = var1 - this.plan.landTick();
         return 7.0 * Math.exp(-var9 / 4.0) * Math.sin(var9 * 0.85);
      } else {
         double var5 = 26.0 * Math.min(1.0, var3 / 1.05);
         double var7 = 5.0 * Math.sin(var1 * 0.9) * Math.min(1.0, var3 / 0.5);
         return var5 + var7;
      }
   }

   @Override
   protected void result(boolean broadcast) {
      int kind = plan.kind();
      play(kind >= 3 ? Sound.ENTITY_PLAYER_LEVELUP : Sound.BLOCK_NOTE_BLOCK_BELL, 0.9F, kind == 4 ? 0.8F : 1.15F);
      if (pay == 0) {
         announce(plugin.cfg().msgLose, Lang.text("game.wheel.blank-result"), Lang.text("game.wheel.blank-info"));
         return;
      }
      String factor = Lang.text("wheel.table.multiplier", Payouts.format(multiplier()));
      win(Lang.text("game.wheel.segment-result", segment + 1, factor),
          kind == 4 ? Lang.text("game.wheel.jackpot-result") : Lang.text("game.wheel.multiplier-result", factor));
      if (broadcast) broadcast(Lang.text("game.wheel.broadcast", playerName, machine.name, factor, pay));
   }

   @Override
   protected void reset(boolean aborted) {
      machine.wheelTurn = WheelPlan.restTurn(machine.wheelStop);
      plugin.machines().setWheelPlate(machine, machine.wheelTurn, 0, 0);
      plugin.machines().setWheelBulbs(machine, 4);
      if (!aborted) plugin.machines().setPennant(machine, 0.0, 6);
   }
}
