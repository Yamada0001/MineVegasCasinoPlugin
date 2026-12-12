package com.minevegascasino.plugin.games.plinko;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.games.shared.GameResults;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.machine.Payouts;
import com.minevegascasino.plugin.util.Anim;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

public final class PlinkoTask extends GameResults.Animation {
   private final MineVegasCasinoPlugin plugin;
   private final Machine machine;
   private final MachineRef machineRef;
   private final int pocket;
   private final long pay;
   private final PlinkoPlan plan;
   private int lastSeg = -1;
   private double lastBallX = Double.NaN;
   private double lastBallY = Double.NaN;
   private volatile boolean done;

   public PlinkoTask(MineVegasCasinoPlugin var1, Machine var2, Player var3, int var4, long var5) {
      this(var1, var2, var3, var4, var5, -1);
   }

   public PlinkoTask(MineVegasCasinoPlugin var1, Machine var2, Player var3, int var4, long var5, int var7) {
      super(var3, var4);
      this.plugin = var1;
      this.machine = var2;
      this.machineRef = MachineRef.capture(var2);
      double payoutFactor = var2.payoutFactor(playerId());
      this.plan = new PlinkoPlan(var5, var7);
      this.pocket = this.plan.pocket();
      this.pay = Payouts.scale(PlinkoTable.payout(var4, this.pocket), payoutFactor);
   }

   @Override public Machine machine() { return machine; }
   @Override protected MineVegasCasinoPlugin plugin() { return plugin; }
   @Override protected MachineRef machineRef() { return machineRef; }
   @Override protected boolean done() { return done; }
   @Override protected void markDone() { done = true; }
   @Override protected long pay() { return pay; }

   @Override
   protected void start() {
      this.plugin.machines().setLabel(this.machine, Lang.text("game.plinko.label-dropping"));
      this.plugin.machines().setPlinkoBall(this.machine, 24.0, 38.5, 1.0F);
      this.play(Sound.BLOCK_IRON_TRAPDOOR_OPEN, 0.6F, 1.4F);
   }

   @Override
   protected void tick() {
      double var1 = this.frame;
      double[] var3 = this.plan.at(var1);
      if (Anim.moved(var3[0], this.lastBallX) || Anim.moved(var3[1], this.lastBallY)) {
         this.lastBallX = var3[0];
         this.lastBallY = var3[1];
         this.plugin.machines().setPlinkoBall(this.machine, var3[0], var3[1], 1.0F);
      }

      int var4 = this.plan.segment(var1);
      if (var4 != this.lastSeg) {
         this.lastSeg = var4;
         if (var4 <= 8) {
            this.play(Sound.BLOCK_NOTE_BLOCK_PLING, 0.32F, 1.55F + 0.05F * var4);
         }
      }

      advance(plan.resultTick(), plan.endTick());
   }

   @Override
   protected void result(boolean broadcast) {
      int kind = PlinkoTable.kindOf(pocket);
      play(kind >= 3 ? Sound.ENTITY_PLAYER_LEVELUP : Sound.BLOCK_NOTE_BLOCK_BELL, 0.9F, kind == 4 ? 0.8F : 1.2F);
      plugin.machines().setPlinkoRim(machine, pocket, kind >= 2);
      String factor = Payouts.format(multiplier());
      String title = switch (kind) {
         case 4 -> Lang.text("game.plinko.jackpot-result");
         case 3 -> Lang.text("game.plinko.high-result", factor);
         default -> Lang.text("game.plinko.normal-result", factor);
      };
      win(Lang.text("game.plinko.pocket-result", pocket + 1, factor), title);
      if (broadcast) broadcast(Lang.text("game.plinko.broadcast", playerName, machine.name, factor, pay));
   }

   @Override
   protected void reset(boolean aborted) {
      plugin.machines().setPlinkoBall(machine, 24.0, 38.5, 0.0F);
      plugin.machines().setPlinkoRim(machine, -1, false);
   }
}
