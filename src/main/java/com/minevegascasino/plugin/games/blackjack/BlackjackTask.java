package com.minevegascasino.plugin.games.blackjack;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.games.shared.GameTask;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.machine.Payouts;
import com.minevegascasino.plugin.util.Sched;

import java.time.Duration;
import java.util.ArrayList;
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

public final class BlackjackTask implements Runnable, GameTask {
   private static final int FLY = 4;
   private static final int DEAL_GAP = 5;
   private static final int DEALER_GAP = 7;
   private static final int REVEAL_HOLD = 7;
   private static final int RESULT_HOLD = 45;
   private static final int TURN_TIMEOUT = 1200;
   private static final int PHASE_DEAL = 0;
   private static final int PHASE_TURN = 1;
   private static final int PHASE_WAIT = 2;
   private static final int PHASE_DEALER = 3;
   private static final int PHASE_RESULT = 4;
   private static final int PHASE_DONE = 5;
   private final MineVegasCasinoPlugin plugin;
   private final Machine machine;
   private final MachineRef machineRef;
   private boolean begun;
   private final double payoutFactor;
   private final UUID playerId;
   private final String playerName;
   private final BlackjackTable.Shoe shoe;
   private final boolean forceNatural;
   private final int[] player = new int[12];
   private final int[] dealer = new int[12];
   private int pn;
   private int dn;
   private int bet;
   private int charge;
   private boolean doubled;
   private int frame;
   private int phase = 0;
   private int dealDone;
   private int turnDeadline;
   private int waitUntil;
   private int dealerStart;
   private int nextDraw;
   private int resultUntil;
   private boolean holeShown;
   private boolean playerBust;
   private boolean settled;
   private volatile boolean done;
   private Sched.Handle handle = Sched.NONE;
   private final List<BlackjackTask.Flight> flights = new ArrayList<>();

   public BlackjackTask(MineVegasCasinoPlugin var1, Machine var2, Player var3, int var4, long var5) {
      this(var1, var2, var3, var4, var5, false);
   }

   public BlackjackTask(MineVegasCasinoPlugin var1, Machine var2, Player var3, int var4, long var5, boolean var7) {
      this.plugin = var1;
      this.machine = var2;
      this.machineRef = MachineRef.capture(var2);
      this.playerId = var3.getUniqueId();
      this.payoutFactor = var2.payoutFactor(this.playerId);
      this.playerName = var3.getName();
      this.bet = var4;
      this.charge = var4;
      this.shoe = new BlackjackTable.Shoe(var5);
      this.forceNatural = var7;
   }

   public boolean active() {
      return !this.done && this.machineRef.isCurrent(this.plugin.machines()) && this.plugin.taskActive(this);
   }

   public Machine machine() {
      return this.machine;
   }

   public int[] playerCards() {
      return this.player;
   }

   public int[] dealerCards() {
      return this.dealer;
   }

   public int playerCount() {
      return this.pn;
   }

   public int dealerCount() {
      return this.dn;
   }

   public int dealerUpCard() {
      return this.dn > 0 ? this.dealer[0] : 0;
   }

   public int bet() {
      return this.bet;
   }

   public boolean canDouble() {
      return this.active() && this.phase == 1 && this.pn == 2 && !this.doubled && !this.settled;
   }

   public int secondsLeft() {
      return Math.max(0, (this.turnDeadline - this.frame) / 20);
   }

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
      this.plugin.machines().setLabel(this.machine, Lang.text("game.blackjack.label-dealing"));
      this.shoe.ensure(24);
      if (this.forceNatural) {
         this.shoe.forceNext(0, 4, 12, 5);
      }

      this.pn = 0;
      this.dn = 0;
      this.player[this.pn++] = this.shoe.draw();
      this.dealer[this.dn++] = this.shoe.draw();
      this.player[this.pn++] = this.shoe.draw();
      this.dealer[this.dn++] = this.shoe.draw();
      int var1 = 0;

