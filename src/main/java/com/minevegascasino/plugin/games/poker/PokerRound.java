package com.minevegascasino.plugin.games.poker;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.games.blackjack.BlackjackTable;
import com.minevegascasino.plugin.games.shared.GameTask;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.util.Sched;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.title.Title.Times;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

public final class PokerRound implements Runnable, GameTask {
   public static final int TURN_SECONDS = 30;
   private static final int TURN_TIMEOUT = 600;
   private static final int FLY = 4;
   private static final int DEAL_GAP = 5;
   private static final int REVEAL_HOLD = 12;
   private static final int RESULT_HOLD = 80;
   private static final float CARD_SCALE = 1.0F;
   private static final int PHASE_DEAL = 0;
   private static final int PHASE_TURN = 1;
   private static final int PHASE_BOARD = 2;
   private static final int PHASE_SHOWDOWN = 3;
   private static final int PHASE_RESULT = 4;
   private final MineVegasCasinoPlugin plugin;
   private final Machine machine;
   private final int ante;
   private final PokerTable.Shoe shoe;
   private final List<PokerRound.Seat> seats;
   private final int[] board = new int[5];
   private int boardCount;
   private final List<PokerRound.Flight> flights = new ArrayList<>();
   private int frame;
   private int phase = 0;
   private int dealDone;
   private int turnIdx = -1;
   private int turnDeadline;
   private int showdownAt;
   private int revealDone;
   private int resultUntil;
   private PokerRound.Seat current;
   private boolean settled;
   private boolean done;
   private Sched.Handle handle = Sched.NONE;

   private PokerRound(MineVegasCasinoPlugin var1, Machine var2, int var3, List<PokerRound.Sit> var4, long var5) {
      this.plugin = var1;
      this.machine = var2;
      this.ante = Math.max(1, var3);
      this.shoe = new PokerTable.Shoe(var5);
      ArrayList<Seat> var7 = new ArrayList<>(var4.size());

      for (PokerRound.Sit var9 : var4) {
         var7.add(new PokerRound.Seat(var9.seat(), var9.player()));
      }

      var7.sort(Comparator.comparingInt(PokerRound.Seat::index));
      this.seats = var7;
   }

   public static boolean start(MineVegasCasinoPlugin var0, Machine var1, int var2, List<PokerRound.Sit> var3) {
      if (!var1.busy && var3.size() >= 2) {
         int var4 = Math.max(1, var2);
         ArrayList<Player> var5 = new ArrayList<>(var3.size());

         for (PokerRound.Sit var7 : var3) {
            Player var8 = var7.player();
            if (!var0.eco().has(var8, var4) || !var0.eco().take(var8, var4)) {
               for (Player var10 : var5) {
                  var0.eco().give(var10, var4);
               }

               tell(var0, var8, Lang.text("poker.round.ante_failed", var4));
               return false;
            }

            var5.add(var8);
         }

         PokerRound var11 = new PokerRound(var0, var1, var4, var3, System.nanoTime());
         var1.busy = true;

         for (PokerRound.Seat var13 : var11.seats) {
            var13.paid = var4;
         }

         var11.begin();
         return true;
      } else {
         return false;
      }
   }

   private void begin() {
      this.plugin.track(this);
      this.plugin.machines().setLabel(this.machine, Lang.text("poker.label.dealing"));
      int var1 = this.seats.size() * 2 + 5;
      if (this.shoe.needsShuffle(var1)) {
         this.shoe.shuffle();
         this.play(Sound.ITEM_BOOK_PAGE_TURN, 0.4F, 0.9F);
      }

      byte var2 = 1;

      for (PokerRound.Seat var4 : this.seats) {
         for (int var5 = 0; var5 < 2; var5++) {
            var4.hole[var5] = this.shoe.draw();
            this.flights.add(new PokerRound.Flight(var2, seatSlot(var4.index, var5), -1, PokerLayout.seatCard(var4.index, var5)));
            var2 += 5;
         }
      }

      for (int var6 = 0; var6 < 5; var6++) {
         this.board[var6] = this.shoe.draw();
      }

      this.boardCount = 3;

      for (int var7 = 0; var7 < 3; var7++) {
         this.flights.add(new PokerRound.Flight(var2, boardSlot(var7), this.board[var7], PokerLayout.boardCard(var7)));
         var2 += 5;
      }

      this.dealDone = var2 + 4;

      for (PokerRound.Seat var9 : this.seats) {
         Player var10 = var9.online();
         if (var10 != null) {
            tell(
               this.plugin,
               var10,
               Lang.text("poker.round.started", this.ante, this.seats.size(), var9.index + 1, PokerLobby.seatName(var9.index))
            );
         }
      }

      this.handle = Sched.timerAt(this.plugin, this.machine.at(), this, 1L, 1L);
   }

