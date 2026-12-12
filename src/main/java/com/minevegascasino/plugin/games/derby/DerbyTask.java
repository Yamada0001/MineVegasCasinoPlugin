package com.minevegascasino.plugin.games.derby;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.games.shared.GameResults;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.machine.Payouts;
import com.minevegascasino.plugin.util.Anim;
import java.util.List;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

public final class DerbyTask extends GameResults.Animation {
   private final MineVegasCasinoPlugin plugin;
   private final Machine machine;
   private final MachineRef machineRef;
   private final int lane;
   private final int winner;
   private final RacePlan.Plan plan;
   private final long pay;
   private final boolean second;
   private final RacePlan.Pose[] poses = new RacePlan.Pose[4];
   private final double[] lastZ = new double[]{Double.NaN, Double.NaN, Double.NaN, Double.NaN};
   private final double[] lastPitch = new double[]{Double.NaN, Double.NaN, Double.NaN, Double.NaN};
   private final double[] lastLift = new double[]{Double.NaN, Double.NaN, Double.NaN, Double.NaN};
   private final double[] lastGate = new double[]{Double.NaN, Double.NaN, Double.NaN, Double.NaN};
   private final List<RacePlan.Quack> quacks;
   private int quackIndex = 0;
   private int lastSign = -1;
   private volatile boolean done;

   public DerbyTask(MineVegasCasinoPlugin var1, Machine var2, Player var3, int var4, int var5, RacePlan.Plan var6) {
      super(var3, var4);
      this.plugin = var1;
      this.machine = var2;
      this.machineRef = MachineRef.capture(var2);
      double payoutFactor = var2.payoutFactor(playerId());
      this.lane = var5;
      this.winner = var6.winner();
      this.plan = var6;
      this.second = var5 != this.winner && var6.rank(var5) == 1;
      SlotConfig var7 = var1.cfg();
      int var8 = var5 == this.winner ? var7.derbyChampion : (this.second ? var7.derbySecond : 0);
      this.pay = Payouts.scale((long)var4 * var8 / 100L, payoutFactor);

      for (int var9 = 0; var9 < 4; var9++) {
         this.poses[var9] = new RacePlan.Pose();
      }

      this.quacks = var6.quacks();
   }

   @Override public Machine machine() { return machine; }
   @Override protected MineVegasCasinoPlugin plugin() { return plugin; }
   @Override protected MachineRef machineRef() { return machineRef; }
   @Override protected boolean done() { return done; }
   @Override protected void markDone() { done = true; }
   @Override public long pay() { return pay; }

   @Override
   protected void start() {
      this.plugin.machines().setLabel(this.machine, Lang.text("game.derby.label-racing"));

      for (int var1 = 0; var1 < 4; var1++) {
         this.plugin.machines().setGate(this.machine, var1, 0.0, 0);
      }

      this.plugin.machines().setDerbySign(this.machine, 0);
      this.play(Sound.ENTITY_CHICKEN_AMBIENT, 0.6F, 1.4F);
   }

   @Override
   protected void tick() {
      double var1 = this.frame;

      for (int var3 = 0; var3 < 4; var3++) {
         RacePlan.Pose var4 = this.poses[var3];
         this.plan.pose(var3, var1, var4);
         if (this.changed(var3, var4)) {
            this.plugin.machines().setDuck(this.machine, var3, var4.z, var4.pitch, var4.lift, 1);
            this.lastZ[var3] = var4.z;
            this.lastPitch[var3] = var4.pitch;
            this.lastLift[var3] = var4.lift;
         }
      }

      double var7 = this.plan.gate(var1);

      for (int var5 = 0; var5 < 4; var5++) {
         if (Anim.moved(var7, this.lastGate[var5], 0.01)) {
            this.plugin.machines().setGate(this.machine, var5, var7, 1);
            this.lastGate[var5] = var7;
         }
      }

      int var8 = this.frame / 4 % 4;
      if (var8 != this.lastSign) {
         this.lastSign = var8;
         this.plugin.machines().setDerbySign(this.machine, var8);
      }

      while (this.quackIndex < this.quacks.size() && this.quacks.get(this.quackIndex).tick() <= var1) {
         RacePlan.Quack var6 = this.quacks.get(this.quackIndex++);
         if (Math.abs(var6.lane() - this.lane) <= 1) {
            this.play(Sound.ENTITY_CHICKEN_AMBIENT, var6.volume() * 0.5F, var6.pitch() * 1.3F);
         }
      }

      advance(plan.resultTick(), plan.endTick());
   }

   private boolean changed(int var1, RacePlan.Pose var2) {
      return Anim.moved(var2.z, this.lastZ[var1], 0.02)
         || Anim.moved(var2.pitch, this.lastPitch[var1], 0.005)
         || Anim.moved(var2.lift, this.lastLift[var1], 0.01);
   }

   @Override
   protected void result(boolean broadcast) {
      if (broadcast) broadcast(Lang.text("game.derby.broadcast", playerName, machine.name,
          DerbyGui.laneName(winner), WheelGui.fmt(multiplier()), pay));
      boolean first = lane == winner;
      play(first ? Sound.ENTITY_PLAYER_LEVELUP : Sound.BLOCK_NOTE_BLOCK_BELL, 0.9F, first ? 0.85F : 1.2F);
      if (first || second) {
         win(Lang.text(first ? "game.derby.first-line" : "game.derby.second-line", DerbyGui.laneName(lane)),
             Lang.text(first ? "game.derby.first-result" : "game.derby.second-result"));
      } else {
         announce(plugin.cfg().msgLose, Lang.text("game.derby.loss-result"),
             Lang.text("game.derby.winner-result", DerbyGui.laneName(winner)));
      }
   }

   @Override
   protected void reset(boolean aborted) {
      for (int index = 0; index < 4; index++) {
         plugin.machines().setDuck(machine, index, 56.5, 0.0, 0.0, 0);
         plugin.machines().setGate(machine, index, 0.0, 0);
      }
   }
}
