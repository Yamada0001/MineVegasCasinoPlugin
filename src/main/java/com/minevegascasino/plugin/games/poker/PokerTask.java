package com.minevegascasino.plugin.games.poker;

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

public final class PokerTask implements Runnable, GameTask {
   private static final int FLY = 4;
   private static final int DEAL_GAP = 5;
   private static final int REVEAL_HOLD = 8;
   private static final int RESULT_HOLD = 60;
   public static final int TURN_SECONDS = 30;
   private int turnTimeout() { return this.plugin.cfg().pokerTurnSeconds * 20; }
   private static final float CARD_SCALE = 1.0F;
   private static final int PHASE_DEAL = 0;
   private static final int PHASE_TURN = 1;
   private static final int PHASE_BOARD = 2;
   private static final int PHASE_SHOWDOWN = 3;
   private static final int PHASE_RESULT = 4;
   private static final int PHASE_DONE = 5;
   private static final int SEAT = 1;
   private final MineVegasCasinoPlugin plugin;
   private final Machine machine;
   private final MachineRef machineRef;
   private boolean begun;
   private final double payoutFactor;
   private final UUID playerId;
   private final String playerName;
   private final PokerTable.Shoe shoe;
   private final int ante;
   private int charge;
   private long pointGain;
   private final int[] player = new int[2];
   private final int[] dealer = new int[2];
   private final int[] board = new int[5];
   private int boardCount;
   private int playerScore = -1;
   private int dealerScore = -1;
   private int result = 0;
   private int frame;
   private int phase = 0;
   private int dealDone;
   private int turnDeadline;
   private int showdownAt;
   private int revealDone;
   private int resultUntil;
   private boolean called;
   private boolean settled;
   private volatile boolean done;
   private Sched.Handle handle = Sched.NONE;
   private boolean holeShown;
   private final List<PokerTask.Flight> flights = new ArrayList<>();