   static int seatSlot(int var0, int var1) {
      return Math.clamp(var0, 0, 2) * 2 + Math.clamp(var1, 0, 1);
   }

   static int boardSlot(int var0) {
      return 8 + Math.clamp(var0, 0, 4);
   }

   @Override
   public void run() {
      try {
         this.tick();
      } catch (Throwable var4) {
         this.plugin.getLogger().log(Level.SEVERE, Lang.text("poker.round.log.exception", this.machine.name), var4);

         try {
            this.abort();
         } catch (Throwable var3) {
            this.done = true;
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
                  this.phase = 1;
                  this.advance();
               }
               break;
            case 1:
               if (this.onlineAlive() == 0) {
                  this.plugin.getLogger().warning(Lang.text("poker.round.log.all_offline", this.machine.name));
                  this.abort();
                  return;
               }

               if (this.current != null && this.current.online() == null) {
                  this.plugin.machines().setLabel(this.machine, Lang.text("poker.round.label.disconnected", this.current.name));
                  this.foldSeat(this.current, true);
               } else if (this.frame > this.turnDeadline && this.current != null) {
                  Player var1 = this.current.online();
                  if (var1 != null) {
                     tell(this.plugin, var1, Lang.text("poker.message.timeout"));
                  }

                  this.foldSeat(this.current, true);
               }
               break;
            case 2:
               if (this.frame >= this.showdownAt) {
                  this.startShowdown();
               }
               break;
            case 3:
               if (this.frame >= this.revealDone) {
                  this.resolve();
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

         for (PokerRound.Flight var2 : this.flights) {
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

   private void advance() {
      PokerRound.Seat var1;
      do {
         this.turnIdx++;
         if (this.turnIdx >= this.seats.size()) {
            this.endBidding();
            return;
         }

         var1 = this.seats.get(this.turnIdx);
      } while (var1.folded);

      if (this.aliveCount() <= 1) {
         this.endBidding();
      } else {
         this.openTurnFor(var1);
      }
   }

   private void openTurnFor(PokerRound.Seat var1) {
      this.current = var1;
      this.turnDeadline = this.frame + 600;
      this.plugin.machines().setLabel(this.machine, Lang.text("poker.round.label.waiting", var1.name));
      this.play(Sound.BLOCK_NOTE_BLOCK_PLING, 0.4F, 1.4F);
      Player var2 = var1.online();
      if (var2 == null) {
         this.foldSeat(var1, true);
      } else {
         Sched.player(this.plugin, var2, () -> openTurn(this.plugin, var2, this, var1));

         for (PokerRound.Seat var4 : this.seats) {
            if (var4 != var1 && !var4.folded) {
               Player var5 = var4.online();
               if (var5 != null) {
                  tell(this.plugin, var5, Lang.text("poker.round.waiting", var1.name));
               }
            }
         }
      }
   }

   public void call(UUID var1) {
      PokerRound.Seat var2 = this.acting(var1);
      if (var2 != null) {
         Player var3 = var2.online();
         if (var3 == null) {
            this.foldSeat(var2, true);
         } else if (this.plugin.eco().has(var3, this.ante) && this.plugin.eco().take(var3, this.ante)) {
            var2.paid = var2.paid + this.ante;
            var2.acted = true;
            this.closeTurnGui(var2);
            tell(this.plugin, var3, Lang.text("poker.round.called", this.ante, this.pot()));
            this.play(Sound.ENTITY_PLAYER_LEVELUP, 0.4F, 1.6F);
            this.advance();
         } else {
            tell(this.plugin, var3, Lang.text("poker.round.cannot_call"));
            this.foldSeat(var2, true);
         }
      }
   }

   public void fold(UUID var1) {
      PokerRound.Seat var2 = this.acting(var1);
      if (var2 != null) {
         this.foldSeat(var2, false);
      }
   }

   private void foldSeat(PokerRound.Seat var1, boolean var2) {
      if (var1 != null && !var1.folded) {
         boolean var3 = this.current == var1;
         var1.folded = true;
         var1.acted = true;
         this.closeTurnGui(var1);
         Player var4 = var1.online();
         Sched.player(this.plugin, var4, () -> this.plugin.msg().send(var4, Lang.text("poker.round.folded", var1.paid)));
         if (var3) {
            this.current = null;
            this.advance();
         }
      }
   }

   private PokerRound.Seat acting(UUID var1) {
      if (this.phase == 1 && this.current != null && !this.settled) {
         return this.current.id.equals(var1) ? this.current : null;
      } else {
         return null;
      }
   }

   private int aliveCount() {
      int var1 = 0;

      for (PokerRound.Seat var3 : this.seats) {
         if (!var3.folded) {
            var1++;
         }
      }

      return var1;
   }

   private int onlineAlive() {
      int var1 = 0;

      for (PokerRound.Seat var3 : this.seats) {
         if (!var3.folded && var3.online() != null) {
            var1++;
         }
      }

      return var1;
   }

   private List<PokerRound.Seat> alive() {
      ArrayList<Seat> var1 = new ArrayList<>(this.seats.size());

      for (PokerRound.Seat var3 : this.seats) {
         if (!var3.folded) {
            var1.add(var3);
         }
      }

      return var1;
   }

   private long pot() {
      long var1 = 0L;

      for (PokerRound.Seat var4 : this.seats) {
         var1 += var4.paid;
      }

      return var1;
   }

   private void endBidding() {
      this.current = null;
      if (!this.settled) {
         if (this.aliveCount() <= 1) {
            this.phase = 3;
            this.plugin.machines().setLabel(this.machine, Lang.text("poker.round.label.collecting"));
            this.startShowdown();
         } else {
            this.phase = 2;
            this.plugin.machines().setLabel(this.machine, Lang.text("poker.round.label.turn_river"));
            this.flights.add(new PokerRound.Flight(this.frame + 2, boardSlot(3), this.board[3], PokerLayout.boardCard(3)));
            this.flights.add(new PokerRound.Flight(this.frame + 2 + 5, boardSlot(4), this.board[4], PokerLayout.boardCard(4)));
            this.boardCount = 5;
            this.showdownAt = this.frame + 2 + 5 + 4 + 12;
            this.play(Sound.ENTITY_PLAYER_LEVELUP, 0.5F, 1.5F);
         }
      }
   }

   private void startShowdown() {
      this.phase = 3;
      this.plugin.machines().setLabel(this.machine, Lang.text("poker.round.label.showdown"));

      for (PokerRound.Seat var2 : this.alive()) {
         for (int var3 = 0; var3 < 2; var3++) {
            double[] var4 = PokerLayout.seatCard(var2.index, var3);
            this.plugin.machines().setPokerCard(this.machine, seatSlot(var2.index, var3), var2.hole[var3], var4[0], var4[1], var4[2], 1.0F);
         }
      }

      this.play(Sound.ITEM_BOOK_PAGE_TURN, 0.7F, 1.0F);
      this.revealDone = this.frame + 12;
   }

   private void resolve() {
      if (!this.settled) {
         this.settled = true;
         List<PokerRound.Seat> var1 = this.alive();
         int[] var2 = new int[7];

         for (PokerRound.Seat var4 : var1) {
            var2[0] = var4.hole[0];
            var2[1] = var4.hole[1];

            System.arraycopy(this.board, 0, var2, 2, 5);

            var4.score = PokerTable.score(var2, 7);
         }

         long var15 = this.pot();
         int var16 = -1;

         for (PokerRound.Seat var7 : var1) {
            if (var7.score > var16) {
               var16 = var7.score;
            }
         }

         ArrayList<PokerRound.Seat> var17 = new ArrayList<>(var1.size());

         for (PokerRound.Seat var8 : var1) {
            if (var8.score == var16) {
               var17.add(var8);
            }
         }

         if (var17.isEmpty() && !this.seats.isEmpty()) {
            var17.add(this.seats.getFirst());
         }

         long[] var19 = PokerTable.multiPayout(var15, Math.max(1, var17.size()));
         long var20 = 0L;

         for (long var13 : var19) {
            var20 += var13;
         }

         for (int var21 = 0; var21 < var17.size(); var21++) {
            PokerRound.Seat var24 = var17.get(var21);
            var24.pay = var19[var21];
            this.plugin.eco().give(Bukkit.getOfflinePlayer(var24.id), var19[var21]);
         }

         this.phase = 4;
         this.resultUntil = this.frame + 80;
         this.machine.spins++;
         this.machine.moneyIn += var15;
         this.machine.moneyOut += var20;

         for (PokerRound.Seat var25 : this.seats) {
            this.plugin.rank().add(this.machine, var25.id, var25.name, var25.paid);
            var25.gain = this.plugin.book(this.machine, var25.id, var25.name, var25.paid, var25.pay, this.note(var25, var17));
         }

         this.plugin.requestSave();
         String var23 = var17.isEmpty() ? Lang.text("poker.round.label.no_winner") : var17.getFirst().name;
         this.plugin.machines().setLabel(this.machine, Lang.text("poker.round.label.winner", var23, var20));
         this.announce(var17, var15, var20);
      }
   }

   private String note(PokerRound.Seat var1, List<PokerRound.Seat> var2) {
      if (var1.folded) {
         return Lang.text("poker.round.note.fold");
      }

      String var3 = PokerTable.categoryName(var1.score);
      if (var2.contains(var1)) {
         return var2.size() > 1 ? Lang.text("poker.round.note.split", var3) : Lang.text("poker.round.note.win", var3);
      }

      return Lang.text("poker.round.note.loss", var3, var2.getFirst().name);
   }

   private void announce(List<PokerRound.Seat> var1, long var2, long var4) {
      for (PokerRound.Seat var8 : this.seats) {
         Player var9 = var8.online();
         if (var9 != null) {
            Sched.player(
               this.plugin,
               var9,
               () -> {
                  boolean var8x = var1.contains(var8);
                  String var9x = var8.folded ? Lang.text("poker.result.fold") : PokerTable.categoryName(var8.score);
                  if (var8.folded) {
                     this.plugin.msg().send(var9, Lang.text("poker.round.summary.fold", var8.paid, var2, var4));
                  } else if (var8x) {
                     this.plugin.msg().send(var9, Lang.text("poker.round.summary.win", var9x, var8.pay, var2, var4));
                  } else {
                     this.plugin.msg().send(var9, Lang.text("poker.round.summary.loss", var9x, var2, var4));
                  }

                  this.showResult(
                     var9,
                     var8x ? Lang.text("poker.round.title.won", var8.pay) : "&8&l" + var9x,
                     Msg.c(Lang.text("poker.round.title.pot", var2, var4, var1.size() > 1 ? Lang.text("poker.round.title.split_suffix", var1.size()) : "", var8.gain > 0L ? Lang.text("poker.points_suffix", var8.gain) : ""))
                  );
                  this.closeGuiFor(var9);
               }
            );
         }
      }

      if (!var1.isEmpty()) {
         PokerRound.Seat var11 = var1.getFirst();
         if (!var11.folded && PokerTable.category(var11.score) >= 6) {
            Sched.broadcast(
               this.plugin,
               Msg.c(
                  Lang.text("poker.round.broadcast", var11.name, this.machine.name, PokerTable.categoryName(var11.score), var4)
               )
            );
         }

         for (PokerRound.Seat var13 : this.seats) {
            Player var10 = var13.online();
            if (var10 != null) {
               tell(this.plugin, var10, Lang.text("poker.round.winner_pot", var1.getFirst().name, var2));
            }
         }
      }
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

   public Machine machine() {
      return this.machine;
   }

   public int ante() {
      return this.ante;
   }

   public int[] boardCards() {
      return this.board;
   }

   public int boardCount() {
      return this.boardCount;
   }

   public List<PokerRound.Seat> seats() {
      return this.seats;
   }

   public boolean has(UUID var1) {
      for (PokerRound.Seat var3 : this.seats) {
         if (var3.id.equals(var1)) {
            return true;
         }
      }

      return false;
   }

   public PokerRound.Seat seatOf(UUID var1) {
      for (PokerRound.Seat var3 : this.seats) {
         if (var3.id.equals(var1)) {
            return var3;
         }
      }

      return null;
   }

   public boolean canAct(UUID var1) {
      return this.acting(var1) != null;
   }

   public boolean dealt() {
      return this.frame >= this.dealDone;
   }

   public boolean over() {
      return this.phase == 4 || this.done;
   }

   public int scoreOf(PokerRound.Seat var1) {
      int[] var2 = new int[2 + this.boardCount];
      var2[0] = var1.hole[0];
      var2[1] = var1.hole[1];
      int var3 = 2;

      for (int var4 = 0; var4 < this.boardCount; var4++) {
         var2[2 + var4] = this.board[var4];
         var3++;
      }

      return PokerTable.score(var2, var3);
   }

   public long potNow() {
      return this.pot();
   }

   @Override
   public UUID playerId() {
      return this.seats.isEmpty() ? null : this.seats.getFirst().id;
   }

   public static void openTurn(MineVegasCasinoPlugin var0, Player var1, PokerRound var2, PokerRound.Seat var3) {
      PokerRound.Holder var4 = new PokerRound.Holder(var2, var3.id);
      Inventory var5 = Bukkit.createInventory(var4, 27, Msg.c(Lang.text("poker.gui.hand_title", var2.machine().name)));
      var4.bind(var5);
      ItemStack var6 = WheelGui.item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());

      for (int var7 = 0; var7 < 27; var7++) {
         var5.setItem(var7, var6);
      }

      long var19 = var2.potNow();
      long var9 = var19 + var2.ante();
      ArrayList<String> var11 = new ArrayList<>();
      var11.add(Lang.text("poker.gui.hole_cards", BlackjackTable.handName(var3.hole, 2)));
      var11.add(Lang.text("poker.gui.current_hand", PokerTable.categoryName(var2.scoreOf(var3))));
      var11.add("");
      var11.add(Lang.text("poker.gui.board", boardLine(var2)));
      var11.add("");
      var11.add(Lang.text("poker.round.gui.pot", var19));
      var11.add(Lang.text("poker.round.gui.pot_after_call", var9));
      var11.add(Lang.text("poker.round.gui.winner_pays", (long)Math.floor(var9 * 0.8)));
      var5.setItem(4, WheelGui.item(Material.PAPER, Lang.text("poker.gui.hand_heading"), var11));
      boolean var12 = var0.eco().has(var1, var2.ante());
      boolean var13 = var2.canAct(var3.id);
      ArrayList<String> var14 = new ArrayList<>();
      var14.add(Lang.text("poker.round.gui.call_cost", var2.ante()));
      var14.add(Lang.text("poker.round.gui.already_paid", var3.paid));
      var14.add("");
      if (!var13) {
         var14.add(Lang.text("poker.round.gui.not_your_turn"));
      } else {
         var14.add(var12 ? Lang.text("poker.round.gui.total_after_call", var3.paid + var2.ante()) : Lang.text("poker.gui.cannot_afford"));
      }

      var5.setItem(11, WheelGui.item(var13 && var12 ? Material.LIME_CONCRETE : Material.GRAY_CONCRETE, var13 && var12 ? Lang.text("poker.round.gui.call") : Lang.text("poker.round.gui.call_disabled"), var14));
      var5.setItem(
         13,
         WheelGui.item(
            var13 ? Material.RED_CONCRETE : Material.GRAY_CONCRETE, var13 ? Lang.text("poker.gui.fold") : Lang.text("poker.round.gui.fold_disabled"), List.of(Lang.text("poker.gui.fold_hint"), Lang.text("poker.round.gui.fold_loss", var3.paid))
         )
      );
      ArrayList<String> var15 = new ArrayList<>();

      for (PokerRound.Seat var17 : var2.seats()) {
         String var18 = var17.folded ? Lang.text("poker.round.gui.folded") : (var17 == var3 ? Lang.text("poker.round.gui.you") : Lang.text("poker.round.gui.in_hand"));
         var15.add(var17.paid() > 0 ? Lang.text("poker.round.gui.seat_status_paid", var17.index() + 1, var17.name(), var18, var17.paid()) : Lang.text("poker.round.gui.seat_status", var17.index() + 1, var17.name(), var18));
      }

      var5.setItem(15, WheelGui.item(Material.PLAYER_HEAD, Lang.text("poker.round.gui.table_heading"), var15));
      var5.setItem(8, WheelGui.item(Material.BARRIER, Lang.text("poker.gui.hide"), List.of(Lang.text("poker.gui.reopen"), Lang.text("poker.gui.auto_fold"))));
      var5.setItem(26, WheelGui.item(Material.CLOCK, Lang.text("poker.gui.time_limit"), List.of(Lang.text("poker.round.gui.action_hint"), Lang.text("poker.gui.timeout_hint"))));
      var1.openInventory(var5);
   }

   static String boardLine(PokerRound var0) {
      StringBuilder var1 = new StringBuilder();
      int var2 = var0.boardCount();

      for (int var3 = 0; var3 < 5; var3++) {
         if (var3 > 0) {
            var1.append(" &8");
         }

         var1.append(var3 < var2 ? BlackjackTable.cardName(var0.boardCards()[var3]) : "&8■");
      }

      return var1.toString();
   }

   public static void click(MineVegasCasinoPlugin var0, Player var1, InventoryClickEvent var2, Inventory var3, PokerRound.Holder var4) {
      var2.setCancelled(true);
      if (var2.getClickedInventory() == var3) {
         PokerRound var5 = var4.round;
         int var6 = var2.getRawSlot();
         if (!var5.has(var1.getUniqueId())) {
            var0.msg().send(var1, Lang.text("poker.round.not_in_hand"));
            var1.closeInventory();
         } else if (var6 == 8) {
            var1.closeInventory();
         } else if (var6 == 11) {
            if (!var5.canAct(var1.getUniqueId())) {
               var1.playSound(var1.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6F, 0.8F);
            } else {
               var1.closeInventory();
               var5.call(var1.getUniqueId());
            }
         } else {
            if (var6 == 13) {
               if (!var5.canAct(var1.getUniqueId())) {
                  var1.playSound(var1.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6F, 0.8F);
                  return;
               }

               var1.closeInventory();
               var5.fold(var1.getUniqueId());
            }
         }
      }
   }

   private void closeTurnGui(PokerRound.Seat var1) {
      Player var2 = var1.online();
      if (var2 != null) {
         this.closeGuiAsync(var2);
      }
   }

   private void closeGuiFor(Player var1) {
      if (var1.getOpenInventory().getTopInventory().getHolder() instanceof PokerRound.Holder var2 && var2.round == this) {
         var1.closeInventory();
      }
   }

   static void tell(MineVegasCasinoPlugin var0, Player var1, String var2) {
      Sched.player(var0, var1, () -> var0.msg().send(var1, var2));
   }

   private void closeGuiAsync(Player var1) {
      Sched.player(this.plugin, var1, () -> this.closeGuiFor(var1));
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
                     Times.times(Duration.ofMillis(150L), Duration.ofMillis(2400L), Duration.ofMillis(400L))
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
   public void abort() {
      if (!this.done) {
         this.done = true;
         Sched.cancel(this.handle);
         this.plugin.machines().clearPoker(this.machine);
         this.machine.busy = false;
         this.plugin.untrack(this);
         this.plugin.machines().setLabel(this.machine, this.plugin.cfg().labelFor(Machine.Kind.POKER));
         if (!this.settled) {
            for (PokerRound.Seat var2 : this.seats) {
               if (var2.paid > 0) {
                  boolean var3 = this.plugin.eco().give(Bukkit.getOfflinePlayer(var2.id), var2.paid);
                  this.plugin
                     .getLogger()
                     .warning(var3 ? Lang.text("poker.round.log.refund", var2.name, this.machine.name, var2.paid) : Lang.text("poker.round.log.refund_failed", var2.name, this.machine.name, var2.paid));
                  Player var4 = var2.online();
                  if (var4 != null) {
                     boolean var5 = var3;
                     Sched.player(this.plugin, var4, () -> {
                        this.plugin.msg().send(var4, var5 ? Lang.text("poker.message.maintenance_refunded", var2.paid) : Lang.text("poker.message.maintenance_refund_failed"));
                        this.closeGuiFor(var4);
                     });
                  }
               }
            }
         }
      }
   }

   private record Flight(int start, int slot, int card, double[] to) {}

   public static final class Holder implements InventoryHolder {
      public final PokerRound round;
      public final UUID owner;
      private Inventory inv;

      Holder(PokerRound var1, UUID var2) {
         this.round = var1;
         this.owner = var2;
      }

      void bind(Inventory var1) {
         this.inv = var1;
      }

      @Override
      public @org.jetbrains.annotations.NotNull Inventory getInventory() {
         return java.util.Objects.requireNonNull(this.inv, "Inventory must be bound before use");
      }
   }

   public static final class Seat {
      final int index;
      final UUID id;
      final String name;
      final int[] hole = new int[2];
      int paid;
      boolean folded;
      boolean acted;
      int score = -1;
      long pay;
      long gain;

      Seat(int var1, Player var2) {
         this.index = var1;
         this.id = var2.getUniqueId();
         this.name = var2.getName();
      }

      public UUID id() {
         return this.id;
      }

      public String name() {
         return this.name;
      }

      public int index() {
         return this.index;
      }

      public int paid() {
         return this.paid;
      }

      public boolean folded() {
         return this.folded;
      }

      Player online() {
         return Bukkit.getPlayer(this.id);
      }
   }

   public record Sit(Player player, int seat) {
   }
}
