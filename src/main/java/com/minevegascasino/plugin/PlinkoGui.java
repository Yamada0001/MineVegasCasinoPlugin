package com.minevegascasino.plugin;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

public final class PlinkoGui {
   private PlinkoGui() {
   }

   public static void open(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      SlotConfig var3 = var0.cfg();
      PlinkoGui.Holder var4 = new PlinkoGui.Holder(var2);
      Inventory var5 = Bukkit.createInventory(var4, 27, Msg.c("&8弹珠台 · " + var2.name));
      var4.bind(var5);
      WheelGui.fillDark(var5);
      int var6 = var0.betOf(var1);
      var5.setItem(
         0, WheelGui.item(Material.BOOK, "&e&l怎么玩", List.of("&7点「放球」，一颗球从顶上落下", "&7球在八行钉子里左右弹，落进下面的口袋", "&7掉进哪个口袋就按口袋上的数字派彩", "", "&7左边那张卡是九个口袋的倍率，从左到右"))
      );
      var5.setItem(
         4,
         WheelGui.item(
            Material.SUNFLOWER,
            "&6&l弹珠台",
            List.of(
               "&7你的金币：&f" + WheelGui.fmt(var0.eco().balance(var1)),
               "&7当前注额：&e" + var6,
               "",
               "&7本机累计：&f" + var2.spins + " &7球 / 投入 &f" + WheelGui.fmt(var2.moneyIn) + " &7/ 派出 &f" + WheelGui.fmt(var2.moneyOut),
               "&7实测回收：&f" + String.format("%.1f%%", var2.actualRtp() * 100.0)
            )
         )
      );
      var5.setItem(8, WheelGui.item(Material.BARRIER, "&c关闭", List.of()));
      RankGui.addEntry(var0, var5, var2);
      List var7 = var3.tiers;
      int var8 = WheelGui.betStart(var7.size());

      for (int var9 = 0; var9 < var7.size() && var9 < 9; var9++) {
         int var10 = (Integer)var7.get(var9);
         boolean var11 = var10 == var6;
         var5.setItem(var8 + var9, WheelGui.betButton(var11, var9, var10, null));
      }

      ArrayList var13 = new ArrayList();
      var13.add("&7从左到右九个口袋：");

      for (int var14 = 0; var14 < 9; var14++) {
         double var15 = PlinkoTable.probability(var14);
         var13.add(
            "&8· &7第"
               + (var14 + 1)
               + "格 &e"
               + PlinkoTable.multiplierText(var14)
               + "x &8· &7命中 "
               + String.format("%.2f%%", var15 * 100.0)
               + " &8· &7押 &f"
               + var6
               + " &7得 &f"
               + PlinkoTable.payout(var6, var14)
         );
      }

      var5.setItem(18, WheelGui.item(Material.PAPER, "&e&l九格口袋", var13));
      var5.setItem(22, WheelGui.item(Material.GOLD_INGOT, "&6&l放球", List.of("&7注额 &e" + var6 + " &7金币", "", "&8点一下球就从顶上落下，落点在松手前已定好")));
      var1.openInventory(var5);
   }

   public static final class Holder implements InventoryHolder {
      public final Machine machine;
      private Inventory inv;

      Holder(Machine var1) {
         this.machine = var1;
      }

      void bind(Inventory var1) {
         this.inv = var1;
      }

      @Override
      public Inventory getInventory() {
         return this.inv;
      }
   }
}
