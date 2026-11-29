package com.minevegascasino.plugin.shop;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.economy.Points;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.util.Sched;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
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
   private static final java.util.Map<UUID, View> ACTIVE = new java.util.concurrent.ConcurrentHashMap<>();
   public static void invalidate(UUID player) { ACTIVE.remove(player); }
   public static void invalidateAll() { ACTIVE.clear(); }
   private static final long DELETE_WINDOW_MS = 5000L;

   private ShopEdit() {
   }

   private static String text(String key, Object... args) {
      return Lang.text("hardening.editor." + key, args);
   }

   private static boolean canEdit(MineVegasCasinoPlugin plugin, Player player) {
      if (!player.isOnline()) {
         return false;
      }
      if (!player.hasPermission("minevegascasino.admin")) {
         plugin.msg().send(player, text("denied"));
         return false;
      }
      // Shop owns mutable products and its save/reload operations are not region-safe.
      if (Sched.folia()) {
         plugin.msg().send(player, text("folia"));
         return false;
      }
      return true;
   }

   private static boolean canEditCommands(MineVegasCasinoPlugin plugin, Player player) {
      if (!player.hasPermission("minevegascasino.shop.commands")) {
         plugin.msg().send(player, text("commands_denied"));
         return false;
      }
      return true;
   }

   public static void openList(MineVegasCasinoPlugin plugin, Player player) {
      if (!canEdit(plugin, player)) {
         return;
      }
      plugin.chat().cancel(player);
      Shop shop = plugin.shop();
      ListHolder holder = new ListHolder(player.getUniqueId(), shop);
      Inventory inventory = makeInventory(holder, text("list_title"));
      for (int index = 0; index < PointsGui.ITEM_SLOTS.length; index++) {
         int slot = PointsGui.ITEM_SLOTS[index];
         if (index < holder.products.size()) {
            inventory.setItem(slot, productButton(holder.products.get(index)));
         } else {
            inventory.setItem(slot, WheelGui.item(Material.LIME_STAINED_GLASS_PANE, text("empty_title", index + 1), List.of(text("empty_hint"))));
         }
      }
      inventory.setItem(4, WheelGui.item(Material.WRITABLE_BOOK, text("help_title"), List.of(text("help_add"), text("help_edit"), text("count", holder.products.size()))));
      inventory.setItem(8, WheelGui.item(Material.CLOCK, text("reload_title"), List.of(text("reload_hint"))));
      inventory.setItem(45, WheelGui.item(Material.ENDER_EYE, text("preview_title"), List.of(text("preview_hint"))));
      inventory.setItem(47, WheelGui.item(Material.NAME_TAG, text("shop_title"), List.of(text("shop_text_hint"))));
      inventory.setItem(51, WheelGui.item(Material.BOOK, text("shop_footer"), List.of(text("shop_text_hint"))));
      if (player.hasPermission(com.minevegascasino.plugin.command.SlotCommands.PANEL_PERMISSION))
         inventory.setItem(46, WheelGui.item(Material.COMMAND_BLOCK, Lang.text("admin.panel.title"), List.of()));
      inventory.setItem(0, closeButton());
      inventory.setItem(49, closeButton());
      player.openInventory(inventory);
   }

   private static Inventory makeInventory(View holder, String title) {
      Inventory inventory = Bukkit.createInventory(holder, 54, Msg.component(title));
      holder.inventory = inventory;
      WheelGui.fillDark(inventory);
      return inventory;
   }

   private static ItemStack closeButton() {
      return WheelGui.item(Material.BARRIER, text("close"), List.of());
   }

   private static ItemStack productButton(Shop.Item item) {
      List<String> lore = new ArrayList<>();
      lore.add(text("id", item.id));
      lore.add(text("cost", Points.fmt(item.cost)));
      lore.add(text("amount", item.amount()));
      if (item.custom()) {
         lore.add(text("custom"));
      } else if (item.give != null) {
         lore.add(text("vanilla", item.give.name(), item.giveAmount));
      }
      if (!item.commands.isEmpty()) {
         lore.add(text("command_count", item.commands.size()));
      }
      lore.add(text("product_edit"));
      lore.add(text("product_swap"));
      return Shop.icon(item, lore);
   }

   public static void openItem(MineVegasCasinoPlugin plugin, Player player, int index) {
      openItem(plugin, player, index, 0L);
   }

   private static void openItem(MineVegasCasinoPlugin plugin, Player player, int index, long deleteUntil) {
      if (!canEdit(plugin, player)) {
         return;
      }
      plugin.chat().cancel(player);
      Shop shop = plugin.shop();
      if (index < 0 || index >= shop.items().size()) {
         openList(plugin, player);
         return;
      }
      Shop.Item item = shop.items().get(index);
      ItemHolder holder = new ItemHolder(player.getUniqueId(), shop, item, index, deleteUntil);
      Inventory inventory = makeInventory(holder, text("item_title", item.id));
      List<String> preview = new ArrayList<>(item.displayLore());
      preview.add("");
      preview.add(text("item_preview"));
      inventory.setItem(4, Shop.icon(item, preview));
      inventory.setItem(19, WheelGui.item(Material.GOLD_INGOT, text("cost", Points.fmt(item.cost)), List.of(text("change_cost"))));
      String name = item.displayName();
      inventory.setItem(20, WheelGui.item(Material.NAME_TAG, text("name_title"), List.of(text("name_current", name.isBlank() ? text("name_default") : name), text("name_hint"))));
      inventory.setItem(21, WheelGui.item(Material.BOOK, text("lore_title", item.displayLore().size()), List.of(text("lore_hint"))));
      inventory.setItem(22, WheelGui.item(Material.HOPPER, text("amount", item.amount()), List.of(text("amount_hint", maxAmount(item)))));
      inventory.setItem(23, WheelGui.item(Material.ITEM_FRAME, text("swap_title"), List.of(text("swap_hint"))));
      List<String> commands = new ArrayList<>();
      if (item.commands.isEmpty()) {
         commands.add(text("commands_empty"));
      }
      for (int i = 0; i < item.commands.size() && i < 8; i++) {
         commands.add("&8· &f" + item.commands.get(i));
      }
      if (item.commands.size() > 8) {
         commands.add(text("command_more", item.commands.size() - 8));
      }
      commands.add(text("commands_hint"));
      inventory.setItem(24, WheelGui.item(Material.COMMAND_BLOCK, text("command_count", item.commands.size()), commands));
      inventory.setItem(39, WheelGui.item(Material.ARROW, text("move_up"), List.of()));
      inventory.setItem(41, WheelGui.item(Material.ARROW, text("move_down"), List.of()));
      inventory.setItem(43, deleteUntil == 0L
         ? WheelGui.item(Material.LAVA_BUCKET, text("delete_title"), List.of(text("delete_hint")))
         : WheelGui.item(Material.RED_STAINED_GLASS_PANE, text("delete_confirm"), List.of(text("delete_notice"))));
      inventory.setItem(0, WheelGui.item(Material.ARROW, text("back"), List.of()));
      inventory.setItem(8, closeButton());
      player.openInventory(inventory);
   }

   public static void clickList(MineVegasCasinoPlugin plugin, Player player, InventoryClickEvent event, Inventory top, ListHolder holder) {
      if (!acceptClick(plugin, player, event, top, holder)) {
         return;
      }
      int slot = event.getRawSlot();
      boolean right = event.getClick() == ClickType.RIGHT;
      ItemStack cursor = validCopy(event.getCursor());
      ItemStack source = source(player, event);
      defer(plugin, player, holder, () -> {
         if (slot == 0 || slot == 49) {
            player.closeInventory();
         } else if (holder.shop != plugin.shop() || !holder.products.equals(holder.shop.items())) {
            changed(plugin, player);
         } else if (slot == 8) {
            plugin.reloadShop();
            plugin.msg().send(player, text("reloaded", plugin.shop().items().size()));
            openList(plugin, player);
         } else if (slot == 46) {
            com.minevegascasino.plugin.command.AdminPanel.open(plugin, player);
         } else if (slot == 47 || slot == 51) {
            player.closeInventory();
            plugin.chat().ask(player, text("shop_text_hint"), value -> {
               if (!canEdit(plugin, player) || !holder.activeView() || plugin.shop() != holder.shop) return;
               if (value.length() > 120) { plugin.msg().send(player, text("shop_text_long")); return; }
               if (slot == 47) holder.shop.title(value); else holder.shop.footer(value);
               notifySave(plugin, player, holder.shop, text("shop_text_saved"));
               openList(plugin, player);
            });
         } else if (slot == 45) {
            PointsGui.open(plugin, player);
         } else {
            int index = indexOf(slot);
            if (index < 0) {
               return;
            }
            Shop shop = holder.shop;
            if (index < shop.items().size()) {
               Shop.Item item = shop.items().get(index);
               if (right && cursor != null) {
                  swap(plugin, player, shop, item, cursor);
               }
               openItem(plugin, player, index);
            } else if (source == null) {
               plugin.msg().send(player, text("source_missing"));
               player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6F, 0.7F);
            } else if (shop.items().size() >= Shop.MAX_ITEMS) {
               plugin.msg().send(player, text("full", Shop.MAX_ITEMS));
            } else {
               Shop.Item item = shop.addStack(source, 100L);
               notifySave(plugin, player, shop, text("added", item.id, 100));
               openItem(plugin, player, shop.items().indexOf(item));
            }
         }
      });
   }

   public static void clickItem(MineVegasCasinoPlugin plugin, Player player, InventoryClickEvent event, Inventory top, ItemHolder holder) {
      if (!acceptClick(plugin, player, event, top, holder)) {
         return;
      }
      int slot = event.getRawSlot();
      boolean right = event.getClick() == ClickType.RIGHT;
      if (right && slot != 24) {
         return;
      }
      ItemStack replacement = slot == 23 ? source(player, event) : null;
      defer(plugin, player, holder, () -> {
         if (slot == 0) {
            openList(plugin, player);
            return;
         }
         if (slot == 8) {
            player.closeInventory();
            return;
         }
         if (!holder.current(plugin)) {
            changed(plugin, player);
            return;
         }
         Shop.Item item = holder.item;
         switch (slot) {
            case 19 -> ask(plugin, player, holder, text("ask_cost", Points.fmt(item.cost)), value -> {
               long cost;
               try {
                  cost = Long.parseLong(value.replace(",", ""));
               } catch (NumberFormatException ex) {
                  plugin.msg().send(player, text("bad_integer"));
                  return;
               }
               if (cost < 1 || cost > Shop.MAX_COST) {
                  plugin.msg().send(player, text("bad_range", Shop.MAX_COST));
                  return;
               }
               item.cost = cost;
               notifySave(plugin, player, holder.shop, text("cost_updated", Points.fmt(cost)));
            });
            case 20 -> ask(plugin, player, holder, text("ask_name"), value -> {
               item.name = value.equals("-") ? "" : value;
               notifySave(plugin, player, holder.shop, text("name_updated"));
            });
            case 21 -> ask(plugin, player, holder, text("ask_lore"), value -> {
               List<String> lore = value.equals("-") ? new ArrayList<>() : new ArrayList<>(item.lore);
               if (!value.equals("-")) {
                  if (lore.size() >= 12) {
                     plugin.msg().send(player, text("lore_full"));
                     return;
                  }
                  lore.add(value);
               }
               item.setLore(lore);
               notifySave(plugin, player, holder.shop, text("lore_updated", lore.size()));
            });
            case 22 -> ask(plugin, player, holder, text("ask_amount", maxAmount(item)), value -> {
               int amount;
               try {
                  amount = Integer.parseInt(value);
               } catch (NumberFormatException ex) {
                  plugin.msg().send(player, text("bad_integer"));
                  return;
               }
               int max = maxAmount(item);
               if (amount < 1 || amount > max) {
                  plugin.msg().send(player, text("bad_range", max));
                  return;
               }
               item.setAmount(amount);
               notifySave(plugin, player, holder.shop, text("amount_updated", item.amount()));
            });
            case 23 -> {
               if (replacement == null) {
                  plugin.msg().send(player, text("source_missing"));
               } else {
                  swap(plugin, player, holder.shop, item, replacement);
                  openItem(plugin, player, holder.index);
               }
            }
            case 24 -> {
               if (!canEditCommands(plugin, player)) {
                  return;
               }
               if (right) {
                  item.commands.clear();
                  notifySave(plugin, player, holder.shop, text("commands_cleared"));
                  openItem(plugin, player, holder.index);
               } else {
                  ask(plugin, player, holder, text("ask_command", "{player}"), value -> {
                     if (!canEditCommands(plugin, player)) {
                        return;
                     }
                     while (value.startsWith("/")) {
                        value = value.substring(1).trim();
                     }
                     if (value.isEmpty() || value.codePoints().anyMatch(Character::isISOControl)) {
                        plugin.msg().send(player, text("bad_command"));
                     } else if (item.commands.size() >= 10) {
                        plugin.msg().send(player, text("commands_full"));
                     } else {
                        item.commands.add(value);
                        notifySave(plugin, player, holder.shop, text("command_added", value));
                     }
                  });
               }
            }
            case 39, 41 -> {
               holder.shop.move(holder.index, slot == 39 ? -1 : 1);
               notifySave(plugin, player, holder.shop, text("moved"));
               openList(plugin, player);
            }
            case 43 -> {
               if (holder.deleteUntil > System.currentTimeMillis()) {
                  holder.shop.remove(holder.index);
                  notifySave(plugin, player, holder.shop, text("deleted", item.id));
                  openList(plugin, player);
               } else {
                  plugin.msg().send(player, text("delete_notice"));
                  openItem(plugin, player, holder.index, System.currentTimeMillis() + DELETE_WINDOW_MS);
               }
            }
            default -> { }
         }
      });
   }

   private static boolean acceptClick(MineVegasCasinoPlugin plugin, Player player, InventoryClickEvent event, Inventory top, View holder) {
      boolean cancelled = event.isCancelled();
      event.setCancelled(true);
      return !cancelled && event.getClickedInventory() == top && holder.viewer.equals(player.getUniqueId()) && holder.activeView() && !holder.queued
         && (event.getClick() == ClickType.LEFT || event.getClick() == ClickType.RIGHT) && canEdit(plugin, player);
   }

   private static void defer(MineVegasCasinoPlugin plugin, Player player, View holder, Runnable action) {
      holder.queued = true;
      Sched.playerLater(plugin, player, () -> {
         holder.queued = false;
         if (canEdit(plugin, player) && holder.activeView() && player.getOpenInventory().getTopInventory() == holder.inventory) {
            action.run();
         }
      }, 1L);
   }

   private static void ask(MineVegasCasinoPlugin plugin, Player player, ItemHolder holder, String prompt, Consumer<String> action) {
      PointsGui.Offer before = PointsGui.Offer.snapshot(holder.item);
      player.closeInventory();
      plugin.chat().ask(player, prompt, value -> {
         if (!canEdit(plugin, player)) {
            return;
         }
         if (!holder.current(plugin) || !before.matchesCurrent()) {
            changed(plugin, player);
            return;
         }
         action.accept(value);
         openItem(plugin, player, holder.index);
      });
   }

   private static void changed(MineVegasCasinoPlugin plugin, Player player) {
      plugin.msg().send(player, text("changed"));
      openList(plugin, player);
   }

   private static void swap(MineVegasCasinoPlugin plugin, Player player, Shop shop, Shop.Item item, ItemStack replacement) {
      item.setStack(replacement);
      notifySave(plugin, player, shop, text("swapped", item.id, replacement.getType().name(), item.amount()));
   }

   private static void notifySave(MineVegasCasinoPlugin plugin, Player player, Shop shop, String message) {
      boolean saved = shop.save(plugin);
      plugin.msg().send(player, message);
      if (!saved) {
         plugin.msg().send(player, text("save_failed"));
      }
   }

   private static int maxAmount(Shop.Item item) {
      return item.custom() ? Math.clamp(item.stack.getMaxStackSize(), 1, 64) : 64;
   }

   static ItemStack source(Player player, InventoryClickEvent event) {
      ItemStack cursor = event == null ? null : validCopy(event.getCursor());
      return cursor != null ? cursor : validCopy(player.getInventory().getItemInMainHand());
   }

   private static ItemStack validCopy(ItemStack stack) {
      return stack != null && !stack.getType().isAir() && stack.getAmount() > 0 ? stack.clone() : null;
   }

   private static int indexOf(int slot) {
      for (int i = 0; i < PointsGui.ITEM_SLOTS.length; i++) {
         if (PointsGui.ITEM_SLOTS[i] == slot) {
            return i;
         }
      }
      return -1;
   }

   private abstract static class View implements InventoryHolder {
      final UUID viewer;
      final Shop shop;
      Inventory inventory;
      boolean queued;

      View(UUID viewer, Shop shop) {
         this.viewer = viewer;
         this.shop = shop;
         ACTIVE.put(viewer, this);
      }

      boolean activeView() { return ACTIVE.get(this.viewer) == this; }

      @Override
      public @org.jetbrains.annotations.NotNull Inventory getInventory() {
         return java.util.Objects.requireNonNull(inventory, "Inventory must be bound before use");
      }
   }

   public static final class ItemHolder extends View {
      private final Shop.Item item;
      private final int index;
      private final long deleteUntil;

      ItemHolder(UUID viewer, Shop shop, Shop.Item item, int index, long deleteUntil) {
         super(viewer, shop);
         this.item = item;
         this.index = index;
         this.deleteUntil = deleteUntil;
      }

      boolean current(MineVegasCasinoPlugin plugin) {
         return activeView() && plugin.shop() == shop && index < shop.items().size() && shop.items().get(index) == item;
      }
   }

   public static final class ListHolder extends View {
      private final List<Shop.Item> products;

      ListHolder(UUID viewer, Shop shop) {
         super(viewer, shop);
         this.products = List.copyOf(shop.items());
      }
   }
}
