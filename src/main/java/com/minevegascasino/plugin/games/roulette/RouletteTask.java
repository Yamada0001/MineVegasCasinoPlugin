package com.minevegascasino.plugin.games.roulette;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.games.shared.GameResults;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.machine.Payouts;
import com.minevegascasino.plugin.util.Anim;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

public final class RouletteTask extends GameResults.Animation {
   private final MineVegasCasinoPlugin plugin;
   private final Machine machine;
   private final MachineRef machineRef;
   private final int color;
   private final int pocket;
   private final long pay;
   private final RoulettePlan plan;
   private double lastRotor = Double.NaN;
   private final double[] lastBall = new double[]{Double.NaN, Double.NaN, Double.NaN, Double.NaN};
   private volatile boolean done;

   public RouletteTask(MineVegasCasinoPlugin var1, Machine var2, Player var3, int var4, int var5, int var6) {
      super(var3, var4);
      this.plugin = var1;
      this.machine = var2;
      this.machineRef = MachineRef.capture(var2);
      double payoutFactor = var2.payoutFactor(playerId());
      this.color = var5;
      this.plan = new RoulettePlan(var6, var2.rotorAngle);
      this.pocket = this.plan.pocket();
      this.pay = Payouts.scale(RouletteTable.payout(var4, var5, this.pocket), payoutFactor);
   }

   @Override public Machine machine() { return machine; }
   @Override protected MineVegasCasinoPlugin plugin() { return plugin; }
   @Override protected MachineRef machineRef() { return machineRef; }
   @Override protected boolean done() { return done; }
   @Override protected void markDone() { done = true; }
   @Override protected long pay() { return pay; }

   @Override
   protected void start() {
      this.plugin.machines().setLabel(this.machine, Lang.text("game.roulette.label-spinning"));
      this.play(Sound.BLOCK_IRON_TRAPDOOR_OPEN, 0.6F, 1.3F);
   }

   @Override
   protected void tick() {
      double var1 = this.frame;
      double var3 = this.plan.rotor(var1);
      if (Anim.moved(var3, this.lastRotor)) {
         this.lastRotor = var3;
         this.plugin.machines().setRotor(this.machine, var3);
      }

      double[] var5 = this.plan.ballXZ(var1);
      double var6 = this.plan.ballHeight(var1);
      double var8 = this.plan.ball(var1);
      if (Anim.moved(var5[0], this.lastBall[0])
         || Anim.moved(var6, this.lastBall[1])
         || Anim.moved(var5[1], this.lastBall[2])
         || Anim.moved(var8, this.lastBall[3])) {
         this.lastBall[0] = var5[0];
         this.lastBall[1] = var6;
         this.lastBall[2] = var5[1];
         this.lastBall[3] = var8;
         this.plugin.machines().setRouletteBall(this.machine, var5[0], var6, var5[1], var8);
      }

      if (this.frame % 3 == 0 && !this.plan.landed(var1)) {
         this.play(Sound.BLOCK_NOTE_BLOCK_HAT, 0.12F, 1.7F);
      }

      if (this.plan.landed(var1) && this.frame % 3 == 0 && this.frame < 160) {
         this.play(Sound.BLOCK_NOTE_BLOCK_HAT, 0.1F, 1.2F);
      }

      advance(plan.resultTick(), plan.endTick());
   }

   @Override
   protected void result(boolean broadcast) {
      play(pay > 0 ? Sound.ENTITY_PLAYER_LEVELUP : Sound.BLOCK_NOTE_BLOCK_BELL, 0.9F, color == 2 ? 0.8F : 1.15F);
      int landed = RouletteTable.color(pocket);
      String name = RouletteTable.colorName(landed);
      String tag = RouletteTable.colorTag(landed);
      if (pay > 0) {
         win(Lang.text("game.roulette.landed", tag, name, pocket), Lang.text("game.roulette.win-result", name, pocket));
      } else {
         announce(Lang.text("game.roulette.loss", tag, name, pocket, RouletteTable.colorName(color)),
             Lang.text("game.roulette.loss-result"), Lang.text("game.roulette.loss-pocket", tag, name, pocket));
      }
      if (broadcast) broadcast(Lang.text("game.roulette.broadcast", playerName, machine.name,
          RouletteTable.colorTag(color), RouletteTable.betName(color), WheelGui.fmt(multiplier()), pay));
   }

   @Override
   protected void reset(boolean aborted) {
      if (!aborted) machine.rotorAngle = RoulettePlan.norm(plan.rotorTo());
   }
}
