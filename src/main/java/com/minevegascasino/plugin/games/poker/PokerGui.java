package com.minevegascasino.plugin.games.poker;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.data.RankGui;
import com.minevegascasino.plugin.economy.Points;
import com.minevegascasino.plugin.games.blackjack.BlackjackTable;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.machine.MachineView;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

public final class PokerGui {
   private PokerGui() {
   }

   public static void open(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      if (!var0.machines().isCurrent(var2)) { var1.closeInventory(); return; }
      SlotConfig var3 = var0.cfg();
      PokerGui.Holder var4 = new PokerGui.Holder(var2, null);
      Inventory var5 = Bukkit.createInventory(var4, 27, Msg.component(Lang.text("poker.solo.menu_title", var2.name)));
      var4.bind(var5);
      WheelGui.fillDark(var5);
      int var6 = var0.betOf(var1);
      var5.setItem(
         0,
         WheelGui.item(
            Material.BOOK,
            Lang.text("game.common.how-to"),
            List.of(Lang.text("poker.solo.rules.cards"), Lang.text("poker.solo.rules.decision"), Lang.text("poker.solo.rules.stake"), "", Lang.text("poker.solo.rules.best_hand"), Lang.text("poker.solo.rules.qualify"))
         )
      );
      var5.setItem(
         4,
         WheelGui.item(
            Material.SUNFLOWER,
            Lang.text("poker.solo.heading"),
            List.of(
               Lang.text("poker.solo.balance", WheelGui.fmt(var0.eco().balance(var1))),
               Lang.text("poker.solo.points", Points.fmt(var0.points() == null ? 0L : var0.points().get(var1.getUniqueId()))),
               Lang.text("poker.solo.ante", var6),
               Lang.text("game.common.bet-hint"),
               Lang.text("poker.solo.total_after_raise", var6 * 3L),
               "",
               Lang.text("poker.solo.machine_totals", var2.totals().spins(), WheelGui.fmt(var2.totals().moneyIn()), WheelGui.fmt(var2.totals().moneyOut())),
               Lang.text("poker.solo.actual_rtp", String.format("%.1f%%", var2.actualRtp() * 100.0))
            )
         )
      );
      var5.setItem(8, WheelGui.item(Material.BARRIER, Lang.text("poker.gui.close"), List.of()));
      RankGui.addEntry(var0, var5, var2);
      List<Integer> var7 = var3.tiers;
      int var8 = WheelGui.betStart(var7.size());

      for (int var9 = 0; var9 < var7.size() && var9 < 9; var9++) {
         int var10 = var7.get(var9);
         boolean var11 = var10 == var6;
         var5.setItem(var8 + var9, WheelGui.betButton(var3.betIcon(var10), var11, var10, null));
      }

      var5.setItem(22, WheelGui.currencyItem(var3.dealIcon, Lang.text("poker.solo.deal"), List.of(Lang.text("poker.solo.pay_ante", var6), "", Lang.text("poker.solo.decide_after_deal"))));
      var5.setItem(26, WheelGui.item(Material.PAPER, Lang.text("poker.gui.pay_table"), payTableLore(var6, var2, var1.getUniqueId())));
      com.minevegascasino.plugin.machine.Payouts.decorate(var5, var4.machine, var1.getUniqueId());
      var1.openInventory(var5);
   }

   static List<String> payTableLore(int var0) {
      ArrayList<String> var1 = new ArrayList<>();
      var1.add(Lang.text("poker.pay_table.win"));
      var1.add(Lang.text("poker.pay_table.not_qualified"));
      var1.add(Lang.text("poker.pay_table.push"));
      var1.add("");
      var1.add(Lang.text("poker.pay_table.bonus_heading"));

      for (int var2 = 9; var2 >= 4; var2--) {
         int var3 = PokerTable.antePaysByCategory(var2);
         if (var3 > 0) {
            var1.add(Lang.text("poker.pay_table.bonus_line", PokerTable.categoryNameByIndex(var2), var3));
         }
      }

      var1.add(Lang.text("poker.pay_table.no_bonus"));
      var1.add("");
      var1.add(Lang.text("poker.pay_table.example", var0, (long) var0 * PokerTable.antePaysByCategory(9)));
      return var1;
   }

