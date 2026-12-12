package com.minevegascasino.plugin.games.blackjack;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.data.RankGui;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.machine.MachineView;
import com.minevegascasino.plugin.machine.Payouts;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

public final class BlackjackGui {
   private BlackjackGui() {
   }

   public static void open(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      if (!var0.machines().isCurrent(var2)) { var1.closeInventory(); return; }
      SlotConfig var3 = var0.cfg();
      BlackjackGui.Holder var4 = new BlackjackGui.Holder(var2, null);
      Inventory var5 = Bukkit.createInventory(var4, 27, Msg.component(Lang.text("game.blackjack.title", var2.name)));
      var4.bind(var5);
      WheelGui.fillDark(var5);
      int var6 = var0.betOf(var1);
      var5.setItem(
         0,
         WheelGui.item(
            Material.BOOK,
            Lang.text("game.common.how-to"),
            List.of(
               Lang.text("game.blackjack.how-bet"),
               Lang.text("game.blackjack.how-win"),
               Lang.text("game.blackjack.how-dealer"),
               "",
               Lang.text("game.blackjack.how-pay", Payouts.odds(1.45, var2, var1.getUniqueId())),
               Lang.text("game.blackjack.how-blackjack", Payouts.odds(2.0, var2, var1.getUniqueId())),
               Lang.text("game.blackjack.how-push")
            )
         )
      );
      var5.setItem(
         4,
         WheelGui.item(
            Material.SUNFLOWER,
            Lang.text("game.blackjack.name"),
            List.of(
               Lang.text("game.common.balance", WheelGui.fmt(var0.eco().balance(var1))),
               Lang.text("game.common.current-bet", var6),
               Lang.text("game.common.bet-hint"),
               "",
               Lang.text("game.blackjack.stats", var2.totals().spins(), WheelGui.fmt(var2.totals().moneyIn()), WheelGui.fmt(var2.totals().moneyOut())),
               Lang.text("game.common.observed-rtp", String.format("%.1f%%", var2.actualRtp() * 100.0))
            )
         )
      );
      var5.setItem(8, WheelGui.item(Material.BARRIER, Lang.text("game.common.close"), List.of()));
      RankGui.addEntry(var0, var5, var2);
      List<Integer> var7 = var3.tiers;
      int var8 = WheelGui.betStart(var7.size());

      for (int var9 = 0; var9 < var7.size() && var9 < 9; var9++) {
         int var10 = var7.get(var9);
         boolean var11 = var10 == var6;
         var5.setItem(var8 + var9, WheelGui.betButton(var3.betIcon(var10), var11, var10, null));
      }

      var5.setItem(22, WheelGui.currencyItem(var3.dealIcon, Lang.text("game.blackjack.deal"), List.of(Lang.text("game.blackjack.deal-bet", var6), "", Lang.text("game.blackjack.deal-rule"))));
      var5.setItem(26, WheelGui.item(Material.PAPER, Lang.text("game.blackjack.table-cards"), List.of(Lang.text("game.blackjack.table-info"))));
      com.minevegascasino.plugin.machine.Payouts.decorate(var5, var4.machine, var1.getUniqueId());
      var1.openInventory(var5);
   }

   public static void openTurn(MineVegasCasinoPlugin var0, Player var1, BlackjackTask var2) {
      if (!var2.active()) { var1.closeInventory(); return; }
      BlackjackGui.Holder var3 = new BlackjackGui.Holder(var2.machine(), var2);
      Inventory var4 = Bukkit.createInventory(var3, 27, Msg.component(Lang.text("game.blackjack.turn-title", var2.machine().name)));
      var3.bind(var4);
      WheelGui.fillDark(var4);
      var4.setItem(0, WheelGui.item(Material.BOOK, Lang.text("game.common.how-to"), List.of(Lang.text("game.blackjack.how-bet"), Lang.text("game.blackjack.how-win"), Lang.text("game.blackjack.how-dealer"), Lang.text("game.blackjack.how-push"))));
      ArrayList<String> var5 = new ArrayList<>();
      var5.add(Lang.text("game.blackjack.hand-cards", BlackjackTable.handName(var2.playerCards(), var2.playerCount())));
      var5.add(Lang.text("game.blackjack.hand-total", BlackjackTable.totalName(var2.playerCards(), var2.playerCount())));
      var5.add("");
      var5.add(Lang.text("game.blackjack.dealer-up-card", BlackjackTable.cardName(var2.dealerUpCard())));
      var5.add(Lang.text("game.blackjack.hand-bet", var2.bet()));
      var4.setItem(4, WheelGui.item(Material.SUNFLOWER, Lang.text("game.blackjack.name") + " &7· " + Lang.text("game.blackjack.your-hand"), var5));
      var4.setItem(11, WheelGui.item(Material.LIME_CONCRETE, Lang.text("game.blackjack.hit"), List.of(Lang.text("game.blackjack.hit-info"), Lang.text("game.blackjack.hit-warning"))));
      var4.setItem(13, WheelGui.item(Material.RED_CONCRETE, Lang.text("game.blackjack.stand"), List.of(Lang.text("game.blackjack.stand-info"))));
      boolean var6 = var2.canDouble();
      ArrayList<String> var7 = new ArrayList<>();
      if (var6) {
         var7.add(Lang.text("game.blackjack.double-bet", var2.bet() * 2));
         var7.add(Lang.text("game.blackjack.double-info"));
         var7.add("");
         var7.add(Lang.text("game.blackjack.double-funds"));
      } else {
         var7.add(Lang.text("game.blackjack.double-first-two"));
      }

      var4.setItem(15, WheelGui.item(var6 ? Material.GOLD_BLOCK : Material.GRAY_CONCRETE, var6 ? Lang.text("game.blackjack.double") : Lang.text("game.blackjack.double-disabled"), var7));
      var4.setItem(8, WheelGui.item(Material.BARRIER, Lang.text("game.blackjack.hide-hand"), List.of(Lang.text("game.blackjack.hide-reopen"), Lang.text("game.blackjack.hide-timeout"))));
      var4.setItem(26, WheelGui.item(Material.CLOCK, Lang.text("game.blackjack.time-left", var2.secondsLeft()), List.of(Lang.text("game.blackjack.time-click"))));
      com.minevegascasino.plugin.machine.Payouts.decorate(var4, var3.machine, var1.getUniqueId());
      var1.openInventory(var4);
   }

   static String fmt(double var0) {
      return Math.abs(var0 - Math.rint(var0)) < 0.005 ? String.valueOf((long)Math.rint(var0)) : String.format("%.2f", var0);
   }

   public static final class Holder implements InventoryHolder, MachineView {
      private final MachineRef ref;

      @Override
      public MachineRef machineRef() { return this.ref; }
      public final Machine machine;
      public final BlackjackTask task;
      private Inventory inv;

      Holder(Machine var1, BlackjackTask var2) {
         this.machine = var1;
         this.ref = MachineRef.capture(var1);
         this.task = var2;
      }

      void bind(Inventory var1) {
         this.inv = Objects.requireNonNull(var1, "inventory");
      }

      @Override
      public @NotNull Inventory getInventory() {
         return Objects.requireNonNull(this.inv, "inventory has not been bound");
      }
   }
}
