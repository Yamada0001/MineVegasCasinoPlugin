package com.minevegascasino.plugin;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

public final class PokerGui {
   private PokerGui() {
   }

   public static void open(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      SlotConfig var3 = var0.cfg();
      PokerGui.Holder var4 = new PokerGui.Holder(var2, null);
      Inventory var5 = Bukkit.createInventory(var4, 27, Msg.c("&8德州扑克 · " + var2.name));
      var4.bind(var5);
      WheelGui.fillDark(var5);
      int var6 = var0.betOf(var1);
      var5.setItem(
         0,
         WheelGui.item(
            Material.BOOK,
            "&e&l怎么玩",
            List.of("&7你和庄家各两张底牌，桌面五张公共牌", "&7看过牌之后选加注还是弃牌", "&7弃牌只输底注，加注要再押两倍底注", "", "&7比大小：各自底牌 + 公共牌里挑最好的五张", "&7庄家要有一对 4 以上才算够牌，否则直接赔底注")
         )
      );
      var5.setItem(
         4,
         WheelGui.item(
            Material.SUNFLOWER,
            "&6&l德州扑克",
            List.of(
               "&7你的金币：&f" + WheelGui.fmt(var0.eco().balance(var1)),
               "&7我的积分：&e" + Points.fmt(var0.points() == null ? 0L : var0.points().get(var1.getUniqueId())),
               "&7当前底注：&e" + var6,
               "&7加注后总共要押：&e" + var6 * 3,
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

      var5.setItem(22, WheelGui.item(Material.GOLD_INGOT, "&6&l入座发牌", List.of("&7先押底注 &e" + var6 + " &7金币", "", "&8看完牌再决定加不加")));
      var5.setItem(26, WheelGui.item(Material.PAPER, "&7赔率表", payTableLore(var6)));
      var1.openInventory(var5);
   }

   static List<String> payTableLore(int var0) {
      ArrayList var1 = new ArrayList();
      var1.add("&7赢：净赚 &e2 倍底注 &7+ 牌型奖励");
      var1.add("&7庄家不够牌：退还全部押注 + 牌型奖励");
      var1.add("&7和局：退还全部押注");
      var1.add("");
      var1.add("&7牌型奖励（按底注倍数）：");

      for (int var2 = 9; var2 >= 4; var2--) {
         int var3 = PokerTable.antePaysByCategory(var2);
         if (var3 > 0) {
            var1.add("&7· " + PokerTable.CATEGORY_NAME[var2] + " &e" + var3 + ":1");
         }
      }

      var1.add("&7· 顺子及以下 &8无");
      var1.add("");
      var1.add("&8底注 " + var0 + " 时，皇家同花顺奖励 " + var0 * PokerTable.antePaysByCategory(9) + " 金币");
      return var1;
   }

   public static void openTurn(MineVegasCasinoPlugin var0, Player var1, PokerTask var2) {
      PokerGui.Holder var3 = new PokerGui.Holder(var2.machine(), var2);
      Inventory var4 = Bukkit.createInventory(var3, 27, Msg.c("&8你的牌 · " + var2.machine().name));
      var3.bind(var4);
      WheelGui.fillDark(var4);
      ArrayList var5 = new ArrayList();
      var5.add("&7你的底牌：" + hand(var2.playerCards()));
      var5.add("&7现在能成的牌型：&e" + PokerTable.categoryName(var2.playerScore()));
      var5.add("");
      var5.add("&7公共牌：" + board(var2));
      var5.add("");
      var5.add("&7底注：&e" + var2.ante() + " &7金币（已扣）");
      var5.add("&7加注：再押 &e" + var2.callCost() + " &7金币");
      var4.setItem(4, WheelGui.item(Material.PAPER, "&6&l你的牌", var5));
      boolean var6 = var2.canCall();
      boolean var7 = var0.eco().has(var1, var2.callCost());
      ArrayList var8 = new ArrayList();
      var8.add("&7再押 &e" + var2.callCost() + " &7金币，翻完五张公共牌");
      var8.add("&7赢了净赚 &e" + var2.ante() * 2 + " &7金币 + 牌型奖励");
      var8.add("&7庄家不够牌就退还全部押注");
      var8.add("");
      var8.add(var7 ? "&7加注后这一局总共押 &e" + var2.totalStake() : "&c金币不够，只能弃牌");
      var4.setItem(11, WheelGui.item(var6 && var7 ? Material.LIME_CONCRETE : Material.GRAY_CONCRETE, var6 && var7 ? "&a&l加注" : "&8加注", var8));
      var4.setItem(13, WheelGui.item(Material.RED_CONCRETE, "&c&l弃牌", List.of("&7不要这把了", "&7只损失已经押的底注 &e" + var2.ante() + " &7金币")));
      var4.setItem(15, WheelGui.item(Material.BOOK, "&7赔率表", payTableLore(var2.ante())));
      var4.setItem(8, WheelGui.item(Material.BARRIER, "&7收起界面", List.of("&7牌还在桌上，右键桌子可以再打开", "&730 秒不操作会自动弃牌")));
      var4.setItem(26, WheelGui.item(Material.CLOCK, "&7限时 &f30 &7秒", List.of("&7点加注 / 弃牌继续", "&8超时按弃牌处理")));
      var1.openInventory(var4);
   }

   static String hand(int[] var0) {
      return BlackjackTable.cardName(var0[0]) + " &7" + BlackjackTable.cardName(var0[1]);
   }

   static String board(PokerTask var0) {
      StringBuilder var1 = new StringBuilder();
      int var2 = var0.boardCount();

      for (int var3 = 0; var3 < 5; var3++) {
         if (var3 > 0) {
            var1.append(" &8");
         }

         var1.append(var3 < var2 ? BlackjackTable.cardName(var0.boardCards()[var3]) : "&8■");
      }

      return var1.toString();
   }

   public static final class Holder implements InventoryHolder {
      public final Machine machine;
      public final PokerTask task;
      private Inventory inv;

      Holder(Machine var1, PokerTask var2) {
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
