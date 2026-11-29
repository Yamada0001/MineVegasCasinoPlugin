package com.minevegascasino.plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

public final class ShopEdit {
   private static final int SLOT_CLOSE_A = 0;
   private static final int SLOT_INFO = 4;
   private static final int SLOT_RELOAD = 8;
   private static final int SLOT_PREVIEW = 45;
   private static final int SLOT_CLOSE_B = 49;
   private static final int ITEM_BACK = 0;
   private static final int ITEM_PREVIEW = 4;
   private static final int ITEM_CLOSE = 8;
   private static final int ITEM_COST = 19;
   private static final int ITEM_NAME = 20;
   private static final int ITEM_LORE = 21;
   private static final int ITEM_AMOUNT = 22;
   private static final int ITEM_SWAP = 23;
   private static final int ITEM_COMMANDS = 24;
   private static final int ITEM_UP = 39;
   private static final int ITEM_DOWN = 41;
   private static final int ITEM_DELETE = 43;
   private static final long DELETE_WINDOW_MS = 5000L;
   private static final Map<UUID, ShopEdit.DeleteAsk> DELETE = new ConcurrentHashMap<>();

   private ShopEdit() {
   }

   public static void openList(MineVegasCasinoPlugin var0, Player var1) {
      Shop var2 = var0.shop();
      ShopEdit.ListHolder var3 = new ShopEdit.ListHolder();
      Inventory var4 = Bukkit.createInventory(var3, 54, Msg.c("&8积分商店 · 编辑"));
      var3.bind(var4);
      ItemStack var5 = WheelGui.item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());

      for (int var6 = 0; var6 < 54; var6++) {
         var4.setItem(var6, var5);
      }

      List var9 = var2.items();

      for (int var7 = 0; var7 < PointsGui.ITEM_SLOTS.length; var7++) {
         int var8 = PointsGui.ITEM_SLOTS[var7];
         if (var7 < var9.size()) {
            var4.setItem(var8, productButton((Shop.Item)var9.get(var7)));
         } else {
            var4.setItem(var8, emptyButton(var7 + 1));
         }
      }

