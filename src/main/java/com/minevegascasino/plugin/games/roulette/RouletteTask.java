package com.minevegascasino.plugin.games.roulette;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.games.shared.GameTask;
import com.minevegascasino.plugin.games.wheel.WheelGui;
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

public final class RouletteTask implements Runnable, GameTask {
   private final MineVegasCasinoPlugin plugin;
   private final Machine machine;
   private final MachineRef machineRef;
   private boolean begun;
   private final UUID playerId;
   private final String playerName;
   private final int bet;
   private final int color;
   private final int pocket;
   private final long pay;
   private final RoulettePlan plan;
   private int frame = 0;
   private boolean settled = false;
   private double lastRotor = Double.NaN;
   private final double[] lastBall = new double[]{Double.NaN, Double.NaN, Double.NaN, Double.NaN};
   private volatile boolean done = false;
   private Sched.Handle handle = Sched.NONE;

   public RouletteTask(MineVegasCasinoPlugin var1, Machine var2, Player var3, int var4, int var5, int var6) {
      this.plugin = var1;
      this.machine = var2;
      this.machineRef = MachineRef.capture(var2);
      this.playerId = var3.getUniqueId();
      double payoutFactor = var2.payoutFactor(this.playerId);
      this.playerName = var3.getName();
      this.bet = var4;
      this.color = var5;
      this.plan = new RoulettePlan(var6, var2.rotorAngle);
      this.pocket = this.plan.pocket();
      this.pay = Payouts.scale(RouletteTable.payout(var4, var5, this.pocket), payoutFactor);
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
      this.plugin.machines().setLabel(this.machine, Lang.text("game.roulette.label-spinning"));
      this.play(Sound.BLOCK_IRON_TRAPDOOR_OPEN, 0.6F, 1.3F);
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

         if (!this.settled && var1 >= this.plan.resultTick()) {
            this.settled = true;
            this.settle();
         }

         if (var1 >= this.plan.endTick()) {
            this.finish();
         }
      }
   }

   private void settle() {
      this.machine.rotorAngle = RoulettePlan.norm(this.plan.rotorTo());
      if (this.pay > 0L) {
         this.plugin.eco().give(Bukkit.getOfflinePlayer(this.playerId), this.pay);
         this.machine.moneyOut = this.machine.moneyOut + this.pay;
      }

      this.machine.spins++;
      this.machine.moneyIn = this.machine.moneyIn + this.bet;
      this.plugin.rank().add(this.machine, this.playerId, this.playerName, this.bet);
      this.plugin.requestSave();
      this.plugin.book(this.machine, this.playerId, this.playerName, this.bet, this.pay, null);
      World var1 = Bukkit.getWorld(this.machine.worldName);
      if (var1 != null) {
         var1.playSound(
            this.machine.center(var1), this.pay > 0L ? Sound.ENTITY_PLAYER_LEVELUP : Sound.BLOCK_NOTE_BLOCK_BELL, 0.9F, this.color == 2 ? 0.8F : 1.15F
         );
      }

      Player var2 = this.online();
      Sched.player(this.plugin, var2, () -> {
         SlotConfig var2x = this.plugin.cfg();
         String var3x = RouletteTable.colorName(RouletteTable.color(this.pocket));
         String var4x = RouletteTable.colorTag(RouletteTable.color(this.pocket));
         String var5 = Msg.c(Lang.text("game.roulette.landed", var4x, var3x, this.pocket));
         if (this.pay > 0L) {
            this.plugin.msg().send(var2, Msg.fill(var2x.msgWin, "line", var5, "pay", String.valueOf(this.pay)));
            this.showResult(var2, Msg.c(Lang.text("game.roulette.win-result", var3x, this.pocket)), Msg.c(Lang.text("game.common.result-payout", this.pay)));
         } else {
            this.plugin.msg().send(var2, Msg.c(Lang.text("game.roulette.loss", var4x, var3x, this.pocket, RouletteTable.colorName(this.color))));
            this.showResult(var2, Msg.c(Lang.text("game.roulette.loss-result")), Msg.c(Lang.text("game.roulette.loss-pocket", var4x, var3x, this.pocket)));
         }
      });
      SlotConfig var3 = this.plugin.cfg();
      double var4 = (double)this.pay / this.bet;
      if (this.pay > 0L && var3.broadcastMin > 0.0 && var4 >= var3.broadcastMin && this.pay >= var3.broadcastMinPay) {
         Sched.broadcast(
            this.plugin,
            Msg.c(
               Lang.text("game.roulette.broadcast", this.playerName, this.machine.name, RouletteTable.colorTag(this.color), RouletteTable.betName(this.color), WheelGui.fmt(var4), this.pay)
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
         this.machine.rotorAngle = RoulettePlan.norm(this.plan.rotorTo());
         this.plugin.machines().setLabel(this.machine, this.plugin.cfg().labelFor(Machine.Kind.ROULETTE));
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
               this.plugin.machines().setLabel(this.machine, this.plugin.cfg().labelFor(Machine.Kind.ROULETTE));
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
               .warning(Lang.text(var1 ? "game.roulette.refund-log-ok" : "game.roulette.refund-log-failed", this.playerName, this.machine.name, this.bet));
            Player var2 = this.online();
            Sched.player(
               this.plugin, var2, () -> this.plugin.msg().send(var2, var1 ? Lang.text("game.common.refund-ok", this.bet) : Lang.text("game.common.refund-failed"))
            );
         }
      }
   }
}