   public PokerTask(MineVegasCasinoPlugin var1, Machine var2, Player var3, int var4, long var5) {
      this.plugin = var1;
      this.machine = var2;
      this.machineRef = MachineRef.capture(var2);
      this.playerId = var3.getUniqueId();
      this.payoutFactor = var2.payoutFactor(this.playerId);
      this.playerName = var3.getName();
      this.ante = Math.max(1, var4);
      this.charge = this.ante;
      this.shoe = new PokerTable.Shoe(var5);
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

   public int[] boardCards() {
      return this.board;
   }

   public int boardCount() {
      return this.boardCount;
   }

   public int ante() {
      return this.ante;
   }

   public int callCost() {
      return this.ante * 2;
   }

   public int totalStake() {
      return this.ante * 3;
   }

   public boolean called() {
      return this.called;
   }

   public int result() {
      return this.result;
   }

   public int dealerRevealed() {
      if (!this.holeShown && this.phase != 4 && this.phase != 5) {
         return this.phase == 3 ? 1 : 0;
      } else {
         return 2;
      }
   }

   public boolean canCall() {
      return this.active() && this.phase == 1 && !this.settled;
   }

   public boolean canFold() {
      return this.active() && this.phase == 1 && !this.settled;
   }

   public int secondsLeft() {
      return Math.max(0, (this.turnDeadline - this.frame) / 20);
   }

   public int playerScore() {
      if (this.playerScore >= 0) {
         return this.playerScore;
      }

      int[] var1 = new int[2 + this.boardCount];
      var1[0] = this.player[0];
      var1[1] = this.player[1];

      System.arraycopy(this.board, 0, var1, 2, this.boardCount);

      return PokerTable.score(var1, var1.length);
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
      this.plugin.machines().setLabel(this.machine, Lang.text("poker.label.dealing"));
      if (this.shoe.needsShuffle(9)) {
         this.shoe.shuffle();
         this.play(Sound.ITEM_BOOK_PAGE_TURN, 0.4F, 0.9F);
      }

      this.player[0] = this.shoe.draw();
      this.dealer[0] = this.shoe.draw();
      this.player[1] = this.shoe.draw();
      this.dealer[1] = this.shoe.draw();
      this.board[0] = this.shoe.draw();
      this.board[1] = this.shoe.draw();
      this.board[2] = this.shoe.draw();
      this.board[3] = this.shoe.draw();
      this.board[4] = this.shoe.draw();
      this.boardCount = 3;
      int var1 = 1;
      this.flights.add(new PokerTask.Flight(var1, pkSlotPlayer(0), this.player[0], PokerLayout.seatCard(1, 0)));
      var1 += 5;
      this.flights.add(new PokerTask.Flight(var1, pkSlotDealer(0), -1, PokerLayout.dealerCard(0)));
      var1 += 5;
      this.flights.add(new PokerTask.Flight(var1, pkSlotPlayer(1), this.player[1], PokerLayout.seatCard(1, 1)));
      var1 += 5;
      this.flights.add(new PokerTask.Flight(var1, pkSlotDealer(1), -1, PokerLayout.dealerCard(1)));
      var1 += 5;

      for (int var2 = 0; var2 < 3; var2++) {
         this.flights.add(new PokerTask.Flight(var1, pkSlotBoard(var2), this.board[var2], PokerLayout.boardCard(var2)));
         var1 += 5;
      }

      this.dealDone = var1 + 4;
      this.handle = Sched.timerAt(this.plugin, this.machine.at(), this, 1L, 1L);
      if (this.handle == Sched.NONE) this.abort();
   }

   static int pkSlotPlayer(int var0) {
      return 2 + var0;
   }

   static int pkSlotDealer(int var0) {
      return 6 + Math.clamp(var0, 0, 1);
   }

   static int pkSlotBoard(int var0) {
      return 8 + Math.clamp(var0, 0, 4);
   }

   @Override
   public synchronized void run() {
      if (this.done) return;
      if (!this.active()) { this.abort(); return; }
      try {
         this.tick();
      } catch (Throwable var4) {
         this.plugin.getLogger().log(Level.SEVERE, Lang.text("poker.solo.log.exception", this.machine.name), var4);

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
                  this.openTurn();
               }
               break;
            case 1:
               if (this.frame > this.turnDeadline) {
                  Player var1 = this.online();
                  if (var1 != null) {
                     this.plugin.msg().send(var1, Lang.text("poker.message.timeout"));
                  }

                  this.fold();
               }
               break;
            case 2:
               if (this.frame >= this.showdownAt) {
                  this.startShowdown();
               }
               break;
            case 3:
               if (this.frame >= this.revealDone) {
                  if (!this.holeShown) {
                     this.holeShown = true;
                     this.plugin
                        .machines()
                        .setPokerCard(
                           this.machine,
                           pkSlotDealer(0),
                           this.dealer[0],
                           PokerLayout.dealerCard(0)[0],
                           PokerLayout.dealerCard(0)[1],
                           PokerLayout.dealerCard(0)[2],
                           1.0F
                        );
                     this.play(Sound.ITEM_BOOK_PAGE_TURN, 0.6F, 0.95F);
                     this.revealDone = this.frame + 8;
                  } else if (!this.settled) {
                     this.resolve();
                  }
               }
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

         for (PokerTask.Flight var2 : this.flights) {
            double var3 = clamp((this.frame - var2.start) / 4.0);
            double var5 = var3 * var3 * (3.0 - 2.0 * var3);
            double[] var7 = PokerLayout.shoe();
            double var8 = var7[0] + (var2.to[0] - var7[0]) * var5;
            double var10 = var7[1] + (var2.to[1] - var7[1]) * var5 + 2.6 * Math.sin(Math.PI * var3);
            double var12 = var7[2] + (var2.to[2] - var7[2]) * var5;
            this.plugin.machines().setPokerCard(this.machine, var2.slot, var2.card, var8, var10, var12, 1.0F);
            if (var3 >= 1.0 && this.frame == var2.start + 4) {
               this.play(Sound.BLOCK_WOOL_PLACE, 0.25F, 1.5F);
            }
         }
      }
   }

   private void openTurn() {
      this.phase = 1;
      this.turnDeadline = this.frame + this.turnTimeout();
      this.plugin.machines().setLabel(this.machine, Lang.text("poker.solo.label.your_turn"));
      this.play(Sound.BLOCK_NOTE_BLOCK_PLING, 0.5F, 1.4F);
      Player var1 = this.online();
      Sched.player(this.plugin, var1, () -> PokerGui.openTurn(this.plugin, var1, this));
   }

