package com.minevegascasino.plugin;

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
   private final UUID playerId;
   private final String playerName;
   private final int bet;
   private final int segment;
   private final int quarters;
   private final long pay;
   private final WheelPlan plan;
   private int lastFace = -1;
   private int lastBulbs = -1;
   private double lastWhole = Double.NEGATIVE_INFINITY;
   private double lastPennant = Double.NaN;
   private int frame = 0;
   private boolean settled = false;
   private double lastPlateTurn = Double.NaN;
   private int lastPlateFace = -1;
   private boolean done = false;
   private Sched.Handle handle = Sched.NONE;

   public WheelTask(MineVegasCasinoPlugin var1, Machine var2, Player var3, int var4, int var5, long var6) {
      this.plugin = var1;
      this.machine = var2;
      this.playerId = var3.getUniqueId();
      this.playerName = var3.getName();
      this.bet = var4;
      this.segment = var5;
      this.quarters = WheelTable.quarters(var5);
      this.pay = var6;
      this.plan = new WheelPlan(var2.wheelStop, var5, System.nanoTime(), WheelTable.kindOf(this.quarters));
   }

   @Override
   public UUID playerId() {
      return this.playerId;
   }

   public void begin() {
      this.machine.busy = true;
      this.plugin.track(this);
      this.plugin.machines().setLabel(this.machine, "&6&l命运之轮 &e&l▶ 转动中");
      this.plugin.machines().setPennant(this.machine, 0.0, 0);
      this.play(Sound.BLOCK_IRON_TRAPDOOR_OPEN, 0.7F, 1.2F);
      this.handle = Sched.timerAt(this.plugin, this.machine.at(), this, 1L, 1L);
   }

   @Override
   public void run() {
      try {
         this.tick();
      } catch (Throwable var4) {
         this.plugin.getLogger().log(Level.SEVERE, "[赌场] " + this.machine.name + " 动画异常，按中断处理（退款并解锁）", var4);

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

         this.lastFace = var7;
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
         String var4x = WheelTable.multiplierText(this.segment, var1.wheelDivisor);
         if (this.quarters <= 0) {
            this.plugin.msg().send(var2, var1.msgLose);
            this.showResult(var2, Msg.c("&8&l空　白"), Msg.c("&7这一格没有奖励"));
         } else {
            String var5x = Msg.c("&e第 &6" + (this.segment + 1) + " &e格 · &b" + var4x);
            this.plugin.msg().send(var2, Msg.fill(var1.msgWin, "line", var5x, "pay", String.valueOf(this.pay)));
            String var6 = var3 == 4 ? "&6&l头　奖" : "&e&l" + var4x;
            this.showResult(var2, Msg.c(var6), Msg.c("&f+" + this.pay + " &f金币"));
         }
      });
      double var7 = (double)this.quarters / var1.wheelDivisor;
      if (this.pay > 0L && var1.broadcastMin > 0.0 && var7 >= var1.broadcastMin && this.pay >= var1.broadcastMinPay) {
         Sched.broadcast(
            this.plugin,
            Msg.c(
               "&8[&6&l命运之轮&8] &r&e"
                  + this.playerName
                  + " &f在 &6"
                  + this.machine.name
                  + " &f转出了 &6"
                  + WheelTable.multiplierText(this.segment, var1.wheelDivisor)
                  + " &f的大奖，抱走 &6"
                  + this.pay
                  + " &f金币！"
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
                     Times.times(Duration.ofMillis(150L), Duration.ofMillis(1600L), Duration.ofMillis(400L))
                  )
               );
            } catch (Throwable var4) {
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
   public void abort() {
      if (!this.done) {
         this.done = true;
         Sched.cancel(this.handle);
         this.machine.busy = false;
         this.plugin.untrack(this);
         this.machine.wheelTurn = WheelPlan.restTurn(this.machine.wheelStop);
         this.plugin.machines().setWheelPlate(this.machine, this.machine.wheelTurn, 0, 0);
         this.plugin.machines().setWheelBulbs(this.machine, 4);
         this.plugin.machines().setLabel(this.machine, this.plugin.cfg().labelFor(Machine.Kind.WHEEL));
         if (this.settled) {
            this.plugin.getLogger().info("[中断] " + this.playerName + " @" + this.machine.name + " 已结算，跳过退款");
         } else {
            boolean var1 = this.plugin.eco().give(Bukkit.getOfflinePlayer(this.playerId), this.bet);
            this.plugin
               .getLogger()
               .warning("[轮盘中断] " + this.playerName + " @ " + this.machine.name + " 退还注额 " + this.bet + " 金币 -> " + (var1 ? "已退" : "退还失败，需人工补发"));
            Player var2 = this.online();
            Sched.player(
               this.plugin, var2, () -> this.plugin.msg().send(var2, var1 ? "&e机器维护，这一转已取消，注额 &f" + this.bet + " &e金币已退回。" : "&c机器维护，这一转已取消，但注额退回失败，请联系管理员。")
            );
         }
      }
   }
}
