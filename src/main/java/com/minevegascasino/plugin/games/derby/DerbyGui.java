package com.minevegascasino.plugin.games.derby;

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

public final class DerbyGui {
   static final Material[] LANE_ICON = new Material[]{Material.YELLOW_DYE, Material.RED_DYE, Material.WHITE_DYE, Material.BLACK_DYE};
   private static final String[] LANE_KEYS = {
      "game.derby.lane-yellow", "game.derby.lane-red", "game.derby.lane-white", "game.derby.lane-black"
   };

   static final int ACTION_SLOT = 24;

   private DerbyGui() {
   }

   static String laneName(int lane) {
      return Lang.text(LANE_KEYS[lane]);
   }

   public static void open(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      if (!var0.machines().isCurrent(var2)) { var1.closeInventory(); return; }
      SlotConfig var3 = var0.cfg();
      DerbyGui.Holder var4 = new DerbyGui.Holder(var2);
      Inventory var5 = Bukkit.createInventory(var4, 27, Msg.component(Lang.text("game.derby.title", var2.name)));
      var4.bind(var5);
      WheelGui.fillDark(var5);
      int var6 = var0.betOf(var1);
      int var7 = var0.laneOf(var1);
      var5.setItem(
         0,
         WheelGui.item(
            Material.BOOK,
            Lang.text("game.common.how-to"),
            List.of(
               Lang.text("game.derby.how-lanes"),
               Lang.text("game.derby.how-first"),
               "",
               Lang.text("game.derby.how-first-payout", Payouts.odds(var3.derbyChampion, var2, var1.getUniqueId())),
               Lang.text("game.derby.how-second-payout", Payouts.odds(var3.derbySecond, var2, var1.getUniqueId())),
               Lang.text("game.derby.how-second")
            )
         )
      );
      var5.setItem(
         4,
         WheelGui.item(
            Material.SUNFLOWER,
            Lang.text("game.derby.name"),
            List.of(
               Lang.text("game.common.balance", WheelGui.fmt(var0.eco().balance(var1))),
               Lang.text("game.common.current-bet", var6),
               Lang.text("game.common.bet-hint"),
               Lang.text("game.derby.selected-lane", laneName(var7)),
               "",
               Lang.text("game.derby.stats", var2.totals().spins(), WheelGui.fmt(var2.totals().moneyIn()), WheelGui.fmt(var2.totals().moneyOut())),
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

      for (int var13 = 0; var13 < 4; var13++) {
         boolean var14 = var13 == var7;
         ArrayList<String> var15 = new ArrayList<>();
         var15.add(var14 ? Lang.text("game.derby.lane-selected") : Lang.text("game.derby.lane-select"));
         if (var14) {
            var15.add("");
            var15.add(Lang.text("game.derby.lane-first-payout", var6 * var3.derbyChampion / 100));
            var15.add(Lang.text("game.derby.lane-second-payout", var6 * var3.derbySecond / 100));
         }

         var5.setItem(18 + var13, WheelGui.item(LANE_ICON[var13], (var14 ? "&a&l▶ " : "&f") + laneName(var13), var15));
      }

      var5.setItem(24, WheelGui.currencyItem(var3.currencyIcon, Lang.text("game.derby.start"), List.of(Lang.text("game.derby.start-lane", laneName(var7)), Lang.text("game.common.bet-amount", var6), "", Lang.text("game.derby.start-info"))));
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
