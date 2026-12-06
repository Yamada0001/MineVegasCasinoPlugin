package com.minevegascasino.plugin.games.wheel;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.games.shared.GameTask;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.machine.Payouts;
import com.minevegascasino.plugin.util.Anim;
import com.minevegascasino.plugin.util.Sched;

import java.time.Duration;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.title.Title.Times;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;

public final class WheelTask implements Runnable, GameTask {
   private final MineVegasCasinoPlugin plugin;
   private final Machine machine;
   private final MachineRef machineRef;
   private boolean begun;
   private final UUID playerId;
   private final String playerName;
   private final int bet;
   private final int segment;
   private final long pay;
   private final WheelPlan plan;
   private int lastBulbs = -1;
   private double lastWhole = Double.NEGATIVE_INFINITY;
   private double lastPennant = Double.NaN;
   private int frame = 0;
   private boolean settled = false;
   private double lastPlateTurn = Double.NaN;
   private int lastPlateFace = -1;
   private volatile boolean done = false;
   private Sched.Handle handle = Sched.NONE;

   public WheelTask(MineVegasCasinoPlugin var1, Machine var2, Player var3, int var4, int var5, long var6) {
      this.plugin = var1;
      this.machine = var2;
      this.machineRef = MachineRef.capture(var2);
      this.playerId = var3.getUniqueId();
      double payoutFactor = var2.payoutFactor(this.playerId);
      this.playerName = var3.getName();
      this.bet = var4;
      this.segment = var5;
      int quarters = WheelTable.quarters(var5);
      this.pay = Payouts.scale(var6, payoutFactor);
      this.plan = new WheelPlan(var2.wheelStop, var5, System.nanoTime(), WheelTable.kindOf(quarters));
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
      this.plugin.machines().setLabel(this.machine, Lang.text("game.wheel.label-spinning"));
      this.plugin.machines().setPennant(this.machine, 0.0, 0);
      this.play(Sound.BLOCK_IRON_TRAPDOOR_OPEN, 0.7F, 1.2F);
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

         if (!this.settled && var1 >= this.plan.resultTick()) {
            this.settled = true;
            this.settle();
         }

         if (var1 >= this.plan.endTick()) {
            this.finish();
         }
      }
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

   private void settle() {
      SlotConfig var1 = this.plugin.cfg();
      Player var2 = this.online();
      if (this.pay > 0L) {
         this.plugin.eco().give(Bukkit.getOfflinePlayer(this.playerId), this.pay);
         this.machine.moneyOut = this.machine.moneyOut + this.pay;
      }

      this.machine.spins++;
      this.machine.moneyIn = this.machine.moneyIn + this.bet;
      this.machine.wheelStop = this.segment;
      this.plugin.rank().add(this.machine, this.playerId, this.playerName, this.bet);
      this.plugin.requestSave();
      this.plugin.book(this.machine, this.playerId, this.playerName, this.bet, this.pay, null);
      int var3 = this.plan.kind();
      World var4 = Bukkit.getWorld(this.machine.worldName);
      if (var4 != null) {
         Sound var5 = var3 >= 3 ? Sound.ENTITY_PLAYER_LEVELUP : Sound.BLOCK_NOTE_BLOCK_BELL;
         var4.playSound(this.machine.center(var4), var5, 0.9F, var3 == 4 ? 0.8F : 1.15F);
      }

      Sched.player(this.plugin, var2, () -> {
         String var4x = Lang.text("wheel.table.multiplier", Payouts.format((double)this.pay / this.bet));
         if (this.pay <= 0) {
            this.plugin.msg().send(var2, var1.msgLose);
            this.showResult(var2, Msg.c(Lang.text("game.wheel.blank-result")), Msg.c(Lang.text("game.wheel.blank-info")));
         } else {
            String var5x = Msg.c(Lang.text("game.wheel.segment-result", this.segment + 1, var4x));
            this.plugin.msg().send(var2, Msg.fill(var1.msgWin, "line", var5x, "pay", String.valueOf(this.pay)));
            String var6 = var3 == 4 ? Lang.text("game.wheel.jackpot-result") : Lang.text("game.wheel.multiplier-result", var4x);
            this.showResult(var2, Msg.c(var6), Msg.c(Lang.text("game.common.result-payout", this.pay)));
         }
      });
      double var7 = (double)this.pay / this.bet;
      if (this.pay > 0L && var1.broadcastMin > 0.0 && var7 >= var1.broadcastMin && this.pay >= var1.broadcastMinPay) {
         Sched.broadcast(
            this.plugin,
            Msg.c(
               Lang.text("game.wheel.broadcast", this.playerName, this.machine.name, Lang.text("wheel.table.multiplier", Payouts.format((double)this.pay / this.bet)), this.pay)
            )
         );
      }
   }

   private void finish() {
      if (!this.done) {
         this.done = true;
         Sched.cancel(this.handle);
         this.machine.busy = false;
         this.plugin.untrack(this);
         this.machine.wheelStop = this.segment;
         this.machine.wheelTurn = WheelPlan.restTurn(this.segment);
         this.plugin.machines().setWheelPlate(this.machine, this.machine.wheelTurn, 0, 0);
         this.plugin.machines().setWheelBulbs(this.machine, 4);
         this.plugin.machines().setPennant(this.machine, 0.0, 6);
         this.plugin.machines().setLabel(this.machine, this.plugin.cfg().labelFor(Machine.Kind.WHEEL));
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
               this.machine.wheelTurn = WheelPlan.restTurn(this.machine.wheelStop);
               this.plugin.machines().setWheelPlate(this.machine, this.machine.wheelTurn, 0, 0);
               this.plugin.machines().setWheelBulbs(this.machine, 4);
               this.plugin.machines().setLabel(this.machine, this.plugin.cfg().labelFor(Machine.Kind.WHEEL));
            }
         } catch (RuntimeException cleanupFailure) {
            this.plugin.getLogger().log(Level.WARNING, Lang.text("game.common.animation-failed", this.machine.name), cleanupFailure);
         }
         if (this.settled) {
            this.plugin.getLogger().info(Lang.text("game.common.refund-skipped", this.playerName, this.machine.name));
         } else {
            boolean var1 = this.plugin.eco().give(Bukkit.getOfflinePlayer(this.playerId), this.bet);
            this.plugin
               .getLogger()
               .warning(Lang.text(var1 ? "game.wheel.refund-log-ok" : "game.wheel.refund-log-failed", this.playerName, this.machine.name, this.bet));
            Player var2 = this.online();
            Sched.player(
               this.plugin, var2, () -> this.plugin.msg().send(var2, var1 ? Lang.text("game.common.refund-ok", this.bet) : Lang.text("game.common.refund-failed"))
            );
         }
      }
   }
}