      for (int var2 = 0; var2 < 2; var2++) {
         this.flights.add(new BlackjackTask.Flight(1 + var1, var2, this.player[var2], false, var2));
         var1 += 5;
         this.flights.add(new BlackjackTask.Flight(1 + var1, 8 + var2, var2 == 1 ? -1 : this.dealer[var2], true, var2));
         var1 += 5;
      }

      this.dealDone = 1 + var1 + 4;
      this.play(Sound.BLOCK_IRON_TRAPDOOR_OPEN, 0.5F, 1.4F);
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
         this.updateFlights();
         switch (this.phase) {
            case 0:
               if (this.frame >= this.dealDone) {
                  if (BlackjackTable.blackjack(this.player, this.pn)) {
                     this.plugin.machines().setLabel(this.machine, Lang.text("game.blackjack.label-natural"));
                     this.startDealer(Lang.text("game.blackjack.label-reveal"));
                  } else {
                     this.phase = 1;
                     this.turnDeadline = this.frame + 1200;
                     this.plugin.machines().setLabel(this.machine, Lang.text("game.blackjack.label-turn"));
                     this.openTurn();
                  }
               }
               break;
            case 1:
               if (this.frame > this.turnDeadline) {
                  Player var1 = this.online();
                  if (var1 != null) {
                     this.plugin.msg().send(var1, Lang.text("game.blackjack.stand-timeout"));
                  }

                  this.stand();
               }
               break;
            case 2:
               if (this.frame >= this.waitUntil) {
                  this.afterAction();
               }
               break;
            case 3:
               this.dealerStep();
               break;
            case 4:
               if (this.frame >= this.resultUntil) {
                  this.finish();
               }
         }
      }
   }

   private void updateFlights() {
      if (!this.flights.isEmpty()) {
         this.flights.removeIf(var1 -> this.frame > var1.start + 4);

         for (BlackjackTask.Flight var2 : this.flights) {
            double var3 = clamp((this.frame - var2.start) / 4.0);
            double var5 = var3 * var3 * (3.0 - 2.0 * var3);
            double[] var7 = BlackjackLayout.shoe();
            double[] var8 = BlackjackLayout.card(var2.toDealer, var2.index);
            double var9 = var7[0] + (var8[0] - var7[0]) * var5;
            double var11 = var7[1] + (var8[1] - var7[1]) * var5 + 2.4 * Math.sin(Math.PI * var3);
            double var13 = var7[2] + (var8[2] - var7[2]) * var5;
            this.plugin.machines().setBlackjackCard(this.machine, var2.slot, var2.card, var9, var11, var13, 1.0F);
            if (var3 >= 1.0 && this.frame == var2.start + 4) {
               this.play(Sound.BLOCK_WOOL_PLACE, 0.25F, 1.5F);
            }
         }
      }
   }

   public synchronized void hit() {
      if (!this.active()) return;
      if (this.phase == 1 && !this.done) {
         Player var1 = this.online();
         if (var1 != null) {
            if (this.pn >= 11) {
               // Tell the player why the button did nothing instead of silently standing.
               this.plugin.msg().send(var1, Lang.text("game.blackjack.auto-stand", this.pn));
               this.play(Sound.BLOCK_NOTE_BLOCK_BASS, 0.5F, 0.8F);
               this.stand();
            } else {
               int var2 = this.shoe.draw();
               this.player[this.pn] = var2;
               int var3 = this.pn++;
               if (var3 < 8) {
                  this.flights.add(new BlackjackTask.Flight(this.frame, var3, var2, false, var3));
               }

               this.play(Sound.ITEM_BOOK_PAGE_TURN, 0.5F, 1.3F);
               this.phase = 2;
               this.waitUntil = this.frame + 4 + 2;
               this.machine.busy = true;
            }
         }
      }
   }

   public synchronized void stand() {
      if (!this.active()) return;
      if (this.phase == 1 || this.phase == 2) {
         this.startDealer(Lang.text("game.blackjack.label-dealer-hit"));
      }
   }

   public synchronized void doubleDown() {
      if (!this.active()) return;
      if (this.canDouble()) {
         Player var1 = this.online();
         if (var1 != null) {
            if (!this.plugin.eco().has(var1, this.bet)) {
               this.plugin.msg().send(var1, Lang.text("game.blackjack.double-not-enough"));
            } else if (!this.plugin.eco().take(var1, this.bet)) {
               this.plugin.msg().send(var1, Lang.text("game.blackjack.double-charge-failed"));
            } else {
               this.charge = this.charge + this.bet;
               this.bet *= 2;
               this.doubled = true;
               int var2 = this.shoe.draw();
               this.player[this.pn] = var2;
               int var3 = this.pn++;
               if (var3 < 8) {
                  this.flights.add(new BlackjackTask.Flight(this.frame, var3, var2, false, var3));
               }

               this.play(Sound.ENTITY_PLAYER_LEVELUP, 0.5F, 1.6F);
               this.phase = 2;
               this.waitUntil = this.frame + 4 + 2;
            }
         }
      }
   }

   private void afterAction() {
      if (BlackjackTable.bust(this.player, this.pn)) {
         this.plugin.machines().setLabel(this.machine, Lang.text("game.blackjack.label-bust"));
         this.startDealer(Lang.text("game.blackjack.label-bust"));
      } else if (this.doubled) {
         this.startDealer(Lang.text("game.blackjack.label-dealer-hit"));
      } else {
         this.phase = 1;
         this.turnDeadline = this.frame + 1200;
         this.plugin.machines().setLabel(this.machine, Lang.text("game.blackjack.label-turn"));
         this.openTurn();
      }
   }

   private void startDealer(String var1) {
      this.phase = 3;
      this.playerBust = BlackjackTable.bust(this.player, this.pn);
      this.dealerStart = this.frame + 2;
      this.nextDraw = this.dealerStart + 7;
      this.holeShown = false;
      this.plugin.machines().setLabel(this.machine, var1);
   }

   private void dealerStep() {
      if (!this.holeShown && this.frame >= this.dealerStart) {
         this.holeShown = true;
         double[] var3 = BlackjackLayout.dealerCard(1);
         this.plugin.machines().setBlackjackCard(this.machine, 9, this.dealer[1], var3[0], var3[1], var3[2], 1.0F);
         this.play(Sound.ITEM_BOOK_PAGE_TURN, 0.7F, 1.0F);
      } else if (this.holeShown) {
         if (this.playerBust) {
            if (this.frame >= this.nextDraw) {
               this.resolve();
            }
         } else if (this.frame >= this.nextDraw) {
            if (BlackjackTable.dealerHits(this.dealer, this.dn) && this.dn < 11) {
               int var1 = this.shoe.draw();
               this.dealer[this.dn] = var1;
               int var2 = this.dn++;
               if (var2 < 8) {
                  this.flights.add(new BlackjackTask.Flight(this.frame, 8 + var2, var1, true, var2));
               }

               this.play(Sound.ITEM_BOOK_PAGE_TURN, 0.5F, 1.1F);
               this.nextDraw = this.frame + 7;
            } else {
               this.resolve();
            }
         }
      }
   }

   private void resolve() {
      if (!this.settled) {
         this.settled = true;
         this.phase = 4;
         this.resultUntil = this.frame + 45;
         int var1 = BlackjackTable.result(this.player, this.pn, this.dealer, this.dn);
         long basePay = BlackjackTable.payout(this.bet, var1);
         long var2 = var1 == 1 ? basePay : Payouts.scale(basePay, this.payoutFactor);
         if (var2 > 0L) {
            this.plugin.eco().give(Bukkit.getOfflinePlayer(this.playerId), var2);
            this.machine.moneyOut += var2;
         }

         this.machine.spins++;
         this.machine.moneyIn = this.machine.moneyIn + this.charge;
         this.plugin.rank().add(this.machine, this.playerId, this.playerName, this.charge);
         this.plugin.requestSave();
         this.plugin.book(this.machine, this.playerId, this.playerName, this.charge, var2, null);
         int var4 = BlackjackTable.total(this.player, this.pn);
         int var5 = BlackjackTable.total(this.dealer, this.dn);
         World var6 = Bukkit.getWorld(this.machine.worldName);
         if (var6 != null) {
            var6.playSound(this.machine.center(var6), var2 > 0L ? Sound.ENTITY_PLAYER_LEVELUP : Sound.BLOCK_NOTE_BLOCK_BELL, 0.9F, var1 == 3 ? 0.7F : 1.1F);
         }

         this.plugin.machines().setLabel(this.machine, Lang.text("game.blackjack.label-result", BlackjackTable.resultTag(var1), BlackjackTable.resultName(var1)));
         Player var7 = this.online();
         Sched.player(this.plugin, var7, () -> {
            String var7x = Msg.c(Lang.text("game.blackjack.score", var4, var5));
            if (var2 > 0L) {
               this.plugin.msg().send(var7, Msg.fill(this.plugin.cfg().msgWin, "line", var7x, "pay", String.valueOf(var2)));
               this.showResult(var7, BlackjackTable.resultTag(var1) + "&l" + BlackjackTable.resultName(var1), Msg.c(Lang.text("game.common.result-payout", var2)));
            } else {
               this.plugin.msg().send(var7, Msg.c(Lang.text("game.blackjack.loss", var4, var5, BlackjackTable.resultTag(var1), BlackjackTable.resultName(var1))));
               this.showResult(var7, "&8&l" + BlackjackTable.resultName(var1), var7x);
            }

            if (var7.getOpenInventory().getTopInventory().getHolder() instanceof BlackjackGui.Holder var8 && var8.task == this) {
               var7.closeInventory();
            }
         });
         if (var1 == 3) {
            Sched.broadcast(
               this.plugin, Msg.c(Lang.text("game.blackjack.broadcast", this.playerName, this.machine.name, var2))
            );
         }
      }
   }

   private void finish() {
      if (!this.done) {
         this.done = true;
         Sched.cancel(this.handle);
         this.plugin.machines().clearBlackjack(this.machine);
         this.machine.busy = false;
         this.plugin.untrack(this);
         this.plugin.machines().setLabel(this.machine, this.plugin.cfg().labelFor(Machine.Kind.BLACKJACK));
      }
   }

   private void openTurn() {
      Player var1 = this.online();
      if (var1 != null) {
         Sched.player(this.plugin, var1, () -> BlackjackGui.openTurn(this.plugin, var1, this));
      }
   }

   private Player online() {
      return Bukkit.getPlayer(this.playerId);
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
                     Times.times(Duration.ofMillis(150L), Duration.ofMillis(2000L), Duration.ofMillis(400L))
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

   private static double clamp(double var0) {
      return var0 == 0.0 ? var0 : Math.clamp(var0, 0.0, 1.0);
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
               this.plugin.machines().clearBlackjack(this.machine);

               this.plugin.machines().setLabel(this.machine, this.plugin.cfg().labelFor(Machine.Kind.BLACKJACK));
            }
         } catch (RuntimeException cleanupFailure) {
            this.plugin.getLogger().log(Level.WARNING, Lang.text("game.common.animation-failed", this.machine.name), cleanupFailure);
         }
         if (!this.settled) {
            boolean var1 = this.plugin.eco().give(Bukkit.getOfflinePlayer(this.playerId), this.charge);
            this.plugin
               .getLogger()
               .warning(Lang.text(var1 ? "game.blackjack.refund-log-ok" : "game.blackjack.refund-log-failed", this.playerName, this.machine.name, this.charge));
            Player var2 = this.online();
            Sched.player(
               this.plugin,
               var2,
               () -> this.plugin.msg().send(var2, var1 ? Lang.text("game.blackjack.refund-ok", this.charge) : Lang.text("game.blackjack.refund-failed"))
            );
         }
      }
   }

   private record Flight(int start, int slot, int card, boolean toDealer, int index) {}
}