   public synchronized void call() {
      if (!this.active()) return;
      if (this.canCall()) {
         Player var1 = this.online();
         if (var1 == null) {
            this.fold();
         } else if (!this.plugin.eco().has(var1, this.callCost())) {
            this.plugin.msg().send(var1, Lang.text("poker.solo.message.cannot_raise"));
         } else if (!this.plugin.eco().take(var1, this.callCost())) {
            this.plugin.msg().send(var1, Lang.text("poker.solo.message.raise_failed"));
         } else {
            this.charge = this.charge + this.callCost();
            this.called = true;
            this.phase = 2;
            this.plugin.machines().setLabel(this.machine, Lang.text("poker.solo.label.reveal"));
            this.flights.add(new PokerTask.Flight(this.frame + 2, pkSlotBoard(3), this.board[3], PokerLayout.boardCard(3)));
            this.flights.add(new PokerTask.Flight(this.frame + 2 + 5, pkSlotBoard(4), this.board[4], PokerLayout.boardCard(4)));
            this.boardCount = 5;
            this.play(Sound.ENTITY_PLAYER_LEVELUP, 0.6F, 1.5F);
            this.showdownAt = this.frame + 2 + 5 + 4 + 8;
            Player var2 = this.online();
            if (var2 != null) {
               Sched.player(this.plugin, var2, var2::closeInventory);
            }
         }
      }
   }

   public synchronized void fold() {
      if (!this.active()) return;
      if (this.canFold()) {
         this.settled = true;
         this.called = false;
         this.result = 5;
         this.phase = 4;
         this.resultUntil = this.frame + 60;
         this.plugin.machines().setLabel(this.machine, Lang.text("poker.solo.label.folded"));
         this.settleMoney(0L);
         this.announce();
      }
   }

   private void startShowdown() {
      this.phase = 3;
      this.plugin.machines().setLabel(this.machine, Lang.text("poker.solo.label.showdown"));
      this.plugin
         .machines()
         .setPokerCard(
            this.machine, pkSlotDealer(1), this.dealer[1], PokerLayout.dealerCard(1)[0], PokerLayout.dealerCard(1)[1], PokerLayout.dealerCard(1)[2], 1.0F
         );
      this.revealDone = this.frame + 8;
      this.play(Sound.ITEM_BOOK_PAGE_TURN, 0.7F, 1.0F);
   }

   private void resolve() {
      if (!this.settled) {
         this.settled = true;
         int[] var1 = new int[7];
         int[] var2 = new int[7];
         var1[0] = this.player[0];
         var1[1] = this.player[1];
         var2[0] = this.dealer[0];
         var2[1] = this.dealer[1];

         System.arraycopy(this.board, 0, var1, 2, 5);
         System.arraycopy(this.board, 0, var2, 2, 5);

         this.playerScore = PokerTable.score(var1, 7);
         this.dealerScore = PokerTable.score(var2, 7);
         this.result = PokerTable.result(this.playerScore, this.dealerScore);
         long var6 = Payouts.withReturnedStake(PokerTable.payout(this.ante, this.result, this.playerScore),
            this.result == 2 || this.result == 3 ? this.charge : 0, this.payoutFactor);
         this.phase = 4;
         this.resultUntil = this.frame + 60;
         if (var6 > 0L) {
            this.plugin.eco().give(Bukkit.getOfflinePlayer(this.playerId), var6);
            this.machine.moneyOut += var6;
         }

         World var5 = Bukkit.getWorld(this.machine.worldName);
         if (var5 != null) {
            var5.playSound(this.machine.center(var5), var6 > 0L ? Sound.ENTITY_PLAYER_LEVELUP : Sound.BLOCK_NOTE_BLOCK_BELL, 0.9F, var6 > 0L ? 1.1F : 0.8F);
         }

         this.plugin.machines().setLabel(this.machine, Lang.text("poker.solo.label.result", PokerTable.resultTag(this.result), PokerTable.resultName(this.result)));
         this.settleMoney(var6);
         this.announce();
      }
   }

   private void settleMoney(long var1) {
      this.machine.spins++;
      this.machine.moneyIn = this.machine.moneyIn + this.charge;
      this.plugin.rank().add(this.machine, this.playerId, this.playerName, this.charge);
      this.plugin.requestSave();
      this.pointGain = this.plugin.book(this.machine, this.playerId, this.playerName, this.charge, var1, this.note());
   }

   private String note() {
      int score = this.playerScore < 0 ? this.playerScore() : this.playerScore;
      String playerHand = PokerTable.categoryName(score);
      if (this.result == PokerTable.FOLD) {
         return Lang.text("poker.solo.note.fold", playerHand);
      }

      String dealerHand = PokerTable.categoryName(this.dealerScore);
      String outcome = PokerTable.resultName(this.result);
      int bonus = this.result == PokerTable.WIN || this.result == PokerTable.NO_QUALIFY ? PokerTable.antePays(score) : 0;
      return bonus > 0 ? Lang.text("poker.solo.note.bonus", playerHand, dealerHand, outcome, bonus) : Lang.text("poker.solo.note.outcome", playerHand, dealerHand, outcome);
   }

