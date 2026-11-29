package com.minevegascasino.plugin;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

public final class DerbyGui {
   static final Material[] LANE_ICON = new Material[]{Material.YELLOW_DYE, Material.RED_DYE, Material.WHITE_DYE, Material.BLACK_DYE};
   static final String[] LANE_NAME = new String[]{"&e一号道 · 黄鸭", "&c二号道 · 红鸭", "&f三号道 · 白鸭", "&7四号道 · 黑鸭"};
   static final int ACTION_SLOT = 24;

   private DerbyGui() {
   }

   public static void open(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      SlotConfig var3 = var0.cfg();
      DerbyGui.Holder var4 = new DerbyGui.Holder(var2);
      Inventory var5 = Bukkit.createInventory(var4, 27, Msg.c("&8鸭子赛跑 · " + var2.name));
      var4.bind(var5);
      WheelGui.fillDark(var5);
      int var6 = var0.betOf(var1);
      int var7 = var0.laneOf(var1);
      var5.setItem(
         0,
         WheelGui.item(
            Material.BOOK,
            "&e&l怎么玩",
            List.of(
               "&7下面四颗染料就是四条跑道，先押一条",
               "&7四只鸭子一起跑，先到终点的是冠军",
               "",
               "&7押中冠军：&e" + var3.derbyChampion + "% &7注额",
               "&7押中亚军：&b" + var3.derbySecond + "% &7注额",
               "&8亚军 = 第二只到终点的鸭子"
            )
         )
      );
      var5.setItem(
         4,
         WheelGui.item(
            Material.SUNFLOWER,
            "&6&l鸭子赛跑",
            List.of(
               "&7你的金币：&f" + WheelGui.fmt(var0.eco().balance(var1)),
               "&7当前注额：&e" + var6,
               "&7押的跑道：" + LANE_NAME[var7],
               "",
               "&7本机累计：&f" + var2.spins + " &7场 / 投入 &f" + WheelGui.fmt(var2.moneyIn) + " &7/ 派出 &f" + WheelGui.fmt(var2.moneyOut),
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

      for (int var13 = 0; var13 < 4; var13++) {
         boolean var14 = var13 == var7;
         ArrayList var15 = new ArrayList();
         var15.add(var14 ? "&a✔ 你押的就是这条道" : "&7点一下押这条道");
         if (var14) {
            var15.add("");
            var15.add("&7押中冠军可得 &e" + var6 * var3.derbyChampion / 100 + " &7金币");
            var15.add("&7押中亚军退回 &b" + var6 * var3.derbySecond / 100 + " &7金币");
         }

         var5.setItem(18 + var13, WheelGui.item(LANE_ICON[var13], (var14 ? "&a&l▶ " : "&f") + LANE_NAME[var13], var15));
      }

      var5.setItem(24, WheelGui.item(Material.GOLD_INGOT, "&6&l开始比赛", List.of("&7押 " + LANE_NAME[var7], "&7注额 &e" + var6 + " &7金币", "", "&8点一下就开跑，冠军在开跑前已定好")));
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
