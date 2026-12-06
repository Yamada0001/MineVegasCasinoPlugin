package com.minevegascasino.plugin.games.slot;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.config.SymbolDef;
import com.minevegascasino.plugin.games.shared.GameTask;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.machine.Payouts;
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

public final class SpinTask implements Runnable, GameTask {
   private static final double LEVER_SWING = -38.0;
   private static final int LAMP_LIT = 0;
   private static final int LAMP_MID = 1;
   private static final int LAMP_DIM = 2;
   private final MineVegasCasinoPlugin plugin;
   private final Machine machine;
   private final MachineRef machineRef;
   private boolean begun;
   private final UUID playerId;
   private final String playerName;
   private final int bet;
   private final int[] result;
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
   private int frame = 0;
   private boolean settled = false;
   private volatile boolean done = false;
   private Sched.Handle handle = Sched.NONE;

   public SpinTask(MineVegasCasinoPlugin var1, Machine var2, Player var3, int var4, int[] var5, double var6, long var8) {
      this.plugin = var1;
      this.machine = var2;
      this.machineRef = MachineRef.capture(var2);
      double payoutFactor = var2.payoutFactor(var3.getUniqueId());
      this.playerId = var3.getUniqueId();
      this.playerName = var3.getName();
      this.bet = var4;
      this.result = var5.clone();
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
      this.plugin.machines().setLabel(this.machine, Lang.text("game.slot.label-spinning"));
      this.plugin.machines().setLever(this.machine, 0.0, 3);
      this.plugin.machines().setLights(this.machine, 0);
      this.play(Sound.BLOCK_IRON_TRAPDOOR_OPEN, 0.7F, 1.4F);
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

         if (!this.settled && this.frame >= this.plan.resultTick) {
            this.settled = true;
            this.settle();
         }

         if (this.frame >= this.plan.endTick) {
            this.finish();
         }
      }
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

   private void settle() {
      SlotConfig var1 = this.plugin.cfg();
      this.machine.spins++;
      this.machine.moneyIn = this.machine.moneyIn + this.bet;
      this.plugin.rank().add(this.machine, this.playerId, this.playerName, this.bet);
      boolean var2 = false;
      if (this.pay > 0L) {
         var2 = this.plugin.eco().give(Bukkit.getOfflinePlayer(this.playerId), this.pay);
         if (var2) {
            this.machine.moneyOut = this.machine.moneyOut + this.pay;
         } else {
            this.plugin
               .getLogger()
               .warning(
                  Lang.text("game.slot.payout-failed-log", this.playerName, this.pay, this.machine.name, this.bet, this.multiplier)
               );
         }
      }

      this.plugin.requestSave();
      String var3 = "";
      if (this.pay > 0L) {
         String var4 = Msg.fill(this.triple() ? var1.msgTriple : var1.msgPair, "name", this.syms[0].coloredName());
         var3 = Msg.c(var4);
      }

      Player var6 = this.online();
      if (var6 != null) {
         String var5 = var3;
         Sched.player(
            this.plugin,
            var6,
            () -> {
               if (this.pay > 0L) {
                  String var4x = Msg.fill(var1.msgWin, "line", var5, "pay", String.valueOf(this.pay));
                  this.plugin.msg().send(var6, var4x);
                  this.showResult(
                     var6,
                     Msg.c(Lang.text(this.triple() ? "game.slot.triple-result" : "game.slot.pair-result")),
                     Msg.c(Lang.text("game.slot.win-result", this.syms[0].name(), this.pay))
                  );
                  var6.playSound(
                     this.machine.center(var6.getWorld()),
                     this.multiplier >= var1.broadcastMin ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_PLAYER_LEVELUP,
                     0.9F,
                     1.0F
                  );
               } else {
                  this.plugin.msg().send(var6, var1.msgLose);
                  this.showResult(var6, Msg.c(Lang.text("game.slot.loss-result")), Msg.c(Lang.text("game.slot.loss-info")));
                  var6.playSound(this.machine.center(var6.getWorld()), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7F, 0.7F);
               }
            }
         );
      }

      this.plugin
         .book(
            this.machine,
            this.playerId,
            this.playerName,
            this.bet,
            this.pay,
            Lang.text(
               !var2 && this.pay != 0L ? "game.slot.ledger-payout-failed" : "game.slot.ledger-result",
               this.names(), WheelGui.fmt(this.multiplier)
            )
         );
      if (this.pay > 0L && var1.broadcastMin > 0.0 && this.multiplier >= var1.broadcastMin && this.pay >= var1.broadcastMinPay) {
         String var7 = Msg.c(Lang.text(
            "game.slot.broadcast", this.playerName, this.machine.name, var3, WheelGui.fmt(this.multiplier), this.pay
         ));
         Sched.broadcast(this.plugin, var7);
      }
   }

   private void finish() {
      if (!this.done) {
         this.done = true;
         Sched.cancel(this.handle);
         this.machine.busy = false;
         this.plugin.untrack(this);
         this.plugin.machines().setLabel(this.machine, this.plugin.cfg().coloredLabel());
         this.plugin.machines().setLever(this.machine, 0.0, 4);
         this.plugin.machines().setLights(this.machine, 0);

         for (int var1 = 0; var1 < 3; var1++) {
            int var2 = (int)Math.floorMod(Math.round(this.machine.reelTurn[var1]), 8L);
            this.machine.reelTurn[var1] = var2;
            this.plugin.machines().setDrum(this.machine, var1, var2, 0, 0.0, 2);
         }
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
                     Times.times(Duration.ofMillis(150L), Duration.ofMillis(1500L), Duration.ofMillis(400L))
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

   private String names() {
      StringBuilder var1 = new StringBuilder();

      for (int var2 = 0; var2 < 3; var2++) {
         var1.append(var2 == 0 ? "" : "-").append(this.syms[var2].id());
      }

      return var1.toString();
   }

   private boolean triple() {
      return this.result[0] == this.result[1] && this.result[1] == this.result[2];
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
               this.plugin.machines().setLabel(this.machine, this.plugin.cfg().coloredLabel());
               this.plugin.machines().setLights(this.machine, 0);
               this.plugin.machines().resetReels(this.machine);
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
               .warning(Lang.text(var1 ? "game.slot.refund-log-ok" : "game.slot.refund-log-failed", this.playerName, this.machine.name, this.bet));
            Player var2 = this.online();
            if (var2 != null) {
               Sched.player(
                  this.plugin,
                  var2,
                  () -> this.plugin.msg().send(var2, var1 ? Lang.text("game.common.refund-ok", this.bet) : Lang.text("game.common.refund-failed"))
               );
            }
         }
      }
   }
}
