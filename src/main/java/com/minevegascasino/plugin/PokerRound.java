package com.minevegascasino.plugin;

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
      ArrayList var7 = new ArrayList(var4.size());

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

               tell(var0, var8, "&c底注 &f" + var4 + " &c扣款失败，这桌取消了。");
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
      this.plugin.machines().setLabel(this.machine, "&6&l德州扑克 &e&l▶ 发牌中");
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
               "&6&l德州扑克 &7开局，底注 &f"
                  + this.ante
                  + " &7，同桌 &f"
                  + this.seats.size()
                  + " &7人，你坐 "
                  + (var9.index + 1)
                  + " 号位（"
                  + PokerLobby.seatName(var9.index)
                  + "）。"
            );
         }
      }

      this.handle = Sched.timerAt(this.plugin, this.machine.at(), this, 1L, 1L);
   }

   static int seatSlot(int var0, int var1) {
      return 0 + Math.max(0, Math.min(2, var0)) * 2 + Math.max(0, Math.min(1, var1));
   }

   static int boardSlot(int var0) {
      return 8 + Math.max(0, Math.min(4, var0));
   }

   @Override
   public void run() {
      try {
         this.tick();
      } catch (Throwable var4) {
         this.plugin.getLogger().log(Level.SEVERE, "[赌场] " + this.machine.name + " 多人扑克异常，按中断处理（退款并解锁）", var4);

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
                  this.plugin.getLogger().warning("[多人扑克] " + this.machine.name + " 全员离线，按中断退款");
                  this.abort();
                  return;
               }

               if (this.current != null && this.current.online() == null) {
                  this.plugin.machines().setLabel(this.machine, "&6&l德州扑克 &7&l▶ " + this.current.name + " 掉线");
                  this.foldSeat(this.current, true);
               } else if (this.frame > this.turnDeadline && this.current != null) {
                  Player var1 = this.current.online();
                  if (var1 != null) {
                     tell(this.plugin, var1, "&7超时没操作，自动弃牌。");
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
      this.plugin.machines().setLabel(this.machine, "&6&l德州扑克 &e&l▶ 等 " + var1.name);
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
                  tell(this.plugin, var5, "&7轮到 &f" + var1.name + " &7决定，等他一下。");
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
            tell(this.plugin, var3, "&a你跟注 &f" + this.ante + " &a金币，现在池里 &f" + this.pot() + " &a金币。");
            this.play(Sound.ENTITY_PLAYER_LEVELUP, 0.4F, 1.6F);
            this.advance();
         } else {
            tell(this.plugin, var3, "&c金币不够跟注，只能弃牌。");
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
         Sched.player(this.plugin, var4, () -> this.plugin.msg().send(var4, "&7你弃牌了，这局投进去的 &f" + var1.paid + " &7金币留在池里。"));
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
      ArrayList var1 = new ArrayList(this.seats.size());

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
            this.plugin.machines().setLabel(this.machine, "&6&l德州扑克 &e&l▶ 收池");
            this.startShowdown();
         } else {
            this.phase = 2;
            this.plugin.machines().setLabel(this.machine, "&6&l德州扑克 &e&l▶ 转牌 · 河牌");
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
      this.plugin.machines().setLabel(this.machine, "&6&l德州扑克 &e&l▶ 摊牌");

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

            for (int var5 = 0; var5 < 5; var5++) {
               var2[2 + var5] = this.board[var5];
            }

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
            var17.add(this.seats.get(0));
         }

         long[] var19 = PokerTable.multiPayout(var15, Math.max(1, var17.size()));
         long var20 = 0L;

         for (long var13 : var19) {
            var20 += var13;
         }

         for (int var21 = 0; var21 < var17.size(); var21++) {
            PokerRound.Seat var24 = (PokerRound.Seat)var17.get(var21);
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
         String var23 = var17.isEmpty() ? "无" : ((PokerRound.Seat)var17.get(0)).name;
         this.plugin.machines().setLabel(this.machine, "&6&l德州扑克 &e&l▶ " + var23 + " 赢 &f" + var20);
         this.announce(var17, var15, var20);
      }
   }

   private String note(PokerRound.Seat var1, List<PokerRound.Seat> var2) {
      if (var1.folded) {
         return "多人 弃牌";
      }

      String var3 = PokerTable.categoryName(var1.score);
      return var2.contains(var1) ? "多人 " + var3 + " 赢" + (var2.size() > 1 ? "（平分）" : "") : "多人 " + var3 + " 输给 " + ((PokerRound.Seat)var2.get(0)).name;
   }

   private void announce(List<PokerRound.Seat> var1, long var2, long var4) {
      String var6 = var1.isEmpty() ? "没人" : ((PokerRound.Seat)var1.get(0)).name;

      for (PokerRound.Seat var8 : this.seats) {
         Player var9 = var8.online();
         if (var9 != null) {
            Sched.player(
               this.plugin,
               var9,
               () -> {
                  boolean var8x = var1.contains(var8);
                  String var9x = var8.folded ? "弃牌" : PokerTable.categoryName(var8.score);
                  String var10x = var8.folded ? "&7你弃牌，投进去 &f" + var8.paid + " &7金币留在池里" : "&7你 &f" + var9x + "&7" + (var8x ? "，赢下 &f" + var8.pay : "，没赢");
                  this.plugin.msg().send(var9, var10x + " &8（池 " + var2 + " / 派出 " + var4 + "）");
                  this.showResult(
                     var9,
                     var8x ? "&6&l赢下 &f" + var8.pay : "&8&l" + var9x,
                     Msg.c(
                        "&7池 "
                           + var2
                           + " &8· &7派 "
                           + var4
                           + (var1.size() > 1 ? " &8· &7" + var1.size() + " 人平分" : "")
                           + (var8.gain > 0L ? " &8· &7+" + var8.gain + " 积分" : "")
                     )
                  );
                  this.closeGuiFor(var9);
               }
            );
         }
      }

      if (!var1.isEmpty()) {
         PokerRound.Seat var11 = (PokerRound.Seat)var1.get(0);
         if (!var11.folded && PokerTable.category(var11.score) >= 6) {
            Sched.broadcast(
               this.plugin,
               Msg.c(
                  "&8[&6&l扑克&8] &r&e"
                     + var11.name
                     + " &f在 &6"
                     + this.machine.name
                     + " &f用 &6"
                     + PokerTable.categoryName(var11.score)
                     + " &f赢下 &6"
                     + var4
                     + " &f金币！"
               )
            );
         }

         for (PokerRound.Seat var13 : this.seats) {
            Player var10 = var13.online();
            if (var10 != null) {
               tell(this.plugin, var10, "&8（" + var6 + " 赢，池 " + var2 + " 金币）");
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
      return this.seats.isEmpty() ? null : this.seats.get(0).id;
   }

   static void openTurn(MineVegasCasinoPlugin var0, Player var1, PokerRound var2, PokerRound.Seat var3) {
      PokerRound.Holder var4 = new PokerRound.Holder(var2, var3.id);
      Inventory var5 = Bukkit.createInventory(var4, 27, Msg.c("&8你的牌 · " + var2.machine().name));
      var4.bind(var5);
      ItemStack var6 = WheelGui.item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());

      for (int var7 = 0; var7 < 27; var7++) {
         var5.setItem(var7, var6);
      }

      long var19 = var2.potNow();
      long var9 = var19 + var2.ante();
      ArrayList var11 = new ArrayList();
      var11.add("&7你的底牌：" + BlackjackTable.handName(var3.hole, 2));
      var11.add("&7现在能成的牌型：&e" + PokerTable.categoryName(var2.scoreOf(var3)));
      var11.add("");
      var11.add("&7公共牌：" + boardLine(var2));
      var11.add("");
      var11.add("&7池子：&e" + var19 + " &7金币");
      var11.add("&7跟注后池子：&e" + var9 + " &7金币");
      var11.add("&7赢家能拿：&e" + (long)Math.floor(var9 * 0.8));
      var5.setItem(4, WheelGui.item(Material.PAPER, "&6&l你的牌", var11));
      boolean var12 = var0.eco().has(var1, var2.ante());
      boolean var13 = var2.canAct(var3.id);
      ArrayList var14 = new ArrayList();
      var14.add("&7再押 &e" + var2.ante() + " &7金币，继续比牌");
      var14.add("&7你这一把已投：&f" + var3.paid);
      var14.add("");
      if (!var13) {
         var14.add("&8还没轮到你");
      } else {
         var14.add(var12 ? "&7跟注后这一把总共投 &e" + (var3.paid + var2.ante()) : "&c金币不够，只能弃牌");
      }

      var5.setItem(11, WheelGui.item(var13 && var12 ? Material.LIME_CONCRETE : Material.GRAY_CONCRETE, var13 && var12 ? "&a&l跟注" : "&8跟注", var14));
      var5.setItem(
         13,
         WheelGui.item(
            var13 ? Material.RED_CONCRETE : Material.GRAY_CONCRETE, var13 ? "&c&l弃牌" : "&8弃牌", List.of("&7不要这把了", "&7已经投的 &e" + var3.paid + " &7金币留下，不退回")
         )
      );
      ArrayList var15 = new ArrayList();

      for (PokerRound.Seat var17 : var2.seats()) {
         String var18 = var17.folded ? "&8弃牌" : (var17 == var3 ? "&a你" : "&7在局");
         var15.add("&7" + (var17.index() + 1) + " 号位 &f" + var17.name() + " &8· " + var18 + (var17.paid() > 0 ? " &8· 已投 &7" + var17.paid() : ""));
      }

      var5.setItem(15, WheelGui.item(Material.PLAYER_HEAD, "&7桌上的情况", var15));
      var5.setItem(8, WheelGui.item(Material.BARRIER, "&7收起界面", List.of("&7牌还在桌上，右键桌子可以再打开", "&730 秒不操作会自动弃牌")));
      var5.setItem(26, WheelGui.item(Material.CLOCK, "&7限时 &f30 &7秒", List.of("&7点跟注 / 弃牌继续", "&8超时按弃牌处理")));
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

   static void click(MineVegasCasinoPlugin var0, Player var1, InventoryClickEvent var2, Inventory var3, PokerRound.Holder var4) {
      var2.setCancelled(true);
      if (var2.getClickedInventory() == var3) {
         PokerRound var5 = var4.round;
         int var6 = var2.getRawSlot();
         if (!var5.has(var1.getUniqueId())) {
            var0.msg().send(var1, "&e这一把没有你。");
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
      return var0 < 0.0 ? 0.0 : (var0 > 1.0 ? 1.0 : var0);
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
                     .warning("[多人扑克中断] " + var2.name + " @ " + this.machine.name + " 退还 " + var2.paid + " 金币 -> " + (var3 ? "已退" : "退还失败，需人工补发"));
                  Player var4 = var2.online();
                  if (var4 != null) {
                     boolean var5 = var3;
                     Sched.player(this.plugin, var4, () -> {
                        this.plugin.msg().send(var4, var5 ? "&e机器维护，这一局已取消，押注 &f" + var2.paid + " &e金币已退回。" : "&c机器维护，这一局已取消，但押注退回失败，请联系管理员。");
                        this.closeGuiFor(var4);
                     });
                  }
               }
            }
         }
      }
   }

   private static final class Flight {
      final int start;
      final int slot;
      final int card;
      final double[] to;

      Flight(int var1, int var2, int var3, double[] var4) {
         this.start = var1;
         this.slot = var2;
         this.card = var3;
         this.to = var4;
      }
   }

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
      public Inventory getInventory() {
         return this.inv;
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
