package com.minevegascasino.plugin.shop;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;

import org.bukkit.configuration.InvalidConfigurationException;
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
   private String title;
   private String footer;
   private long revision;
   long revision() { return revision; }
   private final List<Shop.Item> items = new ArrayList<>();
   private final List<String> warnings = new ArrayList<>();

   public String title() {
      return Lang.legacy("shop.defaults.title", this.title, "");
   }

   public String footer() {
      return Lang.legacy("shop.defaults.footer", this.footer, "");
   }

   public void title(String value) { this.title = value; }
   public void footer(String value) { this.footer = value; }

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

   Shop.Item addStack(ItemStack stack, long cost) {
      return addStack(stack, cost, firstEmptySlot());
   }

   static boolean legalSlot(int slot) {
      return slot >= 10 && slot <= 34 && slot % 9 >= 1 && slot % 9 <= 7;
   }

   Shop.Item atSlot(int slot) {
      if (!legalSlot(slot)) return null;
      for (Shop.Item item : items) {
         if (item.slot == slot) return item;
      }
      return null;
   }

   private int firstEmptySlot() {
      for (int slot : PointsGui.ITEM_SLOTS) {
         if (atSlot(slot) == null) return slot;
      }
      return -1;
   }

   /** Reserve explicit positions first; legacy/invalid/duplicate entries fill remaining holes in file order. */
   void assignSlots() {
      java.util.Set<Integer> occupied = new java.util.HashSet<>();
      List<Item> pending = new ArrayList<>();
      for (Item item : items) {
         if (legalSlot(item.slot) && occupied.add(item.slot)) continue;
         if (item.slot != -1) warnings.add(Lang.text("shop.warning.slot", item.id, item.slot));
         item.slot = -1;
         pending.add(item);
      }
      for (Item item : pending) {
         for (int slot : PointsGui.ITEM_SLOTS) {
            if (occupied.add(slot)) {
               item.slot = slot;
               break;
            }
         }
      }
   }

   Shop.Item addStack(ItemStack var1, long var2, int slot) {
      if (!legalSlot(slot) || atSlot(slot) != null || items.size() >= MAX_ITEMS) {
         throw new IllegalArgumentException("An empty product slot is required");
      }
      Shop.Item var4 = new Shop.Item(
         this.newId(var1.getType()),
         Math.max(1L, var2),
         var1.getType(),
         Math.clamp(var1.getAmount(), 1, 64),
         "",
         new ArrayList<>(),
         null,
         0,
         new ArrayList<>(),
         null
      );
      var4.setStack(var1);
      var4.slot = slot;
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

   void move(int index, int direction) {
      if (index < 0 || index >= items.size() || (direction != -1 && direction != 1)) return;
      Item item = items.get(index);
      for (int position = 0; position < PointsGui.ITEM_SLOTS.length; position++) {
         if (PointsGui.ITEM_SLOTS[position] != item.slot) continue;
         int target = position + direction;
         if (target < 0 || target >= PointsGui.ITEM_SLOTS.length) return;
         int destination = PointsGui.ITEM_SLOTS[target];
         Item other = atSlot(destination);
         if (other != null) other.slot = item.slot;
         item.slot = destination;
         return;
      }
   }

   /** Local editor rollback preserves product identity, including existing purchase snapshot guards. */
   State snapshot() {
      return new State(title, footer, revision, List.copyOf(items), items.stream().map(Item::copy).toList());
   }

   void restore(State state) {
      title = state.title;
      footer = state.footer;
      revision = state.revision;
      items.clear();
      items.addAll(state.items);
      for (int i = 0; i < items.size(); i++) items.get(i).restore(state.copies.get(i));
   }

   record State(String title, String footer, long revision, List<Item> items, List<Item> copies) { }

   synchronized boolean save(File var1) {
      try {
         YamlConfiguration var2 = new YamlConfiguration();
         var2.set("title", this.title);
         var2.set("footer", this.footer);

         for (Shop.Item var4 : this.items) {
            String var5 = "items." + var4.id;
            var2.set(var5 + ".cost", var4.cost);
            if (legalSlot(var4.slot)) var2.set(var5 + ".slot", var4.slot);
            if (var4.stack != null) {
               var2.set(var5 + ".item", var4.stack.clone());
            } else {
               if (var4.give != null) {
                  var2.set(var5 + ".give", var4.give.name());
                  var2.set(var5 + ".give-amount", var4.giveAmount);
               }
               if (var4.icon != null) var2.set(var5 + ".icon", var4.icon.name());
               var2.set(var5 + ".amount", var4.iconAmount);
            }
            if (var4.name != null) var2.set(var5 + ".name", var4.name);
            if (!var4.defaultLore) var2.set(var5 + ".lore", var4.lore);
            if (!var4.commands.isEmpty()) var2.set(var5 + ".commands", var4.commands);
         }

         File var8 = var1.getParentFile();
         if (var8 != null && !var8.isDirectory() && !var8.mkdirs()) {
            return false;
         }

         Path var9 = new File(var1.getPath() + ".tmp").toPath();
         String header = Lang.text("shop.file-header", "{player}").lines()
            .map(line -> "# " + line).collect(java.util.stream.Collectors.joining("\n"));
         Files.writeString(var9, header + "\n\n" + var2.saveToString(), StandardCharsets.UTF_8);

         try {
            Files.move(var9, var1.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
         } catch (IOException var6) {
            Files.move(var9, var1.toPath(), StandardCopyOption.REPLACE_EXISTING);
         }

         revision++;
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
         var1.getLogger().warning(Lang.text("shop.warning.rewrite", this.warnings.size()));
      }

      boolean var2 = this.save(new File(var1.getDataFolder(), "shop.yml"));
      if (!var2) {
         var1.getLogger().warning(Lang.text("shop.warning.save"));
      }

      return var2;
   }

   public void load(MineVegasCasinoPlugin var1, Logger var2) {
      File var3 = new File(var1.getDataFolder(), "shop.yml");
      if (!var3.isFile()) {
         try {
            var1.saveResource("shop.yml", false);
         } catch (RuntimeException var5) {
            var2.warning(Lang.text("shop.warning.release", var5.getMessage()));
         }
      }

      this.loadFile(var3, var2);
   }

   void loadFile(File var1, Logger var2) {
      this.warnings.clear();
      this.items.clear();
      if (!var1.isFile()) {
         this.warnings.add(Lang.text("shop.warning.missing"));
      } else {
         YamlConfiguration var3 = new YamlConfiguration();
         try (var reader = Files.newBufferedReader(var1.toPath(), StandardCharsets.UTF_8)) {
            var3.load(reader);
         } catch (IOException | InvalidConfigurationException | RuntimeException var9) {
            this.warnings.add(Lang.text("shop.warning.read", var9.getMessage()));
            return;
         }

         this.title = var3.getString("title");
         this.footer = var3.getString("footer");
         if (Lang.isLegacyDefault("shop.defaults.legacy-footer", this.footer)) {
            this.footer = null;
         }
         ConfigurationSection var4 = var3.getConfigurationSection("items");
         if (var4 == null) {
            this.warnings.add(Lang.text("shop.warning.items"));
         } else {
            for (String var6 : var4.getKeys(false)) {
               ConfigurationSection var7 = var4.getConfigurationSection(var6);
               if (var7 == null) {
                  this.warnings.add(Lang.text("shop.warning.section", var6));
               } else {
                  Shop.Item var8 = parse(var6, var7, this.warnings);
                  if (var8 != null) {
                     this.items.add(var8);
                  }
               }
            }

            assignSlots();
            if (this.items.size() > MAX_ITEMS) {
               this.warnings.add(Lang.text("shop.warning.limit", this.items.size()));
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
               var2.add(Lang.text("shop.warning.item-read", var0, var13.getMessage()));
               return null;
            }

            if (var5 == null) {
               var2.add(Lang.text("shop.warning.item-empty", var0));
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
            var9 = Math.clamp(var1.getInt("amount", var5.getAmount()), 1, 64);
         } else {
            String var10 = var1.getString("icon");
            var8 = var10 != null && !var10.isBlank() ? material(var10, var6, "items." + var0 + ".icon", var2) : var6;
            if (!usable(var8)) {
               var2.add(Lang.text("shop.warning.icon", var0));
               return null;
            }

            var9 = Math.clamp(var1.getInt("amount", Math.max(1, var7)), 1, 64);
         }

         ArrayList<String> var14 = new ArrayList<>();

         for (String var12 : var1.getStringList("commands")) {
            if (var12 != null && !var12.isBlank()) {
               var14.add(var12.trim());
            }
         }

         if (var5 == null && (var6 == null || var7 == 0) && var14.isEmpty()) {
            var2.add(Lang.text("shop.warning.no-reward", var0));
            return null;
         } else {
            String name = var1.getString("name");
            String nameKey = "shop.defaults." + var0 + ".name";
            if (Lang.isLegacyDefault(nameKey, name)) {
               name = null;
            }
            List<String> lore = var1.isSet("lore") ? new ArrayList<>(var1.getStringList("lore")) : null;
            String loreKey = "shop.defaults." + var0 + ".lore";
            if (lore != null && lore.size() == 1 && Lang.isLegacyDefault(loreKey, lore.getFirst())) {
               lore = null;
            }
            Shop.Item item = new Shop.Item(var0, var3, var8, var9, name, lore, var6, var7, var14, var5);
            if (var1.isSet("slot")) {
               Object configuredSlot = var1.get("slot");
               if (configuredSlot instanceof Integer position && legalSlot(position)) {
                  item.slot = position;
               } else {
                  var2.add(Lang.text("shop.warning.slot", var0, configuredSlot));
               }
            }
            item.defaultLore = lore == null && var5 == null && Lang.has(loreKey);
            return item;
         }
      } else {
         var2.add(Lang.text("shop.warning.cost", var0));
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
            var3.add(Lang.text("config.warning.invalid-material", var2, var0));
            return var1;
         } else {
            return var4;
         }
      } else {
         return var1;
      }
   }

   static ItemStack view(ItemStack original, String name, List<String> lore) {
      if (original == null) {
         return new ItemStack(Material.PAPER);
      }
      ItemStack item = original.clone();
      ItemMeta meta = item.getItemMeta();
      if (meta != null) {
         if (name != null && !name.isBlank()) {
            meta.displayName(Msg.itemText(name));
         }
         if (lore != null && !lore.isEmpty()) {
            List<net.kyori.adventure.text.Component> originalLore = meta.lore();
            ArrayList<net.kyori.adventure.text.Component> displayLore = originalLore == null
               ? new ArrayList<>() : new ArrayList<>(originalLore);
            if (!displayLore.isEmpty()) {
               displayLore.add(net.kyori.adventure.text.Component.empty());
            }
            lore.stream().map(Msg::itemText).forEach(displayLore::add);
            meta.lore(displayLore);
         }
         item.setItemMeta(meta);
      }
      return item;
   }

   static ItemStack icon(Shop.Item var0, List<String> var1) {
      if (var0 == null) {
         return new ItemStack(Material.PAPER);
      } else {
         return var0.stack != null ? view(var0.stack, var0.displayName(), var1) : WheelGui.item(var0.icon, var0.displayName(), var1 == null ? List.of() : var1, var0.iconAmount);
      }
   }

   public static boolean selfTest() {
      try {
         ItemStack var0 = new ItemStack(Material.PAPER, 3);
         ItemMeta var1 = var0.getItemMeta();
         if (var1 != null) {
            var1.displayName(Msg.itemText(Lang.text("shop.self-test")));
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
      ArrayList<String> var1 = new ArrayList<>(this.items.size());

      for (Shop.Item var3 : this.items) {
         var1.add(var3.id);
      }

      return var1;
   }

   public static final class Item {
      public String id;
      public long cost;
      /** Raw inventory position, or -1 for a legacy/unassigned overflow product. */
      public int slot = -1;
      public Material icon;
      public int iconAmount;
      public String name;
      private boolean defaultLore;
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
         this.name = var6;
         this.lore = var7 == null ? new ArrayList<>() : var7;
         this.give = var8;
         this.giveAmount = var9;
         this.commands = var10 == null ? new ArrayList<>() : var10;
         this.stack = var11 == null ? null : var11.clone();
      }

      private Item copy() {
         Item copy = new Item(id, cost, icon, iconAmount, name, new ArrayList<>(lore), give, giveAmount, new ArrayList<>(commands), stack);
         copy.slot = slot;
         copy.defaultLore = defaultLore;
         return copy;
      }

      private void restore(Item copy) {
         id = copy.id;
         cost = copy.cost;
         slot = copy.slot;
         icon = copy.icon;
         iconAmount = copy.iconAmount;
         name = copy.name;
         defaultLore = copy.defaultLore;
         lore = new ArrayList<>(copy.lore);
         give = copy.give;
         giveAmount = copy.giveAmount;
         commands = new ArrayList<>(copy.commands);
         stack = copy.stack == null ? null : copy.stack.clone();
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

      public String displayName() {
         return name != null ? name : stack == null ? Lang.legacy("shop.defaults." + id + ".name", null, id) : "";
      }

      public List<String> displayLore() {
         return defaultLore && lore.isEmpty() ? List.of(Lang.text("shop.defaults." + id + ".lore")) : List.copyOf(lore);
      }

      public void setLore(List<String> newLore) {
         lore = new ArrayList<>(newLore);
         defaultLore = false;
      }
      public String label() {
         if (!this.displayName().isBlank()) {
            return this.displayName();
         } else if (this.stack != null) {
            ItemMeta var1 = this.stack.getItemMeta();
            net.kyori.adventure.text.Component customName = var1 == null ? null : var1.displayName();
            return customName == null ? this.stack.getType().name() : Msg.legacy(customName);
         } else {
            return this.id;
         }
      }

      ItemStack reward() {
         if (this.stack != null) {
            return this.stack.clone();
         } else {
            return this.give == null || this.giveAmount <= 0 ? null : new ItemStack(this.give, this.giveAmount);
         }
      }

      public void setStack(ItemStack var1) {
         // A template is an exact snapshot, including component-defined stack sizes.
         // Quantity is normalized only by the explicit amount editor.
         ItemStack var2 = var1.clone();
         this.stack = var2;
         this.give = null;
         this.giveAmount = 0;
         this.icon = var2.getType();
         this.iconAmount = var2.getAmount();
      }

      public void setAmount(int var1) {
         int var2 = Math.clamp(var1, 1, 64);
         if (this.stack != null) {
            var2 = Math.clamp(this.stack.getMaxStackSize(), 1, var2);
            this.stack.setAmount(var2);
         } else {
            this.giveAmount = var2;
         }

         this.iconAmount = var2;
      }
   }
}
