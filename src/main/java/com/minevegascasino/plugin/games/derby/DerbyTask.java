package com.minevegascasino.plugin.games.derby;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.games.shared.GameTask;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.machine.Payouts;
import com.minevegascasino.plugin.util.Anim;
import com.minevegascasino.plugin.util.Sched;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.title.Title.Times;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;

public final class DerbyTask implements Runnable, GameTask {
   private final MineVegasCasinoPlugin plugin;
   private final Machine machine;
   private final MachineRef machineRef;
   private boolean begun;
   private final UUID playerId;
   private final String playerName;
   private final int bet;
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
   private int frame = 0;
   private boolean settled = false;
   private volatile boolean done = false;
   private Sched.Handle handle = Sched.NONE;

   public DerbyTask(MineVegasCasinoPlugin var1, Machine var2, Player var3, int var4, int var5, RacePlan.Plan var6) {
      this.plugin = var1;
      this.machine = var2;
      this.machineRef = MachineRef.capture(var2);
      this.playerId = var3.getUniqueId();
      double payoutFactor = var2.payoutFactor(this.playerId);
      this.playerName = var3.getName();
      this.bet = var4;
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

   public long pay() {
      return this.pay;
   }

   public boolean active() {
      return !this.done && this.machineRef.isCurrent(this.plugin.machines()) && this.plugin.taskActive(this);
   }

   @Override
   public Machine machine() { return this.machine; }

   @Override
   public UUID playerId() {
      return this.playerId;
   }

   public synchronized void begin() {
      if (this.begun || this.done) return;
      this.begun = true;
      if (!this.machineRef.isCurrent(this.plugin.machines())) { this.abort(); return; }
      this.machine.busy = true;
      this.plugin.track(this);
      this.plugin.machines().setLabel(this.machine, Lang.text("game.derby.label-racing"));

      for (int var1 = 0; var1 < 4; var1++) {
         this.plugin.machines().setGate(this.machine, var1, 0.0, 0);
      }

      this.plugin.machines().setDerbySign(this.machine, 0);
      this.play(Sound.ENTITY_CHICKEN_AMBIENT, 0.6F, 1.4F);
      this.runTaskTicker();
   }

   private void runTaskTicker() {
      this.handle = Sched.timerAt(this.plugin, this.machine.at(), this, 1L, 1L);
      if (this.handle == Sched.NONE) this.abort();
   }

   @Override
   public synchronized void run() {
      if (this.done) return;
      if (!this.active()) { this.abort(); return; }
      try {
         this.tick();
      } catch (Throwable var4) {
         this.plugin.getLogger().log(Level.SEVERE, Lang.text("game.common.animation-failed", this.machine.name), var4);

         try {
            this.abort();
         } catch (Throwable var3) {
            this.machine.busy = false;
            this.plugin.untrack(this);
            Sched.cancel(this.handle);
         }
      }
   }

   private void tick() {
      if (!this.done) {
         this.frame++;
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

         if (!this.settled && var1 >= this.plan.resultTick()) {
            this.settled = true;
            this.settle();
         }

         if (var1 >= this.plan.endTick()) {
            this.finish();
         }
      }
   }

   private boolean changed(int var1, RacePlan.Pose var2) {
      return Anim.moved(var2.z, this.lastZ[var1], 0.02)
         || Anim.moved(var2.pitch, this.lastPitch[var1], 0.005)
         || Anim.moved(var2.lift, this.lastLift[var1], 0.01);
   }

   private void settle() {
      SlotConfig var1 = this.plugin.cfg();
      Player var2 = this.online();
      if (this.pay > 0L) {
         this.plugin.eco().give(Bukkit.getOfflinePlayer(this.playerId), this.pay);
         this.machine.moneyOut = this.machine.moneyOut + this.pay;
      }

      this.machine.spins++;
      this.machine.moneyIn = this.machine.moneyIn + this.bet;
      this.plugin.rank().add(this.machine, this.playerId, this.playerName, this.bet);
      this.plugin.requestSave();
      this.plugin.book(this.machine, this.playerId, this.playerName, this.bet, this.pay, null);
      double multiplier = (double) this.pay / this.bet;
      if (this.pay > 0L && var1.broadcastMin > 0.0 && multiplier >= var1.broadcastMin && this.pay >= var1.broadcastMinPay) {
         Sched.broadcast(this.plugin, Msg.c(Lang.text("game.derby.broadcast",
            this.playerName, this.machine.name, DerbyGui.laneName(this.winner), WheelGui.fmt(multiplier), this.pay)));
      }
      World var3 = Bukkit.getWorld(this.machine.worldName);
      if (var3 != null) {
         var3.playSound(
            this.machine.center(var3),
            this.lane == this.winner ? Sound.ENTITY_PLAYER_LEVELUP : Sound.BLOCK_NOTE_BLOCK_BELL,
            0.9F,
            this.lane == this.winner ? 0.85F : 1.2F
         );
      }

      Sched.player(this.plugin, var2, () -> {
         if (this.lane == this.winner) {
            this.plugin.msg().send(var2, Msg.fill(var1.msgWin, "line", Msg.c(Lang.text("game.derby.first-line", DerbyGui.laneName(this.lane))), "pay", String.valueOf(this.pay)));
            this.showResult(var2, Msg.c(Lang.text("game.derby.first-result")), Msg.c(Lang.text("game.common.result-payout", this.pay)));
         } else if (this.second) {
            this.plugin.msg().send(var2, Msg.fill(var1.msgWin, "line", Msg.c(Lang.text("game.derby.second-line", DerbyGui.laneName(this.lane))), "pay", String.valueOf(this.pay)));
            this.showResult(var2, Msg.c(Lang.text("game.derby.second-result")), Msg.c(Lang.text("game.common.result-payout", this.pay)));
         } else {
            this.plugin.msg().send(var2, var1.msgLose);
            this.showResult(var2, Msg.c(Lang.text("game.derby.loss-result")), Msg.c(Lang.text("game.derby.winner-result", DerbyGui.laneName(this.winner))));
         }
      });
   }

   private void finish() {
      if (!this.done) {
         this.done = true;
         Sched.cancel(this.handle);
         this.machine.busy = false;
         this.plugin.untrack(this);

         for (int var1 = 0; var1 < 4; var1++) {
            this.plugin.machines().setDuck(this.machine, var1, 56.5, 0.0, 0.0, 0);
            this.plugin.machines().setGate(this.machine, var1, 0.0, 0);
         }

         this.plugin.machines().setLabel(this.machine, this.plugin.cfg().labelFor(Machine.Kind.DERBY));
      }
   }

   private void showResult(Player var1, String var2, String var3) {
      Sched.player(
         this.plugin,
         var1,
         () -> {
            try {
               var1.showTitle(
                  Title.title(
                     LegacyComponentSerializer.legacySection().deserialize(Msg.c(var2)),
                     LegacyComponentSerializer.legacySection().deserialize(Msg.c(var3)),
                     Times.times(Duration.ofMillis(150L), Duration.ofMillis(3000L), Duration.ofMillis(400L))
                  )
               );
            } catch (Throwable var4) {
               this.plugin.getLogger().log(java.util.logging.Level.FINE, com.minevegascasino.plugin.i18n.Lang.text("diagnostics.player-notification-failed"), var4);
            }
         }
      );
   }

   private void play(Sound var1, float var2, float var3) {
      World var4 = Bukkit.getWorld(this.machine.worldName);
      if (var4 != null) {
         var4.playSound(this.machine.center(var4), var1, var2, var3);
      }
   }

   private Player online() {
      return Bukkit.getPlayer(this.playerId);
   }

   @Override
   public synchronized void abort() {
      if (!this.done) {
         this.done = true;
         Sched.cancel(this.handle);
         if (this.machineRef.token().equals(this.machine.token()) || this.machine.retired()) this.machine.busy = false;
         this.plugin.untrack(this);
         try {
            if (this.machineRef.isCurrent(this.plugin.machines())) {
               for (int var1 = 0; var1 < 4; var1++) {
                  this.plugin.machines().setDuck(this.machine, var1, 56.5, 0.0, 0.0, 0);
                  this.plugin.machines().setGate(this.machine, var1, 0.0, 0);
               }

               this.plugin.machines().setLabel(this.machine, this.plugin.cfg().labelFor(Machine.Kind.DERBY));
            }
         } catch (RuntimeException cleanupFailure) {
            this.plugin.getLogger().log(Level.WARNING, Lang.text("game.common.animation-failed", this.machine.name), cleanupFailure);
         }
         if (this.settled) {
            this.plugin.getLogger().info(Lang.text("game.common.refund-skipped", this.playerName, this.machine.name));
         } else {
            boolean var3 = this.plugin.eco().give(Bukkit.getOfflinePlayer(this.playerId), this.bet);
            this.plugin
               .getLogger()
               .warning(Lang.text(var3 ? "game.derby.refund-log-ok" : "game.derby.refund-log-failed", this.playerName, this.machine.name, this.bet));
            Player var2 = this.online();
            Sched.player(
               this.plugin, var2, () -> this.plugin.msg().send(var2, var3 ? Lang.text("game.derby.refund-ok", this.bet) : Lang.text("game.derby.refund-failed"))
            );
         }
      }
   }
}
