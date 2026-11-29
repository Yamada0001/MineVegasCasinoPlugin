package com.minevegascasino.plugin;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

public final class RankGui {
   public static final int ENTRY_SLOT = 7;
   private static final int ROW_A = 20;
   private static final int ROW_B = 29;

   private RankGui() {
   }

   public static void addEntry(MineVegasCasinoPlugin var0, Inventory var1, Machine var2) {
      if (var0.cfg().rankEnabled) {
         var1.setItem(7, entry(var0, var2));
      }
   }

   public static ItemStack entry(MineVegasCasinoPlugin var0, Machine var1) {
      SlotConfig var2 = var0.cfg();
      Ranking var3 = var0.rank();
      List var4 = rows(var0, var1);
      ArrayList var5 = new ArrayList(var2.rankSize + 4);
      if (var4.isEmpty()) {
         var5.add(var2.rankNoData);
         var5.add("&8第一个上桌的就是榜首");
      } else {
         var5.add("&7累计投入（金币）前 &f" + var2.rankSize + " &7位");
         var5.addAll(lines(var4, var2.rankSize));
         var5.add("");
         var5.add("&7共 &f" + (var3 == null ? var4.size() : var3.size(var1)) + " &7人上榜");
      }

      var5.add("");
      var5.add("&e▶ 点开看完整榜");
      return WheelGui.item(Material.GOLD_BLOCK, "&6&l豪客榜", var5);
   }

   public static void open(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      SlotConfig var3 = var0.cfg();
      RankGui.Holder var4 = new RankGui.Holder(var2);
      Inventory var5 = Bukkit.createInventory(var4, 54, Msg.c("&8豪客榜 · " + var2.name));
      var4.bind(var5);
      WheelGui.fillDark(var5);
      long var6 = Math.round(var2.moneyIn);
      List var8 = rows(var0, var2);
      var5.setItem(
         4,
         WheelGui.item(
            Material.SUNFLOWER,
            "&6&l" + var2.name + " · 豪客榜",
            List.of(
               "&7累计投入：&e" + MachineManager.fmt(var6) + " &7金币",
               "&7累计派出：&f" + MachineManager.fmt(Math.round(var2.moneyOut)) + " &7金币",
               "&7开过：&f" + var2.spins + " &7局",
               "&8榜按这台机器真正结算掉的下注累计，退款局不算"
            )
         )
      );

      for (int var9 = 0; var9 < var8.size() && var9 < var3.rankSize; var9++) {
         Ranking.Row var10 = (Ranking.Row)var8.get(var9);
         double var11 = var6 > 0L ? var10.in * 100.0 / var6 : 0.0;
         int var13 = var9 < 5 ? 20 + var9 : 29 + (var9 - 5);
         var5.setItem(
            var13,
            WheelGui.item(
               icon(var9),
               (var9 < 3 ? "&6&l#" : "&f&l#") + var10.rank + " &f" + var10.name,
               List.of(
                  "&7累计投入：&e" + MachineManager.fmt(var10.in) + " &7金币",
                  "&7占本机：&f" + String.format("%.1f%%", var11),
                  "&8" + MachineManager.kindName(var2.kind) + " · " + var2.name
               )
            )
         );
      }

      var5.setItem(40, WheelGui.item(Material.ARROW, "&e返回", List.of("&7回到机器面板")));
      var5.setItem(44, WheelGui.item(Material.BARRIER, "&c关闭", List.of()));
      var1.openInventory(var5);
   }

   public static void backTo(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      switch (var2.kind) {
         case WHEEL:
            WheelGui.openPanel(var0, var1, var2);
            break;
         case DERBY:
            DerbyGui.open(var0, var1, var2);
            break;
         case PLINKO:
            PlinkoGui.open(var0, var1, var2);
            break;
         case ROULETTE:
            RouletteGui.open(var0, var1, var2);
            break;
         case POKER:
            PokerLobby.open(var0, var1, var2);
            break;
         case BLACKJACK:
            BlackjackTask var3 = var0.blackjackTask(var2);
            if (var3 != null && var3.playerId().equals(var1.getUniqueId())) {
               BlackjackGui.openTurn(var0, var1, var3);
            } else {
               BlackjackGui.open(var0, var1, var2);
            }
            break;
         default:
            SlotGui.openPanel(var0, var1, var2);
      }
   }

   private static List<Ranking.Row> rows(MineVegasCasinoPlugin var0, Machine var1) {
      Ranking var2 = var0.rank();
      return var2 == null ? List.of() : var2.top(var1, var0.cfg().rankSize);
   }

   static List<String> lines(List<Ranking.Row> var0, int var1) {
      ArrayList var2 = new ArrayList(Math.min(var1, var0.size()));

      for (int var3 = 0; var3 < var0.size() && var3 < var1; var3++) {
         Ranking.Row var4 = (Ranking.Row)var0.get(var3);
         var2.add(shade(var3) + var4.rank + " &f" + var4.name + " &8· " + shade(var3) + MachineManager.fmt(var4.in));
      }

      return var2;
   }

   private static String shade(int var0) {
      return switch (var0) {
         case 0 -> "&6";
         case 1 -> "&7";
         case 2 -> "&e";
         default -> "&8";
      };
   }

   private static Material icon(int var0) {
      return switch (var0) {
         case 0 -> Material.NETHER_STAR;
         case 1 -> Material.GOLD_BLOCK;
         case 2 -> Material.GOLD_INGOT;
         default -> Material.IRON_INGOT;
      };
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