   static List<String> payTableLore(int ante, Machine machine, java.util.UUID player) {
      var lore = new ArrayList<>(payTableLore(ante));
      lore.add(Lang.text("admin.factor.poker-rule"));
      for (int category = 9; category >= 0; category--) {
         long base = PokerTable.payout(ante, 1, category << 20);
         lore.add(Lang.text("poker.betting.solo-payout", PokerTable.categoryNameByIndex(category),
            com.minevegascasino.plugin.machine.Payouts.preview(base, machine, player)));
      }
      return lore;
   }

   public static void openTurn(MineVegasCasinoPlugin var0, Player var1, PokerTask var2) {
      if (!var2.active()) { var1.closeInventory(); return; }
      PokerGui.Holder var3 = new PokerGui.Holder(var2.machine(), var2);
      Inventory var4 = Bukkit.createInventory(var3, 27, Msg.component(Lang.text("poker.gui.hand_title", var2.machine().name)));
      var3.bind(var4);
      WheelGui.fillDark(var4);
      var4.setItem(0, WheelGui.item(Material.BOOK, Lang.text("game.common.how-to"), List.of(Lang.text("poker.solo.rules.cards"), Lang.text("poker.solo.rules.decision"), Lang.text("poker.solo.rules.stake"), Lang.text("poker.solo.rules.best_hand"))));
      ArrayList<String> var5 = new ArrayList<>();
      var5.add(Lang.text("poker.gui.hole_cards", hand(var2.playerCards())));
      var5.add(Lang.text("poker.gui.current_hand", PokerTable.categoryName(var2.playerScore())));
      var5.add("");
      var5.add(Lang.text("poker.gui.board", board(var2)));
      var5.add("");
      var5.add(Lang.text("poker.solo.ante_paid", var2.ante()));
      var5.add(Lang.text("poker.solo.raise_cost", var2.callCost()));
      var4.setItem(4, WheelGui.item(Material.SUNFLOWER, Lang.text("poker.solo.heading") + " &7· " + Lang.text("poker.gui.hand_heading"), var5));
      boolean var6 = var2.canCall();
      boolean var7 = var0.eco().has(var1, var2.callCost());
      ArrayList<String> var8 = new ArrayList<>();
      var8.add(Lang.text("poker.solo.raise_reveal", var2.callCost()));
      var8.add(Lang.text("poker.solo.raise_profit", var2.ante() * 2));
      var8.add(Lang.text("poker.solo.raise_refund"));
      var8.add("");
      var8.add(var7 ? Lang.text("poker.solo.raise_total", var2.totalStake()) : Lang.text("poker.gui.cannot_afford"));
      var4.setItem(11, WheelGui.item(var6 && var7 ? Material.LIME_CONCRETE : Material.GRAY_CONCRETE, var6 && var7 ? Lang.text("poker.solo.raise") : Lang.text("poker.solo.raise_disabled"), var8));
      var4.setItem(13, WheelGui.item(Material.RED_CONCRETE, Lang.text("poker.gui.fold"), List.of(Lang.text("poker.gui.fold_hint"), Lang.text("poker.solo.fold_loss", var2.ante()))));
      var4.setItem(15, WheelGui.item(Material.BOOK, Lang.text("poker.gui.pay_table"), payTableLore(var2.ante())));
      var4.setItem(8, WheelGui.item(Material.BARRIER, Lang.text("poker.gui.hide"), List.of(Lang.text("poker.gui.reopen"), Lang.text("poker.gui.auto_fold"))));
      var4.setItem(26, WheelGui.item(Material.CLOCK, Lang.text("poker.gui.time_limit"), List.of(Lang.text("poker.solo.action_hint"), Lang.text("poker.gui.timeout_hint"))));
      com.minevegascasino.plugin.machine.Payouts.decorate(var4, var3.machine, var1.getUniqueId());
      var1.openInventory(var4);
   }

   static String hand(int[] var0) {
      return BlackjackTable.cardName(var0[0]) + " &7" + BlackjackTable.cardName(var0[1]);
   }

   static String board(PokerTask var0) {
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

   public static final class Holder implements InventoryHolder, MachineView {
      private final MachineRef ref;

      @Override
      public MachineRef machineRef() { return this.ref; }
      public final Machine machine;
      public final PokerTask task;
      private Inventory inv;

      Holder(Machine var1, PokerTask var2) {
         this.machine = var1;
         this.ref = MachineRef.capture(var1);
         this.task = var2;
      }

      void bind(Inventory var1) {
         this.inv = var1;
      }

      @Override
      public @org.jetbrains.annotations.NotNull Inventory getInventory() {
         return Objects.requireNonNull(this.inv, "Inventory has not been bound");
      }
   }
}
