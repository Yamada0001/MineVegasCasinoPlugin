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

public final class SlotGui {
   private SlotGui() {
   }

   public static void openPanel(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      SlotConfig var3 = var0.cfg();
      SlotGui.Holder var4 = new SlotGui.Holder(SlotGui.Kind.PANEL, var2);
      Inventory var5 = Bukkit.createInventory(var4, 27, Msg.c("&8摇奖机 · " + var2.name));
      var4.bind(var5);
      WheelGui.fillDark(var5);
      double var6 = var0.eco().balance(var1);
      int var8 = var0.betOf(var1);
      var5.setItem(0, item(Material.BOOK, "&e&l赔付表", List.of("&7点开看每个图案的概率与赔率", "&8规则：前两轴相同即中；三轴全同取三连赔率")));
      var5.setItem(
         4,
         item(
            Material.SUNFLOWER,
            "&6&lMineVegas",
            List.of(
               "&7你的金币：&f" + fmt(var6),
               "&7当前注额：&e" + var8,
               "&7最高可得：&e" + Math.round(var8 * peakMultiplier(var3)) + " &7金币",
               "",
               "&7本机累计：&f" + var2.spins + " &7次 / 投入 &f" + fmt(var2.moneyIn) + " &7/ 派出 &f" + fmt(var2.moneyOut),
               "&7实测回收：&f" + String.format("%.1f%%", var2.actualRtp() * 100.0)
            )
         )
      );
      var5.setItem(8, item(Material.BARRIER, "&c关闭", List.of()));
      RankGui.addEntry(var0, var5, var2);
      List var9 = var3.tiers;
      int var10 = WheelGui.betStart(var9.size());
      double var11 = peakMultiplier(var3);

      for (int var13 = 0; var13 < var9.size() && var13 < 9; var13++) {
         int var14 = (Integer)var9.get(var13);
         var5.setItem(
            var10 + var13, WheelGui.betButton(var14 == var8, var13, var14, List.of("&8最高赔率 " + trim(var11) + " 倍 → " + Math.round(var14 * var11) + " 金币"))
         );
      }

      if (var2.busy) {
         var5.setItem(22, item(Material.RED_STAINED_GLASS_PANE, "&c&l正在转动", List.of("&7等这一摇结束再点", "&8界面可以先开着，注额想换就换")));
      } else {
         var5.setItem(22, item(Material.LEVER, "&6&l摇一次 &7(" + var8 + " 金币)", List.of("&7点一下开摇，界面会自动关掉", "&7看着机器转完，屏幕上出结果")));
      }

      var1.openInventory(var5);
   }

   public static void openPaytable(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      SlotConfig var3 = var0.cfg();
      Odds var4 = var3.odds;
      SlotGui.Holder var5 = new SlotGui.Holder(SlotGui.Kind.PAYTABLE, var2);
      Inventory var6 = Bukkit.createInventory(var5, 45, Msg.c("&8赔付表 · " + var2.name));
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
            "&6&lMineVegas · 赔付表",
            List.of(
               "&7理论回收率：&e" + String.format("%.2f%%", var4.rtp() * 100.0),
               "&7中奖率：&e" + String.format("%.2f%%", var4.hitRate() * 100.0) + " &7（三连 " + String.format("%.2f%%", var4.tripleRate() * 100.0) + "）",
               "&7当前注额：&f" + var18 + " 金币",
               "&8前两轴相同 = 双星；三轴全同 = 三轴同花（取更高的那档）"
            )
         )
      );

      for (int var9 = 0; var9 < var3.symbols.size() && var9 < 18; var9++) {
         SymbolDef var10 = var3.symbols.get(var9);
         double var11 = var4.probability(var9);
         double var13 = var11 * var11 * var11;
         double var15 = var11 * var11 - var13;
         ArrayList var17 = new ArrayList();
         var17.add("&7权重：&f" + var4.weight(var9));
         var17.add("&7单轴概率：&f" + String.format("%.2f%%", var11 * 100.0));
         var17.add("&7双星概率：&f" + String.format("%.2f%%", var15 * 100.0) + " &8→ 赔 &e" + trim(var4.pairPay(var9)) + " 倍");
         var17.add("&7三连概率：&f" + String.format("%.3f%%", var13 * 100.0) + " &8→ 赔 &e" + trim(var4.triplePay(var9)) + " 倍");
         var17.add("");
         var17.add("&8注额 " + var18 + " 时：双星 &f" + Math.round(var18 * var4.pairPay(var9)) + " &8/ 三连 &f" + Math.round(var18 * var4.triplePay(var9)));
         var6.setItem(9 + var9, item(var10.material(), var10.name(), var17));
      }

      var6.setItem(40, item(Material.ARROW, "&e返回", List.of("&7回到控制台")));
      var6.setItem(44, item(Material.BARRIER, "&c关闭", List.of()));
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

   private static ItemStack item(Material var0, String var1, List<String> var2) {
      ItemStack var3 = new ItemStack(var0);
      ItemMeta var4 = var3.getItemMeta();
      if (var4 != null) {
         var4.setDisplayName(Msg.c(var1));
         if (!var2.isEmpty()) {
            ArrayList var5 = new ArrayList(var2.size());

            for (String var7 : var2) {
               var5.add(Msg.c(var7));
            }

            var4.setLore(var5);
         }

         var3.setItemMeta(var4);
      }

      return var3;
   }

   public static final class Holder implements InventoryHolder {
      public final SlotGui.Kind kind;
      public final Machine machine;
      private Inventory inv;

      Holder(SlotGui.Kind var1, Machine var2) {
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
