package com.minevegascasino.plugin.games.roulette;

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

public final class RouletteGui {
   private static final Material[] ICON = new Material[]{Material.RED_CONCRETE, Material.BLACK_CONCRETE, Material.LIME_CONCRETE};

   private RouletteGui() {
   }

   public static void open(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      if (!var0.machines().isCurrent(var2)) { var1.closeInventory(); return; }
      SlotConfig var3 = var0.cfg();
      RouletteGui.Holder var4 = new RouletteGui.Holder(var2);
      Inventory var5 = Bukkit.createInventory(var4, 27, Msg.component(Lang.text("game.roulette.title", var2.name)));
      var4.bind(var5);
      WheelGui.fillDark(var5);
      int var6 = var0.betOf(var1);
      int var7 = var0.colorOf(var1);
      var5.setItem(
         0,
         WheelGui.item(
            Material.BOOK,
            Lang.text("game.common.how-to"),
            List.of(
               Lang.text("game.roulette.how-bet"),
               Lang.text("game.roulette.how-pocket"),
               "",
               Lang.text("game.roulette.how-red-black-pay", Payouts.odds(RouletteTable.multiplier(0), var2, var1.getUniqueId())),
               Lang.text("game.roulette.how-zero-pay", Payouts.odds(RouletteTable.multiplier(2), var2, var1.getUniqueId())),
               Lang.text("game.roulette.how-colors")
            )
         )
      );
      var5.setItem(
         4,
         WheelGui.item(
            Material.SUNFLOWER,
            Lang.text("game.roulette.name"),
            List.of(
               Lang.text("game.common.balance", WheelGui.fmt(var0.eco().balance(var1))),
               Lang.text("game.common.current-bet", var6),
               Lang.text("game.common.bet-hint"),
               Lang.text("game.roulette.selected-color", RouletteTable.colorTag(var7), RouletteTable.betName(var7)),
               "",
               Lang.text("game.roulette.stats", var2.totals().spins(), WheelGui.fmt(var2.totals().moneyIn()), WheelGui.fmt(var2.totals().moneyOut())),
               Lang.text("game.common.observed-rtp", String.format("%.1f%%", var2.actualRtp() * 100.0))
            )
         )
      );
      var5.setItem(8, WheelGui.item(Material.BARRIER, Lang.text("game.common.close"), List.of()));
      RankGui.addEntry(var0, var5, var2);
      List<Integer> var8 = var3.tiers;
      int var9 = WheelGui.betStart(var8.size());

      for (int var10 = 0; var10 < var8.size() && var10 < 9; var10++) {
         int var11 = var8.get(var10);
         boolean var12 = var11 == var6;
         var5.setItem(var9 + var10, WheelGui.betButton(var3.betIcon(var11), var12, var11, null));
      }

      for (int var14 = 0; var14 < 3; var14++) {
         boolean var15 = var14 == var7;
         int var16 = RouletteTable.count(var14);
         ArrayList<String> var13 = new ArrayList<>();
         var13.add(Lang.text("game.roulette.color-odds", var16, String.format("%.1f%%", RouletteTable.probability(var14) * 100.0)));
         var13.add(Lang.text("game.roulette.color-payout", Payouts.preview(Math.round(var6 * RouletteTable.multiplier(var14)), var2, var1.getUniqueId())));
         var13.add("");
         var13.add(var15 ? Lang.text("game.roulette.color-selected") : Lang.text("game.roulette.color-select"));
         var5.setItem(18 + var14, WheelGui.item(ICON[var14], (var15 ? "&a&l▶ " : "&f") + RouletteTable.betName(var14), var13));
      }

      var5.setItem(
         22,
         WheelGui.currencyItem(
            var3.currencyIcon,
            Lang.text("game.roulette.spin"),
            List.of(Lang.text("game.roulette.spin-color", RouletteTable.colorTag(var7), RouletteTable.betName(var7)), Lang.text("game.common.bet-amount", var6), "", Lang.text("game.roulette.spin-info"))
         )
      );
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
