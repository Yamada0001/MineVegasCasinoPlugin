package com.minevegascasino.plugin.games.plinko;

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

public final class PlinkoGui {
   private PlinkoGui() {
   }

   public static void open(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      if (!var0.machines().isCurrent(var2)) { var1.closeInventory(); return; }
      SlotConfig var3 = var0.cfg();
      PlinkoGui.Holder var4 = new PlinkoGui.Holder(var2);
      Inventory var5 = Bukkit.createInventory(var4, 27, Msg.component(Lang.text("game.plinko.title", var2.name)));
      var4.bind(var5);
      WheelGui.fillDark(var5);
      int var6 = var0.betOf(var1);
      var5.setItem(
         0, WheelGui.item(Material.BOOK, Lang.text("game.common.how-to"), List.of(Lang.text("game.plinko.how-drop"), Lang.text("game.plinko.how-pegs"), Lang.text("game.plinko.how-pay"), "", Lang.text("game.plinko.how-pocket-card")))
      );
      var5.setItem(
         4,
         WheelGui.item(
            Material.SUNFLOWER,
            Lang.text("game.plinko.name"),
            List.of(
               Lang.text("game.common.balance", WheelGui.fmt(var0.eco().balance(var1))),
               Lang.text("game.common.current-bet", var6),
               Lang.text("game.common.bet-hint"),
               "",
               Lang.text("game.plinko.stats", var2.totals().spins(), WheelGui.fmt(var2.totals().moneyIn()), WheelGui.fmt(var2.totals().moneyOut())),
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

      ArrayList<String> var13 = new ArrayList<>();
      var13.add(Lang.text("game.plinko.pockets-info"));

      for (int var14 = 0; var14 < 9; var14++) {
         double var15 = PlinkoTable.probability(var14);
         var13.add(
            Lang.text("game.plinko.pocket-row", var14 + 1, Payouts.odds(PlinkoTable.multiplier(var14), var2, var1.getUniqueId()), String.format("%.2f%%", var15 * 100.0), var6, Payouts.preview(PlinkoTable.payout(var6, var14), var2, var1.getUniqueId()))
         );
      }

      var5.setItem(18, WheelGui.item(Material.PAPER, Lang.text("game.plinko.pockets"), var13));
      var5.setItem(22, WheelGui.currencyItem(var3.currencyIcon, Lang.text("game.plinko.drop"), List.of(Lang.text("game.common.bet-amount", var6), "", Lang.text("game.plinko.drop-info"))));
      com.minevegascasino.plugin.machine.Payouts.decorate(var5, var2, var1.getUniqueId());
      var1.openInventory(var5);
   }

   public static final class Holder implements InventoryHolder, MachineView {
      private final MachineRef ref;

      @Override
      public MachineRef machineRef() { return this.ref; }
      public final Machine machine;
      private Inventory inv;

      Holder(Machine var1) {
         this.machine = var1;
         this.ref = MachineRef.capture(var1);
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
