package com.minevegascasino.plugin.games.slot;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.config.SymbolDef;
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
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public final class SlotGui {
   private SlotGui() {
   }

   public static void openPanel(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      if (!var0.machines().isCurrent(var2)) { var1.closeInventory(); return; }
      SlotConfig var3 = var0.cfg();
      SlotGui.Holder var4 = new SlotGui.Holder(SlotGui.Kind.PANEL, var2);
      Inventory var5 = Bukkit.createInventory(var4, 27, Msg.component(Lang.text("game.slot.title", var2.name)));
      var4.bind(var5);
      WheelGui.fillDark(var5);
      double var6 = var0.eco().balance(var1);
      int var8 = var0.betOf(var1);
      var5.setItem(0, item(Material.BOOK, Lang.text("game.common.how-to"), List.of(Lang.text("game.slot.how-start"), Lang.text("game.slot.paytable-rule"), "", Lang.text("game.common.paytable-open"))));
      var5.setItem(
         4,
         item(
            Material.SUNFLOWER,
            Lang.text("game.slot.name"),
            List.of(
               Lang.text("game.common.balance", fmt(var6)),
               Lang.text("game.common.current-bet", var8),
               Lang.text("game.common.bet-hint"),
               Lang.text("game.common.max-payout", Payouts.preview(Math.round(var8 * peakMultiplier(var3)), var2, var1.getUniqueId())),
               "",
               Lang.text("game.common.spin-stats", var2.totals().spins(), fmt(var2.totals().moneyIn()), fmt(var2.totals().moneyOut())),
               Lang.text("game.common.observed-rtp", String.format("%.1f%%", var2.actualRtp() * 100.0))
            )
         )
      );
      var5.setItem(8, item(Material.BARRIER, Lang.text("game.common.close"), List.of()));
      RankGui.addEntry(var0, var5, var2);
      List<Integer> var9 = var3.tiers;
      int var10 = WheelGui.betStart(var9.size());
      double var11 = peakMultiplier(var3);

      for (int var13 = 0; var13 < var9.size() && var13 < 9; var13++) {
         int var14 = var9.get(var13);
         var5.setItem(
            var10 + var13, WheelGui.betButton(var3.betIcon(var14), var14 == var8, var14, List.of(Lang.text("game.slot.bet-max-payout", Payouts.odds(var11, var2, var1.getUniqueId()), Payouts.preview(Math.round(var14 * var11), var2, var1.getUniqueId()))))
         );
      }

      if (var2.busy) {
         var5.setItem(22, item(Material.RED_STAINED_GLASS_PANE, Lang.text("game.slot.busy"), List.of(Lang.text("game.slot.busy-wait"), Lang.text("game.slot.busy-bet"))));
      } else {
         var5.setItem(22, item(Material.LEVER, Lang.text("game.slot.spin", var8), List.of(Lang.text("game.slot.spin-close"), Lang.text("game.slot.spin-screen"))));
      }

      com.minevegascasino.plugin.machine.Payouts.decorate(var5, var2, var1.getUniqueId());
      var1.openInventory(var5);
   }

   public static void openPaytable(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      if (!var0.machines().isCurrent(var2)) { var1.closeInventory(); return; }
      SlotConfig var3 = var0.cfg();
      Odds var4 = var3.odds;
      SlotGui.Holder var5 = new SlotGui.Holder(SlotGui.Kind.PAYTABLE, var2);
      Inventory var6 = Bukkit.createInventory(var5, 45, Msg.component(Lang.text("game.slot.paytable-title", var2.name)));
      var5.bind(var6);
      ItemStack var7 = item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());

      for (int var8 = 0; var8 < 45; var8++) {
         var6.setItem(var8, var7);
      }

      int var18 = var0.betOf(var1);
      var6.setItem(
         4,
         item(
            Material.SUNFLOWER,
            Lang.text("game.slot.paytable-name"),
            List.of(
               Lang.text("game.slot.paytable-rtp", String.format("%.2f%%", var4.rtp() * var2.payoutFactor(var1.getUniqueId()) * 100.0)),
               Lang.text("game.slot.paytable-hit", String.format("%.2f%%", var4.hitRate() * 100.0), String.format("%.2f%%", var4.tripleRate() * 100.0)),
               Lang.text("game.slot.paytable-bet", var18),
               Lang.text("game.slot.paytable-summary")
            )
         )
      );

      for (int var9 = 0; var9 < var3.symbols.size() && var9 < 18; var9++) {
         SymbolDef var10 = var3.symbols.get(var9);
         double var11 = var4.probability(var9);
         double var13 = var11 * var11 * var11;
         double var15 = var11 * var11 - var13;
         ArrayList<String> var17 = new ArrayList<>();
         var17.add(Lang.text("game.slot.symbol-weight", var4.weight(var9)));
         var17.add(Lang.text("game.slot.symbol-reel", String.format("%.2f%%", var11 * 100.0)));
         var17.add(Lang.text("game.slot.symbol-pair", String.format("%.2f%%", var15 * 100.0), Payouts.odds(var4.pairPay(var9), var2, var1.getUniqueId())));
         var17.add(Lang.text("game.slot.symbol-triple", String.format("%.3f%%", var13 * 100.0), Payouts.odds(var4.triplePay(var9), var2, var1.getUniqueId())));
         var17.add("");
         var17.add(Lang.text("game.slot.symbol-payout", var18, Payouts.preview(Math.round(var18 * var4.pairPay(var9)), var2, var1.getUniqueId()), Payouts.preview(Math.round(var18 * var4.triplePay(var9)), var2, var1.getUniqueId())));
         var6.setItem(9 + var9, item(var10.material(), var10.name(), var17));
      }

      var6.setItem(40, item(Material.ARROW, Lang.text("game.common.back"), List.of(Lang.text("game.slot.back-panel"))));
      var6.setItem(44, item(Material.BARRIER, Lang.text("game.common.close"), List.of()));
      com.minevegascasino.plugin.machine.Payouts.decorate(var6, var2, var1.getUniqueId());
      var1.openInventory(var6);
   }

   public static double peakMultiplier(SlotConfig var0) {
      double var1 = 0.0;
      if (var0.odds != null) {
         for (int var3 = 0; var3 < var0.odds.size(); var3++) {
            var1 = Math.max(var1, Math.max(var0.odds.pairPay(var3), var0.odds.triplePay(var3)));
         }
      }

      return var1;
   }

   private static String fmt(double var0) {
      return String.valueOf(Math.round(var0 * 100.0) / 100.0);
   }

   private static String trim(double var0) {
      return var0 == Math.rint(var0) ? String.valueOf((long)var0) : String.valueOf(var0);
   }

   private static ItemStack item(Material material, String name, List<String> lore) {
      ItemStack item = new ItemStack(material);
      ItemMeta meta = item.getItemMeta();
      if (meta != null) {
         meta.displayName(Msg.itemText(name));
         if (!lore.isEmpty()) {
            meta.lore(lore.stream().map(Msg::itemText).toList());
         }
         item.setItemMeta(meta);
      }
      return item;
   }

   public static final class Holder implements InventoryHolder, MachineView {
      private final MachineRef ref;

      @Override
      public MachineRef machineRef() { return this.ref; }
      public final SlotGui.Kind kind;
      public final Machine machine;
      private Inventory inv;

      Holder(SlotGui.Kind var1, Machine var2) {
         this.kind = var1;
         this.machine = var2;
         this.ref = MachineRef.capture(var2);
      }

      void bind(Inventory var1) {
         this.inv = Objects.requireNonNull(var1, "inventory");
      }

      @Override
      public @NotNull Inventory getInventory() {
         return Objects.requireNonNull(this.inv, "inventory has not been bound");
      }
   }

   public enum Kind {
      PANEL,
      PAYTABLE
   }
}
