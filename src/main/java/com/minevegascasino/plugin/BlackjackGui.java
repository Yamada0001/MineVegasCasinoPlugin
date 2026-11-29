package com.minevegascasino.plugin;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

public final class BlackjackGui {
   private BlackjackGui() {
   }

   public static void open(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      SlotConfig var3 = var0.cfg();
      BlackjackGui.Holder var4 = new BlackjackGui.Holder(var2, null);
      Inventory var5 = Bukkit.createInventory(var4, 27, Msg.c("&8二十一点 · " + var2.name));
      var4.bind(var5);
      WheelGui.fillDark(var5);
      int var6 = var0.betOf(var1);
      var5.setItem(
         0,
         WheelGui.item(
            Material.BOOK,
            "&e&l怎么玩",
            List.of(
               "&7先选注额，点发牌，之后可以要牌或停牌",
               "&7点数比庄家大就赢，超过 21 点就爆",
               "&7庄家 17 点必停，前两张牌才能加倍",
               "",
               "&7普通赢：&e" + fmt(1.45) + "x &7注额",
               "&7两张 21 点：&6" + fmt(2.0) + "x &7注额",
               "&7和局：退回注额"
            )
         )
      );
      var5.setItem(
         4,
         WheelGui.item(
            Material.SUNFLOWER,
            "&6&l二十一点",
            List.of(
               "&7你的金币：&f" + WheelGui.fmt(var0.eco().balance(var1)),
               "&7当前注额：&e" + var6,
               "",
               "&7本机累计：&f" + var2.spins + " &7局 / 投入 &f" + WheelGui.fmt(var2.moneyIn) + " &7/ 派出 &f" + WheelGui.fmt(var2.moneyOut),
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

      var5.setItem(22, WheelGui.item(Material.GOLD_INGOT, "&6&l发牌", List.of("&7押 &e" + var6 + " &7金币开一局", "", "&8庄家 17 点停 · 前两张牌可以加倍")));
      var5.setItem(26, WheelGui.item(Material.PAPER, "&7桌上的牌", List.of("&7牌会发到桌面上，界面关掉也能看")));
      var1.openInventory(var5);
   }

   public static void openTurn(MineVegasCasinoPlugin var0, Player var1, BlackjackTask var2) {
      BlackjackGui.Holder var3 = new BlackjackGui.Holder(var2.machine(), var2);
      Inventory var4 = Bukkit.createInventory(var3, 27, Msg.c("&8你的牌 · " + var2.machine().name));
      var3.bind(var4);
      WheelGui.fillDark(var4);
      ArrayList var5 = new ArrayList();
      var5.add("&7你的牌：" + BlackjackTable.handName(var2.playerCards(), var2.playerCount()));
      var5.add("&7点数：" + BlackjackTable.totalName(var2.playerCards(), var2.playerCount()));
      var5.add("");
      var5.add("&7庄家明牌：" + BlackjackTable.cardName(var2.dealerUpCard()));
      var5.add("&7注额：&e" + var2.bet() + " &7金币");
      var4.setItem(4, WheelGui.item(Material.PAPER, "&6&l你的牌", var5));
      var4.setItem(11, WheelGui.item(Material.LIME_CONCRETE, "&a&l要牌", List.of("&7再发一张", "&7超过 21 点就爆")));
      var4.setItem(13, WheelGui.item(Material.RED_CONCRETE, "&c&l停牌", List.of("&7不再要牌，交给庄家")));
      boolean var6 = var2.canDouble();
      ArrayList var7 = new ArrayList();
      if (var6) {
         var7.add("&7注额翻倍到 &e" + var2.bet() * 2 + " &7金币");
         var7.add("&7只发一张牌，然后自动停牌");
         var7.add("");
         var7.add("&7金币不够就不能加倍");
      } else {
         var7.add("&8只有前两张牌时能加倍");
      }

      var4.setItem(15, WheelGui.item(var6 ? Material.GOLD_BLOCK : Material.GRAY_CONCRETE, var6 ? "&6&l加倍" : "&8加倍", var7));
      var4.setItem(8, WheelGui.item(Material.BARRIER, "&7收起界面", List.of("&7牌还在桌上，右键机器可以再打开", "&860 秒不操作会自动停牌")));
      var4.setItem(26, WheelGui.item(Material.CLOCK, "&7还剩 &f" + var2.secondsLeft() + " &7秒", List.of("&7点要牌 / 停牌继续")));
      var1.openInventory(var4);
   }

   static String fmt(double var0) {
      return Math.abs(var0 - Math.rint(var0)) < 0.005 ? String.valueOf((long)Math.rint(var0)) : String.format("%.2f", var0);
   }

   public static final class Holder implements InventoryHolder {
      public final Machine machine;
      public final BlackjackTask task;
      private Inventory inv;

      Holder(Machine var1, BlackjackTask var2) {
         this.machine = var1;
         this.task = var2;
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
