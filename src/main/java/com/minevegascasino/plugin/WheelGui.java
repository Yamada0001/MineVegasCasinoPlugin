package com.minevegascasino.plugin;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public final class WheelGui {
   static final int ACTION_SLOT = 22;
   private static final Material[] BET_ICONS = new Material[]{
      Material.IRON_NUGGET,
      Material.IRON_INGOT,
      Material.GOLD_INGOT,
      Material.GOLD_BLOCK,
      Material.DIAMOND,
      Material.EMERALD_BLOCK,
      Material.NETHERITE_INGOT,
      Material.NETHER_STAR
   };

   private WheelGui() {
   }

   static int betStart(int var0) {
      int var1 = Math.max(1, Math.min(var0, 9));
      return 13 - (var1 - 1) / 2;
   }

   static void fillDark(Inventory var0) {
      ItemStack var1 = item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());

      for (int var2 = 0; var2 < var0.getSize(); var2++) {
         var0.setItem(var2, var1);
      }
   }

   public static void openPanel(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      SlotConfig var3 = var0.cfg();
      WheelGui.Holder var4 = new WheelGui.Holder(WheelGui.Kind.PANEL, var2);
      Inventory var5 = Bukkit.createInventory(var4, 27, Msg.c("&8命运之轮 · " + var2.name));
      var4.bind(var5);
      fillDark(var5);
      double var6 = var0.eco().balance(var1);
      int var8 = var0.betOf(var1);
      var5.setItem(0, item(Material.BOOK, "&e&l赔率表", List.of("&7点开看 16 格的倍率与概率", "&8规则：指针停在哪一格，就按那格倍率派彩")));
      var5.setItem(
         4,
         item(
            Material.SUNFLOWER,
            "&6&l命运之轮",
            List.of(
               "&7你的金币：&f" + fmt(var6),
               "&7当前注额：&e" + var8,
               "&7最高可得：&e" + WheelTable.payout(var8, jackpotSegment(), var3.wheelDivisor) + " &7金币",
               "",
               "&7本机累计：&f" + var2.spins + " &7次 / 投入 &f" + fmt(var2.moneyIn) + " &7/ 派出 &f" + fmt(var2.moneyOut),
               "&7实测回收：&f" + String.format("%.1f%%", var2.actualRtp() * 100.0)
            )
         )
      );
      var5.setItem(8, item(Material.BARRIER, "&c关闭", List.of()));
      RankGui.addEntry(var0, var5, var2);
      List var9 = var3.tiers;
      int var10 = betStart(var9.size());

      for (int var11 = 0; var11 < var9.size() && var11 < 9; var11++) {
         int var12 = (Integer)var9.get(var11);
         boolean var13 = var12 == var8;
         var5.setItem(var10 + var11, betButton(var13, var11, var12, null));
      }

      var5.setItem(22, item(Material.GOLD_INGOT, "&6&l开　转", List.of("&7押 &e" + var8 + " &7金币，转一次", "", "&8点一下就开始转动，结果在转之前已经定好")));
      var1.openInventory(var5);
   }

   public static void openPaytable(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      SlotConfig var3 = var0.cfg();
      WheelGui.Holder var4 = new WheelGui.Holder(WheelGui.Kind.PAYTABLE, var2);
      Inventory var5 = Bukkit.createInventory(var4, 54, Msg.c("&8命运之轮 · 赔率表"));
      var4.bind(var5);
      fillDark(var5);
      var5.setItem(
         4,
         item(
            Material.SUNFLOWER,
            "&6&l16 格倍率",
            List.of(
               "&7回收率：&f" + String.format("%.2f%%", WheelTable.rtp(var3.wheelDivisor) * 100.0),
               "&7有回报概率：&f" + String.format("%.1f%%", WheelTable.hitRate() * 100.0),
               "&7赚到概率：&f" + String.format("%.1f%%", WheelTable.profitRate(var3.wheelDivisor) * 100.0)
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
         ArrayList var13 = new ArrayList();
         var13.add("&7倍率：&e" + WheelTable.multiplierText(var6, var3.wheelDivisor));
         var13.add("&7权重：&f" + WheelTable.weight(var6) + " &8/ 100");
         var13.add("&7概率：&f" + String.format("%.2f%%", WheelTable.weight(var6) * 100.0 / 100.0));
         if (var10 > 0) {
            var13.add("");
            var13.add("&7押 &f" + var3.defaultBet + " &7可得 &e" + WheelTable.payout(var3.defaultBet, var6, var3.wheelDivisor) + " &7金币");
         }

         var5.setItem(var9, item(var12, "&e第 " + (var6 + 1) + " 格", var13));
      }

      var5.setItem(40, item(Material.ARROW, "&a返回", List.of()));
      var5.setItem(44, item(Material.BARRIER, "&c关闭", List.of()));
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

   static ItemStack item(Material var0, String var1, List<String> var2) {
      ItemStack var3 = new ItemStack(var0);
      ItemMeta var4 = var3.getItemMeta();
      if (var4 != null) {
         var4.setDisplayName(Msg.c(var1));
         ArrayList var5 = new ArrayList(var2.size());

         for (String var7 : var2) {
            var5.add(Msg.c(var7));
         }

         var4.setLore(var5);
         var3.setItemMeta(var4);
      }

      return var3;
   }

   static ItemStack item(Material var0, String var1, List<String> var2, int var3) {
      ItemStack var4 = item(var0, var1, var2);
      var4.setAmount(Math.max(1, Math.min(64, var3)));
      return var4;
   }

   static ItemStack betButton(boolean var0, int var1, int var2, List<String> var3) {
      Material var4 = BET_ICONS[Math.min(Math.max(var1, 0), BET_ICONS.length - 1)];
      ArrayList var5 = new ArrayList(4);
      var5.add(var0 ? "&a▶ 当前注额" : "&7点一下换成 &f" + money(var2) + " &7金币");
      if (var3 != null) {
         var5.addAll(var3);
      }

      ItemStack var6 = item(var4, (var0 ? "&a&l▶ " : "&f&l") + money(var2) + " &7金币", var5);
      if (var0) {
         ItemMeta var7 = var6.getItemMeta();
         if (var7 != null) {
            var7.setEnchantmentGlintOverride(Boolean.TRUE);
            var6.setItemMeta(var7);
         }
      }

      return var6;
   }

   static String money(int var0) {
      return MachineManager.fmt(var0);
   }

   static String fmt(double var0) {
      return Math.abs(var0 - Math.rint(var0)) < 0.005 ? String.valueOf((long)Math.rint(var0)) : String.format("%.2f", var0);
   }

   public static final class Holder implements InventoryHolder {
      public final WheelGui.Kind kind;
      public final Machine machine;
      private Inventory inv;

      Holder(WheelGui.Kind var1, Machine var2) {
         this.kind = var1;
         this.machine = var2;
      }

      void bind(Inventory var1) {
         this.inv = var1;
      }

      @Override
      public Inventory getInventory() {
         return this.inv;
      }
   }

   public enum Kind {
      PANEL,
      PAYTABLE;
   }
}
