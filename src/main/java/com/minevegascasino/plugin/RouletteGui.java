package com.minevegascasino.plugin;

import java.util.ArrayList;
import java.util.List;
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
      SlotConfig var3 = var0.cfg();
      RouletteGui.Holder var4 = new RouletteGui.Holder(var2);
      Inventory var5 = Bukkit.createInventory(var4, 27, Msg.c("&8轮盘赌桌 · " + var2.name));
      var4.bind(var5);
      WheelGui.fillDark(var5);
      int var6 = var0.betOf(var1);
      int var7 = var0.colorOf(var1);
      var5.setItem(
         0,
         WheelGui.item(
            Material.BOOK,
            "&e&l怎么玩",
            List.of(
               "&7先押一个颜色，再点开转",
               "&7球停在哪一格，就按那一格的颜色结算",
               "",
               "&7押中红 / 黑：&e" + RouletteTable.multiplierText(0) + "x &7注额",
               "&7押中单零：&e" + RouletteTable.multiplierText(2) + "x &7注额",
               "&7红 18 格 · 黑 18 格 · 只有 0 是绿的"
            )
         )
      );
      var5.setItem(
         4,
         WheelGui.item(
            Material.SUNFLOWER,
            "&6&l轮盘赌桌",
            List.of(
               "&7你的金币：&f" + WheelGui.fmt(var0.eco().balance(var1)),
               "&7当前注额：&e" + var6,
               "&7押的颜色：" + RouletteTable.colorTag(var7) + RouletteTable.betName(var7),
               "",
               "&7本机累计：&f" + var2.spins + " &7转 / 投入 &f" + WheelGui.fmt(var2.moneyIn) + " &7/ 派出 &f" + WheelGui.fmt(var2.moneyOut),
               "&7实测回收：&f" + String.format("%.1f%%", var2.actualRtp() * 100.0)
            )
         )
      );
      var5.setItem(8, WheelGui.item(Material.BARRIER, "&c关闭", List.of()));
      RankGui.addEntry(var0, var5, var2);
      List var8 = var3.tiers;
      int var9 = WheelGui.betStart(var8.size());

      for (int var10 = 0; var10 < var8.size() && var10 < 9; var10++) {
         int var11 = (Integer)var8.get(var10);
         boolean var12 = var11 == var6;
         var5.setItem(var9 + var10, WheelGui.betButton(var12, var10, var11, null));
      }

      for (int var14 = 0; var14 < 3; var14++) {
         boolean var15 = var14 == var7;
         int var16 = RouletteTable.count(var14);
         ArrayList var13 = new ArrayList();
         var13.add("&7" + var16 + " / 37 格 · 命中 &f" + String.format("%.1f%%", RouletteTable.probability(var14) * 100.0));
         var13.add("&7押中可得 &e" + Math.round(var6 * RouletteTable.multiplier(var14)) + " &7金币");
         var13.add("");
         var13.add(var15 ? "&a✔ 你现在押的就是这个" : "&7点一下押这个");
         var5.setItem(18 + var14, WheelGui.item(ICON[var14], (var15 ? "&a&l▶ " : "&f") + RouletteTable.betName(var14), var13));
      }

      var5.setItem(
         22,
         WheelGui.item(
            Material.GOLD_INGOT,
            "&6&l开转",
            List.of("&7押 " + RouletteTable.colorTag(var7) + RouletteTable.betName(var7), "&7注额 &e" + var6 + " &7金币", "", "&8点一下就开转，落袋在开转前已定好")
         )
      );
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
