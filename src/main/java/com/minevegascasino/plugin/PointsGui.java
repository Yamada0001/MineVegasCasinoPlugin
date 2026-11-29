package com.minevegascasino.plugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

public final class PointsGui {
   static final int[] ITEM_SLOTS = itemSlots();
   private static final int SLOT_BALANCE = 4;
   private static final int SLOT_FOOTER = 48;
   private static final int SLOT_CLOSE = 49;

   private PointsGui() {
   }

   private static int[] itemSlots() {
      int[] var0 = new int[21];
      int var1 = 0;

      for (int var2 = 0; var2 < 3; var2++) {
         int var3 = 10 + var2 * 9;

         for (int var4 = 0; var4 < 7 && var1 < var0.length; var4++) {
            var0[var1++] = var3 + var4;
         }
      }

      return var0;
   }

   public static void open(MineVegasCasinoPlugin var0, Player var1) {
      Shop var2 = var0.shop();
      PointsGui.Holder var3 = new PointsGui.Holder();
      Inventory var4 = Bukkit.createInventory(var3, 54, Msg.c(var2.title()));
      var3.bind(var4);
      WheelGui.fillDark(var4);
      var4.setItem(4, balance(var0, var1));
      List var5 = var2.items();

      for (int var6 = 0; var6 < var5.size() && var6 < ITEM_SLOTS.length; var6++) {
         Shop.Item var7 = (Shop.Item)var5.get(var6);
         int var8 = ITEM_SLOTS[var6];
         var4.setItem(var8, button(var0, var1, var7));
         var3.slots.put(var8, var7);
      }

      var4.setItem(
         48,
         WheelGui.item(
            Material.BOOK, "&e怎么攒积分", List.of(var2.footer(), "", "&7每消费 &f" + Math.max(1, var0.cfg().pointsPer) + " &7金币得 &f1 &7积分", "&7六类机器都算，退款局不算")
         )
      );
      var4.setItem(49, WheelGui.item(Material.BARRIER, "&c关闭", List.of()));
      var1.openInventory(var4);
   }

   private static ItemStack balance(MineVegasCasinoPlugin var0, Player var1) {
      Points var2 = var0.points();
      long var3 = var2.get(var1.getUniqueId());
      long var5 = var2.spentOf(var1.getUniqueId());
      long var7 = var2.redeemedOf(var1.getUniqueId());
      return WheelGui.item(
         Material.SUNFLOWER,
         "&6&l我的积分 &f" + Points.fmt(var3),
         List.of(
            "&7当前积分：&e" + Points.fmt(var3),
            "&7累计消费：&f" + Points.fmt(var5) + " &7金币",
            "&7累计兑换：&f" + Points.fmt(var7) + " &7积分",
            "",
            "&8消费 " + Math.max(1, var0.cfg().pointsPer) + " 金币 = 1 积分"
         )
      );
   }

   static ItemStack button(MineVegasCasinoPlugin var0, Player var1, Shop.Item var2) {
      long var3 = var0.points().get(var1.getUniqueId());
      boolean var5 = var3 >= var2.cost;
      ArrayList var6 = new ArrayList(var2.lore.size() + 4);
      var6.addAll(var2.lore);
      if (!var2.lore.isEmpty()) {
         var6.add("");
      }

      if (var5) {
         var6.add("&7价格：&e" + Points.fmt(var2.cost) + " &7积分");
         var6.add("&a▶ 点击兑换");
      } else {
         var6.add("&7价格：&c" + Points.fmt(var2.cost) + " &7积分");
         var6.add("&c还差 &f" + Points.fmt(var2.cost - var3) + " &c积分");
      }

      return Shop.icon(var2, var6);
   }

   public static void buy(MineVegasCasinoPlugin var0, Player var1, Shop.Item var2) {
      Points var3 = var0.points();
      long var4 = var3.get(var1.getUniqueId());
      if (var4 < var2.cost) {
         var0.msg().send(var1, "&c积分不够：这件要 &e" + Points.fmt(var2.cost) + " &c分，你现在有 &e" + Points.fmt(var4) + " &c分。");
         var1.playSound(var1.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6F, 0.7F);
      } else if (!var3.redeem(var1.getUniqueId(), var2.cost, "兑换 " + plain(var2.label()))) {
         var0.msg().send(var1, "&c兑换失败，请稍后再试。");
      } else {
         boolean var6;
         try {
            var6 = deliver(var0, var1, var2);
         } catch (Throwable var8) {
            var6 = false;
            var0.getLogger().log(Level.SEVERE, "[兑换失败] " + var1.getName() + " 兑换 " + var2.id, var8);
         }

         if (!var6) {
            var3.refund(var1.getUniqueId(), var1.getName(), var2.cost, "兑换失败退款：" + plain(var2.label()));
            var0.msg().send(var1, "&c兑换没成功，&e" + Points.fmt(var2.cost) + " &c积分已退回。");
         } else {
            var0.msg()
               .send(var1, "&a兑换成功：&f" + var2.label() + " &7（-&e" + Points.fmt(var2.cost) + " &7积分，剩 &e" + Points.fmt(var3.get(var1.getUniqueId())) + "&7）");
            var1.playSound(var1.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7F, 1.4F);
            open(var0, var1);
         }
      }
   }

   private static boolean deliver(MineVegasCasinoPlugin var0, Player var1, Shop.Item var2) {
      boolean var3 = false;
      ItemStack var4 = var2.reward();
      if (var4 != null) {
         give(var1, var4);
         var3 = true;
      }

      for (String var6 : var2.commands) {
         String var7 = var6.replace("{player}", var1.getName());
         Bukkit.dispatchCommand(Bukkit.getConsoleSender(), var7);
         var3 = true;
      }

      if (!var3) {
         var0.getLogger().warning("[兑换] 商品 " + var2.id + " 既没给物品也没命令，等于白扣分");
      }

      return var3;
   }

   private static void give(Player var0, ItemStack var1) {
      HashMap<Integer, ItemStack> var2 = var0.getInventory().addItem(var1);

      for (ItemStack var4 : var2.values()) {
         var0.getWorld().dropItemNaturally(var0.getLocation(), var4);
      }
   }

   static String plain(String var0) {
      return var0 == null ? "" : ChatColor.stripColor(Msg.c(var0));
   }

   public static final class Holder implements InventoryHolder {
      final Map<Integer, Shop.Item> slots = new LinkedHashMap<>();
      private Inventory inv;

      void bind(Inventory var1) {
         this.inv = var1;
      }

      @Override
      public Inventory getInventory() {
         return this.inv;
      }
   }
}