      ArrayList var10 = new ArrayList<>(
         List.of(
            "&f1. &7把要卖的东西拿在光标上",
            "&8   （背包里点一下捡起来，或拿在主手）",
            "&f2. &7点一个绿框空位 → 立刻上架",
            "&f3. &7点商品改价格 / 名字 / 数量 / 说明",
            "",
            "&7物品按原样保存，不用记 ID",
            "&8CraftEngine、MythicMobs、带 NBT 的都行",
            "",
            "&7改动即时写盘，玩家不用重连",
            "&7右键商品 = 换成光标上这件",
            "",
            "&7当前商品：&f" + var9.size() + " &7/ &f21"
         )
      );
      var4.setItem(4, WheelGui.item(Material.WRITABLE_BOOK, "&e怎么上架", var10));
      var4.setItem(8, WheelGui.item(Material.CLOCK, "&e重新读取 shop.yml", List.of("&7手改过文件后点这里", "&8未保存的编辑会以文件为准")));
      var4.setItem(45, WheelGui.item(Material.ENDER_EYE, "&e预览玩家界面", List.of("&7用你自己的余额看一眼")));
      var4.setItem(0, WheelGui.item(Material.BARRIER, "&c关闭", List.of()));
      var4.setItem(49, WheelGui.item(Material.BARRIER, "&c关闭", List.of()));
      var1.openInventory(var4);
   }

   private static ItemStack productButton(Shop.Item var0) {
      ArrayList var1 = new ArrayList();
      var1.add("&8ID：" + var0.id);
      var1.add("&7价格：&e" + Points.fmt(var0.cost) + " &7积分");
      var1.add("&7每次给：&f×" + var0.amount());
      if (var0.custom()) {
         var1.add("&7来源：&a自定义物品原件");
      } else if (var0.give != null) {
         var1.add("&7来源：&f" + var0.give.name() + " ×" + var0.giveAmount);
      }

      if (!var0.commands.isEmpty()) {
         var1.add("&7附带命令：&f" + var0.commands.size() + " 条");
      }

      var1.add("");
      var1.add("&e▶ 左键编辑");
      var1.add("&e▶ 右键换成手上的物品");
      return Shop.icon(var0, var1);
   }

   private static ItemStack emptyButton(int var0) {
      return WheelGui.item(Material.LIME_STAINED_GLASS_PANE, "&a空位 &8#" + var0, List.of("&7把物品拿在光标上点这里", "&7就能上架"));
   }

   public static void openItem(MineVegasCasinoPlugin var0, Player var1, int var2) {
      Shop var3 = var0.shop();
      if (var2 >= 0 && var2 < var3.items().size()) {
         Shop.Item var4 = var3.items().get(var2);
         ShopEdit.ItemHolder var5 = new ShopEdit.ItemHolder(var2);
         Inventory var6 = Bukkit.createInventory(var5, 54, Msg.c("&8商品编辑 · " + var4.id));
         var5.bind(var6);
         ItemStack var7 = WheelGui.item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());

         for (int var8 = 0; var8 < 54; var8++) {
            var6.setItem(var8, var7);
         }

         var6.setItem(4, Shop.icon(var4, List.of("", "&8这一格就是玩家看到的样子")));
         var6.setItem(19, WheelGui.item(Material.GOLD_INGOT, "&e价格 &f" + Points.fmt(var4.cost) + " &7积分", List.of("&7左键改成别的数字")));
         var6.setItem(
            20, WheelGui.item(Material.NAME_TAG, "&e显示名", List.of("&7当前：&f" + (var4.name.isBlank() ? "用物品自带的名字" : var4.name), "&7左键改；输入 &f- &7恢复物品原名"))
         );
         var6.setItem(21, WheelGui.item(Material.BOOK, "&e说明 &7(" + var4.lore.size() + " 行)", List.of("&7左键追加一行", "&7输入 &f- &7清空全部")));
         int var12 = var4.custom() ? Math.max(1, Math.min(64, var4.stack.getMaxStackSize())) : 64;
         var6.setItem(22, WheelGui.item(Material.HOPPER, "&e每次给 &f×" + var4.amount(), List.of("&7左键改数量（1~" + var12 + "）")));
         var6.setItem(23, WheelGui.item(Material.ITEM_FRAME, "&e换成手上的物品", List.of("&7把新物品拿在光标上或主手", "&7点这里替换（发放内容跟着换）")));
         ArrayList var9 = new ArrayList();
         if (var4.commands.isEmpty()) {
            var9.add("&7当前没有命令");
         } else {
            for (int var10 = 0; var10 < var4.commands.size() && var10 < 8; var10++) {
               var9.add("&8· &f" + var4.commands.get(var10));
            }

            if (var4.commands.size() > 8) {
               var9.add("&8… 还有 " + (var4.commands.size() - 8) + " 条");
            }
         }

         var9.add("");
         var9.add("&7左键追加一条，右键清空");
         var6.setItem(24, WheelGui.item(Material.COMMAND_BLOCK, "&e发货命令 &7(" + var4.commands.size() + " 条)", var9));
         var6.setItem(39, WheelGui.item(Material.ARROW, "&e前移", List.of("&7和前一格换位置")));
         var6.setItem(41, WheelGui.item(Material.ARROW, "&e后移", List.of("&7和后一格换位置")));
         ShopEdit.DeleteAsk var13 = DELETE.get(var1.getUniqueId());
         boolean var11 = var13 != null && var13.index == var2 && System.currentTimeMillis() - var13.at <= 5000L;
         var6.setItem(
            43,
            var11
               ? WheelGui.item(Material.RED_STAINED_GLASS_PANE, "&c&l再点一次确认删除", List.of("&7这一下就真删了，5 秒内有效"))
               : WheelGui.item(Material.LAVA_BUCKET, "&c删除这个商品", List.of("&7点了还要再确认一次"))
         );
         var6.setItem(0, WheelGui.item(Material.ARROW, "&e返回列表", List.of()));
         var6.setItem(8, WheelGui.item(Material.BARRIER, "&c关闭", List.of()));
         var1.openInventory(var6);
      } else {
         openList(var0, var1);
      }
   }

   public static void clickList(MineVegasCasinoPlugin var0, Player var1, InventoryClickEvent var2, Inventory var3, ShopEdit.ListHolder var4) {
      var2.setCancelled(true);
      if (var2.getClickedInventory() == var3) {
         int var5 = var2.getRawSlot();
         if (var5 == 0 || var5 == 49) {
            var1.closeInventory();
         } else if (var5 == 8) {
            var0.reloadShop();
            var1.playSound(var1.getLocation(), Sound.UI_BUTTON_CLICK, 0.6F, 1.4F);
            var0.msg().send(var1, "&a已重新读取 shop.yml，现在 " + var0.shop().items().size() + " 个商品。");
            reopen(var0, var1, () -> openList(var0, var1));
         } else if (var5 == 45) {
            reopen(var0, var1, () -> PointsGui.open(var0, var1));
         } else {
            int var6 = indexOf(var5);
            if (var6 >= 0) {
               Shop var7 = var0.shop();
               Shop.Item var8 = var6 < var7.items().size() ? var7.items().get(var6) : null;
               ItemStack var9 = source(var1, var2);
               if (var8 != null) {
                  ClickType var13 = var2.getClick();
                  ItemStack var14 = cursor(var2);
                  if (var14 != null && (var13 == ClickType.RIGHT || var13 == ClickType.SHIFT_RIGHT)) {
                     var8.setStack(var14);
                     boolean var15 = var7.save(var0);
                     var0.msg().send(var1, "&a已把 &f" + var8.id + "&a 换成 &f" + var14.getType().name() + "&a。" + (var15 ? "" : " &c写文件失败，看控制台"));
                     reopen(var0, var1, () -> openItem(var0, var1, var6));
                  } else {
                     reopen(var0, var1, () -> openItem(var0, var1, var6));
                  }
               } else if (var9 == null) {
                  var0.msg().send(var1, "&c先把要卖的东西拿在光标上（背包里点一下捡起），再点这个空位。");
                  var1.playSound(var1.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6F, 0.7F);
               } else if (var7.items().size() >= 21) {
                  var0.msg().send(var1, "&c商品已满 21 个，先删一个再加。");
               } else {
                  Shop.Item var10 = var7.addStack(var9, 100L);
                  boolean var11 = var7.save(var0);
                  var0.msg().send(var1, "&a已上架 &f" + var10.id + "&a（默认 100 分，点进去改价格）" + (var11 ? "" : " &c—— 但写文件失败，看控制台"));
                  var1.playSound(var1.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.6F, 1.6F);
                  int var12 = var7.items().indexOf(var10);
                  reopen(var0, var1, () -> openItem(var0, var1, var12));
               }
            }
         }
      }
   }

   public static void clickItem(MineVegasCasinoPlugin var0, Player var1, InventoryClickEvent var2, Inventory var3, ShopEdit.ItemHolder var4) {
      var2.setCancelled(true);
      if (var2.getClickedInventory() == var3) {
         Shop var5 = var0.shop();
         int var6 = var4.index;
         if (var6 >= 0 && var6 < var5.items().size()) {
            Shop.Item var7 = var5.items().get(var6);
            int var8 = var2.getRawSlot();
            ClickType var9 = var2.getClick();
            switch (var8) {
               case 0:
                  reopen(var0, var1, () -> openList(var0, var1));
               case 1:
               case 2:
               case 3:
               case 4:
               case 5:
               case 6:
               case 7:
               case 9:
               case 10:
               case 11:
               case 12:
               case 13:
               case 14:
               case 15:
               case 16:
               case 17:
               case 18:
               case 25:
               case 26:
               case 27:
               case 28:
               case 29:
               case 30:
               case 31:
               case 32:
               case 33:
               case 34:
               case 35:
               case 36:
               case 37:
               case 38:
               case 40:
               case 42:
               default:
                  break;
               case 8:
                  var1.closeInventory();
                  break;
               case 19:
                  askCost(var0, var1, var6);
                  break;
               case 20:
                  askName(var0, var1, var6);
                  break;
               case 21:
                  askLore(var0, var1, var6);
                  break;
               case 22:
                  askAmount(var0, var1, var6);
                  break;
               case 23:
                  ItemStack var14 = source(var1, var2);
                  if (var14 == null) {
                     var0.msg().send(var1, "&c把新物品拿在光标上（或主手）再点这里。");
                     return;
                  }

                  var7.setStack(var14);
                  boolean var15 = var5.save(var0);
                  var0.msg().send(var1, "&a已换成 &f" + var14.getType().name() + "&a，每次给 ×" + var7.amount() + (var15 ? "" : " &c（写文件失败）"));
                  reopenItem(var0, var1, var6);
                  break;
               case 24:
                  if (var9 != ClickType.RIGHT && var9 != ClickType.SHIFT_RIGHT) {
                     askCommand(var0, var1, var6);
                  } else {
                     var7.commands.clear();
                     boolean var13 = var5.save(var0);
                     var0.msg().send(var1, "&a已清空这个商品的发货命令。" + (var13 ? "" : " &c（写文件失败）"));
                     reopenItem(var0, var1, var6);
                  }
                  break;
               case 39:
                  var5.move(var6, -1);
                  var5.save(var0);
                  reopen(var0, var1, () -> openList(var0, var1));
                  break;
               case 41:
                  var5.move(var6, 1);
                  var5.save(var0);
                  reopen(var0, var1, () -> openList(var0, var1));
                  break;
               case 43:
                  ShopEdit.DeleteAsk var10 = DELETE.get(var1.getUniqueId());
                  if (var10 != null && var10.index == var6 && System.currentTimeMillis() - var10.at <= 5000L) {
                     DELETE.remove(var1.getUniqueId());
                     String var11 = var7.id;
                     var5.remove(var6);
                     boolean var12 = var5.save(var0);
                     var0.msg().send(var1, "&c已删除 &f" + var11 + "&c。" + (var12 ? "" : " &c（写文件失败）"));
                     reopen(var0, var1, () -> openList(var0, var1));
                  } else {
                     DELETE.put(var1.getUniqueId(), new ShopEdit.DeleteAsk(var6, System.currentTimeMillis()));
                     var0.msg().send(var1, "&e再点一次那个红色格子就真删了（5 秒内有效）。");
                     reopenItem(var0, var1, var6);
                  }
            }
         } else {
            reopen(var0, var1, () -> openList(var0, var1));
         }
      }
   }

   private static void askCost(MineVegasCasinoPlugin var0, Player var1, int var2) {
      Shop var3 = var0.shop();
      var0.chat().ask(var1, "&e这件现在卖 &f" + Points.fmt(var3.items().get(var2).cost) + " &e分，输入新的价格（整数）：", var4 -> {
         long var5;
         try {
            var5 = Long.parseLong(var4.replace(",", "").trim());
         } catch (NumberFormatException var9) {
            var0.msg().send(var1, "&c不是整数，价格没改。");
            reopenItem(var0, var1, var2);
            return;
         }

         if (var5 > 0L && var5 <= 100000000L) {
            Shop.Item var7 = itemAt(var0, var2);
            if (var7 == null) {
               openList(var0, var1);
            } else {
               var7.cost = var5;
               boolean var8 = var3.save(var0);
               var0.msg().send(var1, "&a价格改成 &e" + Points.fmt(var5) + " &a积分。" + (var8 ? "" : " &c（写文件失败）"));
               reopenItem(var0, var1, var2);
            }
         } else {
            var0.msg().send(var1, "&c价格要在 1 ~ 100000000 之间。");
            reopenItem(var0, var1, var2);
         }
      });
   }

   private static void askName(MineVegasCasinoPlugin var0, Player var1, int var2) {
      var0.chat().ask(var1, "&e输入新的显示名（可以用 & 颜色码，输入 &f- &e恢复物品原名）：", var3 -> {
         Shop var4 = var0.shop();
         Shop.Item var5 = itemAt(var0, var2);
         if (var5 == null) {
            openList(var0, var1);
         } else {
            var5.name = var3.equals("-") ? "" : var3;
            boolean var6 = var4.save(var0);
            var0.msg().send(var1, "&a名字已更新。" + (var6 ? "" : " &c（写文件失败）"));
            reopenItem(var0, var1, var2);
         }
      });
   }

   private static void askLore(MineVegasCasinoPlugin var0, Player var1, int var2) {
      var0.chat().ask(var1, "&e输入要追加的一行说明（输入 &f- &e清空全部）：", var3 -> {
         Shop var4 = var0.shop();
         Shop.Item var5 = itemAt(var0, var2);
         if (var5 == null) {
            openList(var0, var1);
         } else {
            if (var3.equals("-")) {
               var5.lore.clear();
            } else {
               if (var5.lore.size() >= 12) {
                  var0.msg().send(var1, "&c说明最多 12 行，先用 &f- &c清空再加。");
                  reopenItem(var0, var1, var2);
                  return;
               }

               var5.lore.add(var3);
            }

            boolean var6 = var4.save(var0);
            var0.msg().send(var1, "&a说明已更新，现在 " + var5.lore.size() + " 行。" + (var6 ? "" : " &c（写文件失败）"));
            reopenItem(var0, var1, var2);
         }
      });
   }

   private static void askAmount(MineVegasCasinoPlugin var0, Player var1, int var2) {
      Shop.Item var3 = itemAt(var0, var2);
      int var4 = var3 == null ? 64 : (var3.custom() ? Math.max(1, Math.min(64, var3.stack.getMaxStackSize())) : 64);
      var0.chat().ask(var1, "&e输入每次兑换给几个（1~" + var4 + " 的整数）：", var4x -> {
         Shop var5 = var0.shop();
         Shop.Item var6 = itemAt(var0, var2);
         if (var6 == null) {
            openList(var0, var1);
         } else {
            int var7;
            try {
               var7 = Integer.parseInt(var4x.trim());
            } catch (NumberFormatException var9) {
               var0.msg().send(var1, "&c不是整数，数量没改。");
               reopenItem(var0, var1, var2);
               return;
            }

            if (var7 >= 1 && var7 <= var4) {
               var6.setAmount(var7);
               boolean var8 = var5.save(var0);
               var0.msg().send(var1, "&a每次给 &f×" + var6.amount() + "&a。" + (var8 ? "" : " &c（写文件失败）"));
               reopenItem(var0, var1, var2);
            } else {
               var0.msg().send(var1, "&c数量要在 1~" + var4 + " 之间。");
               reopenItem(var0, var1, var2);
            }
         }
      });
   }

   private static void askCommand(MineVegasCasinoPlugin var0, Player var1, int var2) {
      var0.chat().ask(var1, "&e输入一条控制台命令（不用带 /，{player} 会替换成玩家名）：", var3 -> {
         Shop var4 = var0.shop();
         Shop.Item var5 = itemAt(var0, var2);
         if (var5 == null) {
            openList(var0, var1);
         } else {
            String var6 = var3.trim();

            while (var6.startsWith("/")) {
               var6 = var6.substring(1).trim();
            }

            if (var6.isEmpty()) {
               var0.msg().send(var1, "&c命令是空的，没加。");
               reopenItem(var0, var1, var2);
            } else if (var5.commands.size() >= 10) {
               var0.msg().send(var1, "&c一个商品最多 10 条命令。");
               reopenItem(var0, var1, var2);
            } else {
               var5.commands.add(var6);
               boolean var7 = var4.save(var0);
               var0.msg().send(var1, "&a已加命令：&f" + var6 + (var7 ? "" : " &c（写文件失败）"));
               reopenItem(var0, var1, var2);
            }
         }
      });
   }

   private static Shop.Item itemAt(MineVegasCasinoPlugin var0, int var1) {
      Shop var2 = var0.shop();
      return var1 >= 0 && var1 < var2.items().size() ? var2.items().get(var1) : null;
   }

   static ItemStack source(Player var0, InventoryClickEvent var1) {
      ItemStack var2 = var1 == null ? null : var1.getCursor();
      if (var2 != null && !var2.getType().isAir() && var2.getAmount() > 0) {
         return var2.clone();
      }

      ItemStack var3 = var0.getInventory().getItemInMainHand();
      return var3.getType() != Material.AIR && var3.getAmount() > 0 ? var3.clone() : null;
   }

   private static ItemStack cursor(InventoryClickEvent var0) {
      ItemStack var1 = var0 == null ? null : var0.getCursor();
      return var1 != null && !var1.getType().isAir() && var1.getAmount() > 0 ? var1.clone() : null;
   }

   private static int indexOf(int var0) {
      for (int var1 = 0; var1 < PointsGui.ITEM_SLOTS.length; var1++) {
         if (PointsGui.ITEM_SLOTS[var1] == var0) {
            return var1;
         }
      }

      return -1;
   }

   private static void reopen(MineVegasCasinoPlugin var0, Player var1, Runnable var2) {
      Sched.player(var0, var1, var2);
   }

   private static void reopenItem(MineVegasCasinoPlugin var0, Player var1, int var2) {
      Shop var3 = var0.shop();
      if (var3.items().isEmpty()) {
         reopen(var0, var1, () -> openList(var0, var1));
      } else {
         int var4 = Math.max(0, Math.min(var3.items().size() - 1, var2));
         reopen(var0, var1, () -> openItem(var0, var1, var4));
      }
   }

   private static final class DeleteAsk {
      final int index;
      final long at;

      DeleteAsk(int var1, long var2) {
         this.index = var1;
         this.at = var2;
      }
   }

   public static final class ItemHolder implements InventoryHolder {
      final int index;
      private Inventory inv;

      ItemHolder(int var1) {
         this.index = var1;
      }

      void bind(Inventory var1) {
         this.inv = var1;
      }

      @Override
      public Inventory getInventory() {
         return this.inv;
      }
   }

   public static final class ListHolder implements InventoryHolder {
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
