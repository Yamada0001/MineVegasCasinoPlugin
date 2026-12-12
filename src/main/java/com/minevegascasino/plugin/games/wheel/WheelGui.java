package com.minevegascasino.plugin.games.wheel;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.data.RankGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.machine.MachineView;
import com.minevegascasino.plugin.machine.Payouts;
import com.minevegascasino.plugin.machine.MachineManager;

import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.key.Key;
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

public final class WheelGui {
   static final int ACTION_SLOT = 22;

   private WheelGui() {
   }

   public static int betStart(int var0) {
      int var1 = Math.clamp(var0, 1, 9);
      return 13 - (var1 - 1) / 2;
   }

   public static void fillDark(Inventory var0) {
      ItemStack var1 = item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());

      for (int var2 = 0; var2 < var0.getSize(); var2++) {
         var0.setItem(var2, var1);
      }
   }

   public static void openPanel(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      if (!var0.machines().isCurrent(var2)) { var1.closeInventory(); return; }
      SlotConfig var3 = var0.cfg();
      WheelGui.Holder var4 = new WheelGui.Holder(WheelGui.Kind.PANEL, var2);
      Inventory var5 = Bukkit.createInventory(var4, 27, Msg.component(Lang.text("game.wheel.title", var2.name)));
      var4.bind(var5);
      fillDark(var5);
      double var6 = var0.eco().balance(var1);
      int var8 = var0.betOf(var1);
      var5.setItem(0, item(Material.BOOK, Lang.text("game.common.how-to"), List.of(Lang.text("game.wheel.how-start"), Lang.text("game.wheel.odds-rule"), "", Lang.text("game.common.paytable-open"))));
      var5.setItem(
         4,
         item(
            Material.SUNFLOWER,
            Lang.text("game.wheel.name"),
            List.of(
               Lang.text("game.common.balance", fmt(var6)),
               Lang.text("game.common.current-bet", var8),
               Lang.text("game.common.bet-hint"),
               Lang.text("game.common.max-payout", Payouts.preview(WheelTable.payout(var8, jackpotSegment(), var3.wheelDivisor), var2, var1.getUniqueId())),
               "",
               Lang.text("game.common.spin-stats", var2.totals().spins(), fmt(var2.totals().moneyIn()), fmt(var2.totals().moneyOut())),
               Lang.text("game.common.observed-rtp", String.format("%.1f%%", var2.actualRtp() * 100.0))
            )
         )
      );
      var5.setItem(8, item(Material.BARRIER, Lang.text("game.common.close"), List.of()));
      RankGui.addEntry(var0, var5, var2);
      List<Integer> var9 = var3.tiers;
      int var10 = betStart(var9.size());

      for (int var11 = 0; var11 < var9.size() && var11 < 9; var11++) {
         int var12 = var9.get(var11);
         boolean var13 = var12 == var8;
         var5.setItem(var10 + var11, betButton(var3.betIcon(var12), var13, var12, null));
      }

      var5.setItem(22, currencyItem(var3.currencyIcon, Lang.text("game.wheel.spin"), List.of(Lang.text("game.wheel.spin-bet", var8), "", Lang.text("game.wheel.spin-info"))));
      com.minevegascasino.plugin.machine.Payouts.decorate(var5, var2, var1.getUniqueId());
      var1.openInventory(var5);
   }

   public static void openPaytable(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      if (!var0.machines().isCurrent(var2)) { var1.closeInventory(); return; }
      SlotConfig var3 = var0.cfg();
      WheelGui.Holder var4 = new WheelGui.Holder(WheelGui.Kind.PAYTABLE, var2);
      Inventory var5 = Bukkit.createInventory(var4, 54, Msg.component(Lang.text("game.wheel.odds-title")));
      var4.bind(var5);
      fillDark(var5);
      var5.setItem(
         4,
         item(
            Material.SUNFLOWER,
            Lang.text("game.wheel.odds-segments"),
            List.of(
               Lang.text("game.wheel.odds-rtp", String.format("%.2f%%", WheelTable.rtp(var3.wheelDivisor) * var2.payoutFactor(var1.getUniqueId()) * 100.0)),
               Lang.text("game.wheel.odds-hit", String.format("%.1f%%", WheelTable.hitRate() * 100.0)),
               Lang.text("game.wheel.odds-profit", String.format("%.1f%%", WheelTable.profitRate(var3.wheelDivisor) * 100.0))
            )
         )
      );

      for (int var6 = 0; var6 < 16; var6++) {
         int var7 = var6 / 8;
         int var8 = var6 % 8;
         int var9 = 19 + var7 * 9 + var8;
         int var10 = WheelTable.quarters(var6);
         int var11 = WheelTable.kindOf(var10);

         Material var12 = switch (var11) {
            case 1 -> Material.GOLD_INGOT;
            case 2 -> Material.GOLD_NUGGET;
            case 3 -> Material.GOLD_BLOCK;
            case 4 -> Material.NETHER_STAR;
            default -> Material.COAL;
         };
         ArrayList<String> var13 = new ArrayList<>();
         var13.add(Lang.text("game.wheel.segment-multiplier", Lang.text("wheel.table.multiplier", Payouts.odds((double)WheelTable.quarters(var6) / var3.wheelDivisor, var2, var1.getUniqueId()))));
         var13.add(Lang.text("game.wheel.segment-weight", WheelTable.weight(var6)));
         var13.add(Lang.text("game.wheel.segment-chance", String.format("%.2f%%", WheelTable.weight(var6) * 100.0 / 100.0)));
         if (var10 > 0) {
            var13.add("");
            var13.add(Lang.text("game.wheel.segment-payout", var3.defaultBet, Payouts.preview(WheelTable.payout(var3.defaultBet, var6, var3.wheelDivisor), var2, var1.getUniqueId())));
         }

         var5.setItem(var9, item(var12, Lang.text("game.wheel.segment", var6 + 1), var13));
      }

      var5.setItem(40, item(Material.ARROW, Lang.text("game.wheel.back"), List.of()));
      var5.setItem(44, item(Material.BARRIER, Lang.text("game.common.close"), List.of()));
      com.minevegascasino.plugin.machine.Payouts.decorate(var5, var2, var1.getUniqueId());
      var1.openInventory(var5);
   }

   private static int jackpotSegment() {
      int var0 = 0;

      for (int var1 = 0; var1 < 16; var1++) {
         if (WheelTable.quarters(var1) > WheelTable.quarters(var0)) {
            var0 = var1;
         }
      }

      return var0;
   }

   public static ItemStack item(Material material, String name, List<String> lore) {
      ItemStack item = new ItemStack(material);
      ItemMeta meta = item.getItemMeta();
      if (meta != null) {
         meta.displayName(Msg.itemText(name));
         meta.lore(lore.stream().map(Msg::itemText).toList());
         item.setItemMeta(meta);
      }
      return item;
   }

   public static ItemStack item(Material var0, String var1, List<String> var2, int var3) {
      ItemStack var4 = item(var0, var1, var2);
      var4.setAmount(Math.clamp(var3, 1, 64));
      return var4;
   }

   public static ItemStack betButton(SlotConfig.CurrencyIcon currency, boolean selected, int amount, List<String> details) {
      ArrayList<String> lore = new ArrayList<>();
      lore.add(selected ? Lang.text("game.common.bet-selected") : Lang.text("game.common.bet-select", money(amount)));
      lore.add(Lang.text("game.common.bet-amount", money(amount)));
      if (details != null) lore.addAll(details);
      String prefix = selected ? Lang.text("game.common.bet-selected") + " " : "&f";
      ItemStack item = currencyItem(currency, Lang.text("game.common.bet-button", prefix, money(amount)), lore);
      ItemMeta meta = item.getItemMeta();
      if (meta != null) {
         meta.setEnchantmentGlintOverride(selected);
         item.setItemMeta(meta);
      }
      return item;
   }

   /** Explicit global currency settings take precedence over game-specific decorative icons. */
   public static ItemStack currencyItem(SlotConfig.CurrencyIcon currency, String name, List<String> lore) {
      ItemStack item = item(currency.material(), name, lore);
      if (!currency.modelId().isEmpty()) item.setData(DataComponentTypes.ITEM_MODEL, Key.key(currency.modelId()));
      return item;
   }

   static String money(int var0) {
      return MachineManager.fmt(var0);
   }

   public static String fmt(double var0) {
      return Math.abs(var0 - Math.rint(var0)) < 0.005 ? String.valueOf((long)Math.rint(var0)) : String.format("%.2f", var0);
   }

   public static final class Holder implements InventoryHolder, MachineView {
      private final MachineRef ref;

      @Override
      public MachineRef machineRef() { return this.ref; }
      public final WheelGui.Kind kind;
      public final Machine machine;
      private Inventory inv;

      Holder(WheelGui.Kind var1, Machine var2) {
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
