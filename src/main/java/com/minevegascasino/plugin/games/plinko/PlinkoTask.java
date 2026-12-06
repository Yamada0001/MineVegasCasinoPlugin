package com.minevegascasino.plugin.games.plinko;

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

public final class PlinkoTask implements Runnable, GameTask {
   private final MineVegasCasinoPlugin plugin;
   private final Machine machine;
   private final MachineRef machineRef;
   private boolean begun;
   private final UUID playerId;
   private final String playerName;
   private final int bet;
   private final int pocket;
   private final long pay;
   private final PlinkoPlan plan;
   private int frame = 0;
   private int lastSeg = -1;
   private boolean settled = false;
   private double lastBallX = Double.NaN;
   private double lastBallY = Double.NaN;
   private volatile boolean done = false;
   private Sched.Handle handle = Sched.NONE;

   public PlinkoTask(MineVegasCasinoPlugin var1, Machine var2, Player var3, int var4, long var5) {
      this(var1, var2, var3, var4, var5, -1);
   }

   public PlinkoTask(MineVegasCasinoPlugin var1, Machine var2, Player var3, int var4, long var5, int var7) {
      this.plugin = var1;
      this.machine = var2;
      this.machineRef = MachineRef.capture(var2);
      this.playerId = var3.getUniqueId();
      double payoutFactor = var2.payoutFactor(this.playerId);
      this.playerName = var3.getName();
      this.bet = var4;
      this.plan = new PlinkoPlan(var5, var7);
      this.pocket = this.plan.pocket();
      this.pay = Payouts.scale(PlinkoTable.payout(var4, this.pocket), payoutFactor);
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
      this.plugin.machines().setLabel(this.machine, Lang.text("game.plinko.label-dropping"));
      this.plugin.machines().setPlinkoBall(this.machine, 24.0, 38.5, 1.0F);
      this.play(Sound.BLOCK_IRON_TRAPDOOR_OPEN, 0.6F, 1.4F);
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
      Player var1 = this.online();
      if (this.pay > 0L) {
         this.plugin.eco().give(Bukkit.getOfflinePlayer(this.playerId), this.pay);
         this.machine.moneyOut = this.machine.moneyOut + this.pay;
      }

      this.machine.spins++;
      this.machine.moneyIn = this.machine.moneyIn + this.bet;
      this.plugin.rank().add(this.machine, this.playerId, this.playerName, this.bet);
      this.plugin.requestSave();
      this.plugin.book(this.machine, this.playerId, this.playerName, this.bet, this.pay, null);
      int var2 = PlinkoTable.kindOf(this.pocket);
      World var3 = Bukkit.getWorld(this.machine.worldName);
      if (var3 != null) {
         var3.playSound(this.machine.center(var3), var2 >= 3 ? Sound.ENTITY_PLAYER_LEVELUP : Sound.BLOCK_NOTE_BLOCK_BELL, 0.9F, var2 == 4 ? 0.8F : 1.2F);
      }

      this.plugin.machines().setPlinkoRim(this.machine, this.pocket, var2 >= 2);
      Sched.player(this.plugin, var1, () -> {
         SlotConfig var3x = this.plugin.cfg();
         String var4x = Payouts.format((double)this.pay / this.bet);
         String var5 = Msg.c(Lang.text("game.plinko.pocket-result", this.pocket + 1, var4x));
         this.plugin.msg().send(var1, Msg.fill(var3x.msgWin, "line", var5, "pay", String.valueOf(this.pay)));
         String var6 = var2 == 4 ? Lang.text("game.plinko.jackpot-result") : (var2 == 3 ? Lang.text("game.plinko.high-result", var4x) : Lang.text("game.plinko.normal-result", var4x));
         this.showResult(var1, Msg.c(var6), Msg.c(Lang.text("game.common.result-payout", this.pay)));
      });
      SlotConfig var4 = this.plugin.cfg();
      if (this.pay > 0L && var4.broadcastMin > 0.0 && (double)this.pay / this.bet >= var4.broadcastMin && this.pay >= var4.broadcastMinPay) {
         Sched.broadcast(
            this.plugin,
            Msg.c(
               Lang.text("game.plinko.broadcast", this.playerName, this.machine.name, Payouts.format((double)this.pay / this.bet), this.pay)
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
         this.plugin.machines().setPlinkoBall(this.machine, 24.0, 38.5, 0.0F);
         this.plugin.machines().setPlinkoRim(this.machine, -1, false);
         this.plugin.machines().setLabel(this.machine, this.plugin.cfg().labelFor(Machine.Kind.PLINKO));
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
               this.plugin.machines().setPlinkoBall(this.machine, 24.0, 38.5, 0.0F);
               this.plugin.machines().setPlinkoRim(this.machine, -1, false);
               this.plugin.machines().setLabel(this.machine, this.plugin.cfg().labelFor(Machine.Kind.PLINKO));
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
               .warning(Lang.text(var1 ? "game.plinko.refund-log-ok" : "game.plinko.refund-log-failed", this.playerName, this.machine.name, this.bet));
            Player var2 = this.online();
            Sched.player(
               this.plugin, var2, () -> this.plugin.msg().send(var2, var1 ? Lang.text("game.plinko.refund-ok", this.bet) : Lang.text("game.plinko.refund-failed"))
            );
         }
      }
   }
}
