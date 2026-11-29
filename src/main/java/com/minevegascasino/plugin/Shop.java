package com.minevegascasino.plugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public final class Shop {
   public static final int MAX_ITEMS = 21;
   public static final long MAX_COST = 100000000L;
   private static final String HEADER = String.join(
      "\n",
      "# 积分兑换商店",
      "#",
      "# 推荐用游戏内界面改：/slot shop edit",
      "#   光标上拿着物品点空位 = 上架（物品原样保存，CraftEngine 之类的自定义物品也行）",
      "#   点已有商品 = 改价格 / 名字 / 说明 / 数量 / 发货命令 / 排序 / 删除",
      "#",
      "# 手改也可以，改完 /slot admin reload 生效：",
      "#   cost        需要多少积分（必须大于 0）",
      "#   item        自定义物品原件（界面写入的序列化数据，别手改）",
      "#   icon        图标材质（自定义物品自动用物品本身，忽略这一项）",
      "#   amount      图标显示数量（省略则用发放数量）",
      "#   name        显示名；留空则用物品自带的名字",
      "#   lore        说明文字",
      "#   give        原版物品（没有 item 时才用）",
      "#   give-amount 给几个（默认 1）",
      "#   commands    额外执行的控制台命令，{player} 会替换成玩家名",
      "#",
      "# 界面最多摆 21 个商品，多出来的不会显示。"
   );
   private String title = "&8积分兑换";
   private String footer = "&7积分来自机器消费，花得越多攒得越快";
   private final List<Shop.Item> items = new ArrayList<>();
   private final List<String> warnings = new ArrayList<>();

   public String title() {
      return this.title;
   }

   public String footer() {
      return this.footer;
   }

   public List<Shop.Item> items() {
      return this.items;
   }

   public List<String> warnings() {
      return this.warnings;
   }

   public boolean empty() {
      return this.items.isEmpty();
   }

   public Shop.Item byId(String var1) {
      for (Shop.Item var3 : this.items) {
         if (var3.id.equalsIgnoreCase(var1)) {
            return var3;
         }
      }

      return null;
   }

   Shop.Item addStack(ItemStack var1, long var2) {
      Shop.Item var4 = new Shop.Item(
         this.newId(var1.getType()),
         Math.max(1L, var2),
         var1.getType(),
         Math.max(1, Math.min(64, var1.getAmount())),
         "",
         new ArrayList<>(),
         null,
         0,
         new ArrayList<>(),
         null
      );
      var4.setStack(var1);
      this.items.add(var4);
      return var4;
   }

   String newId(Material var1) {
      String var2 = (var1 == null ? "item" : var1.name()).toLowerCase(Locale.ROOT);
      if (var2.length() > 28) {
         var2 = var2.substring(0, 28);
      }

      String var3 = var2;

      for (int var4 = 2; this.byId(var3) != null; var4++) {
         var3 = var2 + "_" + var4;
      }

      return var3;
   }

   void remove(int var1) {
      if (var1 >= 0 && var1 < this.items.size()) {
         this.items.remove(var1);
      }
   }

   void move(int var1, int var2) {
      int var3 = var1 + var2;
      if (var1 >= 0 && var1 < this.items.size() && var3 >= 0 && var3 < this.items.size()) {
         this.items.add(var3, this.items.remove(var1));
      }
   }

   boolean save(File var1) {
      YamlConfiguration var2 = new YamlConfiguration();
      var2.set("title", this.title);
      var2.set("footer", this.footer);

      for (Shop.Item var4 : this.items) {
         String var5 = "items." + var4.id;
         var2.set(var5 + ".cost", var4.cost);
         if (var4.stack != null) {
            var2.set(var5 + ".item", var4.stack.clone());
         } else {
            if (var4.give != null) {
               var2.set(var5 + ".give", var4.give.name());
               var2.set(var5 + ".give-amount", var4.giveAmount);
            }

            if (var4.icon != null) {
               var2.set(var5 + ".icon", var4.icon.name());
            }

            var2.set(var5 + ".amount", var4.iconAmount);
         }

         if (var4.name != null && !var4.name.isBlank()) {
            var2.set(var5 + ".name", var4.name);
         }

         if (!var4.lore.isEmpty()) {
            var2.set(var5 + ".lore", var4.lore);
         }

         if (!var4.commands.isEmpty()) {
            var2.set(var5 + ".commands", var4.commands);
         }
      }

      try {
         File var8 = var1.getParentFile();
         if (var8 != null && !var8.isDirectory() && !var8.mkdirs()) {
            return false;
         }

         Path var9 = new File(var1.getPath() + ".tmp").toPath();
         Files.writeString(var9, HEADER + "\n" + var2.saveToString(), StandardCharsets.UTF_8);

         try {
            Files.move(var9, var1.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
         } catch (IOException var6) {
            Files.move(var9, var1.toPath(), StandardCopyOption.REPLACE_EXISTING);
         }

         return true;
      } catch (IOException | RuntimeException var7) {
         return false;
      }
   }

   boolean save(MineVegasCasinoPlugin var1) {
      if (var1 == null) {
         return false;
      }

      if (!this.warnings.isEmpty()) {
         var1.getLogger().warning("[商店] shop.yml 读取时有 " + this.warnings.size() + " 条警告，本次保存会按已解析的商品重写文件；被跳过的条目不会保留");
      }

      boolean var2 = this.save(new File(var1.getDataFolder(), "shop.yml"));
      if (!var2) {
         var1.getLogger().warning("[商店] 写 shop.yml 失败，本次改动只在内存里（重启会丢）");
      }

      return var2;
   }

   void load(MineVegasCasinoPlugin var1, Logger var2) {
      File var3 = new File(var1.getDataFolder(), "shop.yml");
      if (!var3.isFile()) {
         try {
            var1.saveResource("shop.yml", false);
         } catch (RuntimeException var5) {
            var2.warning("没能释放默认 shop.yml：" + var5.getMessage());
         }
      }

      this.loadFile(var3, var2);
   }

   void loadFile(File var1, Logger var2) {
      this.warnings.clear();
      this.items.clear();
      if (!var1.isFile()) {
         this.warnings.add("找不到 shop.yml，兑换界面会是空的");
      } else {
         YamlConfiguration var3;
         try {
            var3 = YamlConfiguration.loadConfiguration(var1);
         } catch (RuntimeException var9) {
            this.warnings.add("shop.yml 读不出来（" + var9.getMessage() + "），兑换界面会是空的");
            return;
         }

         this.title = var3.getString("title", this.title);
         this.footer = var3.getString("footer", this.footer);
         ConfigurationSection var4 = var3.getConfigurationSection("items");
         if (var4 == null) {
            this.warnings.add("shop.yml 里没有 items 段，兑换界面会是空的");
         } else {
            for (String var6 : var4.getKeys(false)) {
               ConfigurationSection var7 = var4.getConfigurationSection(var6);
               if (var7 == null) {
                  this.warnings.add("items." + var6 + " 不是一段配置，已跳过");
               } else {
                  Shop.Item var8 = parse(var6, var7, this.warnings);
                  if (var8 != null) {
                     this.items.add(var8);
                  }
               }
            }

            if (this.items.size() > 21) {
               this.warnings.add("shop.yml 有 " + this.items.size() + " 个商品，界面只摆得下 21 个（多出来的不会显示）");
            }
         }
      }
   }

   static Shop.Item parse(String var0, ConfigurationSection var1, List<String> var2) {
      long var3 = var1.getLong("cost", 0L);
      if (var3 > 0L && var3 <= 100000000L) {
         ItemStack var5 = null;
         if (var1.get("item") != null) {
            try {
               var5 = var1.getItemStack("item");
            } catch (RuntimeException var13) {
               var2.add("items." + var0 + ".item 读不出来（" + var13.getMessage() + "），已跳过");
               return null;
            }

            if (var5 == null) {
               var2.add("items." + var0 + ".item 是空的，已跳过");
               return null;
            }

            if (var5.getAmount() <= 0) {
               var5.setAmount(1);
            }
         }

         Material var6 = var5 == null ? material(var1.getString("give"), null, "items." + var0 + ".give", var2) : null;
         int var7 = var5 != null ? 0 : Math.max(0, var1.getInt("give-amount", var1.getInt("amount", 1)));
         Material var8;
         int var9;
         if (var5 != null) {
            var8 = var5.getType();
            var9 = Math.max(1, Math.min(64, var1.getInt("amount", var5.getAmount())));
         } else {
            String var10 = var1.getString("icon");
            var8 = var10 != null && !var10.isBlank() ? material(var10, var6, "items." + var0 + ".icon", var2) : var6;
            if (!usable(var8)) {
               var2.add("items." + var0 + " 没有可用的图标（icon/give 都没写对），已跳过");
               return null;
            }

            var9 = Math.max(1, Math.min(64, var1.getInt("amount", Math.max(1, var7))));
         }

         ArrayList var14 = new ArrayList();

         for (String var12 : var1.getStringList("commands")) {
            if (var12 != null && !var12.isBlank()) {
               var14.add(var12.trim());
            }
         }

         if (var5 == null && var6 == null && var14.isEmpty()) {
            var2.add("items." + var0 + " 既没写 item/give 也没写 commands，兑换了什么也拿不到，已跳过");
            return null;
         } else {
            String var15 = var1.getString("name", var5 != null ? "" : var0);
            ArrayList var16 = new ArrayList<>(var1.getStringList("lore"));
            return new Shop.Item(var0, var3, var8, var9, var15, var16, var6, var7, var14, var5);
         }
      } else {
         var2.add("items." + var0 + " 的 cost 要在 1..100000000 之间，已跳过");
         return null;
      }
   }

   static boolean usable(Material var0) {
      if (var0 == null) {
         return false;
      }

      try {
         return var0.isItem();
      } catch (RuntimeException | LinkageError var2) {
         return true;
      }
   }

   static Material material(String var0, Material var1, String var2, List<String> var3) {
      if (var0 != null && !var0.isBlank()) {
         Material var4 = Material.matchMaterial(var0.trim().toUpperCase(Locale.ROOT));
         if (var4 == null) {
            var3.add(var2 + "=" + var0 + " 不是有效的材质名");
            return var1;
         } else {
            return var4;
         }
      } else {
         return var1;
      }
   }

   static ItemStack view(ItemStack var0, String var1, List<String> var2) {
      if (var0 == null) {
         return new ItemStack(Material.PAPER);
      }

      ItemStack var3 = var0.clone();
      ItemMeta var4 = var3.getItemMeta();
      if (var4 != null) {
         if (var1 != null && !var1.isBlank()) {
            var4.setDisplayName(Msg.c(var1));
         }

         if (var2 != null && !var2.isEmpty()) {
            ArrayList var5 = var4.hasLore() && var4.getLore() != null ? new ArrayList<>(var4.getLore()) : new ArrayList();
            if (!var5.isEmpty()) {
               var5.add("");
            }

            for (String var7 : var2) {
               var5.add(Msg.c(var7));
            }

            var4.setLore(var5);
         }

         var3.setItemMeta(var4);
      }

      return var3;
   }

   static ItemStack icon(Shop.Item var0, List<String> var1) {
      if (var0 == null) {
         return new ItemStack(Material.PAPER);
      } else {
         return var0.stack != null ? view(var0.stack, var0.name, var1) : WheelGui.item(var0.icon, var0.name, var1 == null ? List.of() : var1, var0.iconAmount);
      }
   }

   static boolean selfTest() {
      try {
         ItemStack var0 = new ItemStack(Material.PAPER, 3);
         ItemMeta var1 = var0.getItemMeta();
         if (var1 != null) {
            var1.setDisplayName("§e自检");
            var0.setItemMeta(var1);
         }

         YamlConfiguration var2 = new YamlConfiguration();
         var2.set("probe", var0);
         ItemStack var3 = var2.getItemStack("probe");
         return var3 != null && var3.getType() == Material.PAPER && var3.getAmount() == 3;
      } catch (Throwable var4) {
         return false;
      }
   }

   List<String> ids() {
      ArrayList var1 = new ArrayList(this.items.size());

      for (Shop.Item var3 : this.items) {
         var1.add(var3.id);
      }

      return var1;
   }

   public static final class Item {
      public String id;
      public long cost;
      public Material icon;
      public int iconAmount;
      public String name;
      public List<String> lore;
      public Material give;
      public int giveAmount;
      public List<String> commands;
      public ItemStack stack;

      Item(String var1, long var2, Material var4, int var5, String var6, List<String> var7, Material var8, int var9, List<String> var10, ItemStack var11) {
         this.id = var1;
         this.cost = var2;
         this.icon = var4;
         this.iconAmount = var5;
         this.name = var6 == null ? "" : var6;
         this.lore = var7 == null ? new ArrayList<>() : var7;
         this.give = var8;
         this.giveAmount = var9;
         this.commands = var10 == null ? new ArrayList<>() : var10;
         this.stack = var11;
      }

      public boolean custom() {
         return this.stack != null;
      }

      public boolean givesItem() {
         return this.stack != null || this.give != null && this.giveAmount > 0;
      }

      public boolean runsCommands() {
         return !this.commands.isEmpty();
      }

      public int amount() {
         return this.stack != null ? Math.max(1, this.stack.getAmount()) : Math.max(0, this.giveAmount);
      }

      public String label() {
         if (this.name != null && !this.name.isBlank()) {
            return this.name;
         } else if (this.stack != null) {
            ItemMeta var1 = this.stack.getItemMeta();
            return var1 != null && var1.hasDisplayName() && var1.getDisplayName() != null ? var1.getDisplayName() : this.stack.getType().name();
         } else {
            return this.id;
         }
      }

      ItemStack reward() {
         if (this.stack != null) {
            return this.stack.clone();
         } else {
            return this.give == null ? null : new ItemStack(this.give, Math.max(1, this.giveAmount));
         }
      }

      public void setStack(ItemStack var1) {
         ItemStack var2 = var1.clone();
         int var3 = Math.max(1, Math.min(64, var2.getMaxStackSize()));
         var2.setAmount(Math.max(1, Math.min(var3, var2.getAmount())));
         this.stack = var2;
         this.give = null;
         this.giveAmount = 0;
         this.icon = var2.getType();
         this.iconAmount = var2.getAmount();
      }

      public void setAmount(int var1) {
         int var2 = Math.max(1, Math.min(64, var1));
         if (this.stack != null) {
            var2 = Math.min(var2, Math.max(1, this.stack.getMaxStackSize()));
            this.stack.setAmount(var2);
         } else {
            this.giveAmount = var2;
         }

         this.iconAmount = Math.max(1, Math.min(64, var2));
      }
   }
}