   private void announce() {
      Player var1 = this.online();
      long var2 = this.settledPay();
      String var4 = PokerTable.categoryName(this.playerScore < 0 ? this.playerScore() : this.playerScore);
      Sched.player(
         this.plugin,
         var1,
         () -> {
            if (this.result == 5) {
               this.plugin.msg().send(var1, Msg.c(Lang.text("poker.solo.message.folded", this.charge)));
               this.showResult(var1, Lang.text("poker.solo.title.fold"), Msg.c(Lang.text("poker.solo.title.fold_ante", this.ante, this.pointSuffix())));
            } else {
               String var5x = Msg.c(Lang.text("poker.solo.message.hand_comparison", var4, PokerTable.categoryName(this.dealerScore)));
               if (var2 > 0L) {
                  this.plugin.msg().send(var1, Msg.fill(this.plugin.cfg().msgWin, "line", var5x, "pay", String.valueOf(var2)));
                  this.showResult(
                     var1,
                     PokerTable.resultTag(this.result) + "&l" + PokerTable.resultName(this.result),
                     Msg.c(Lang.text("poker.solo.title.payout", var2, var4, this.pointSuffix()))
                  );
               } else {
                  this.plugin.msg().send(var1, Msg.c(Lang.text("poker.solo.message.no_payout", var5x, PokerTable.resultTag(this.result), PokerTable.resultName(this.result))));
                  this.showResult(var1, "&8&l" + PokerTable.resultName(this.result), Msg.c(var5x + this.pointSuffix()));
               }
            }

            if (var1.getOpenInventory().getTopInventory().getHolder() instanceof PokerGui.Holder var7 && var7.task == this) {
               var1.closeInventory();
            }
         }
      );
      int var5 = this.playerScore < 0 ? this.playerScore() : this.playerScore;
      if (this.result == 1 && PokerTable.category(var5) >= 6) {
         Sched.broadcast(
            this.plugin,
            Msg.c(
               Lang.text("poker.solo.broadcast", this.playerName, this.machine.name, PokerTable.categoryName(var5), var2)
            )
         );
      }
   }

   private String pointSuffix() {
      return this.pointGain > 0L ? Lang.text("poker.points_suffix", this.pointGain) : "";
   }

   private long settledPay() {
      return this.playerScore < 0 ? 0L : Payouts.withReturnedStake(PokerTable.payout(this.ante, this.result, this.playerScore),
         this.result == 2 || this.result == 3 ? this.charge : 0, this.payoutFactor);
   }

   private void finish() {
      if (!this.done) {
         this.done = true;
         Sched.cancel(this.handle);
         this.plugin.machines().clearPoker(this.machine);
         this.machine.busy = false;
         this.plugin.untrack(this);
         this.plugin.machines().setLabel(this.machine, this.plugin.cfg().labelFor(Machine.Kind.POKER));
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
                     Times.times(Duration.ofMillis(150L), Duration.ofMillis(2200L), Duration.ofMillis(400L))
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
               this.plugin.machines().clearPoker(this.machine);

               this.plugin.machines().setLabel(this.machine, this.plugin.cfg().labelFor(Machine.Kind.POKER));
            }
         } catch (RuntimeException cleanupFailure) {
            this.plugin.getLogger().log(Level.WARNING, Lang.text("game.common.animation-failed", this.machine.name), cleanupFailure);
         }
         if (!this.settled) {
            boolean var1 = this.plugin.eco().give(Bukkit.getOfflinePlayer(this.playerId), this.charge);
            this.plugin
               .getLogger()
               .warning(var1 ? Lang.text("poker.solo.log.refund", this.playerName, this.machine.name, this.charge) : Lang.text("poker.solo.log.refund_failed", this.playerName, this.machine.name, this.charge));
            Player var2 = this.online();
            Sched.player(
               this.plugin,
               var2,
               () -> this.plugin.msg().send(var2, var1 ? Lang.text("poker.message.maintenance_refunded", this.charge) : Lang.text("poker.message.maintenance_refund_failed"))
            );
         }
      }
   }

   private record Flight(int start, int slot, int card, double[] to) {}
}
