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
import java.util.function.BiConsumer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryAction;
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
      for (int slot : PointsGui.ITEM_SLOTS) {
         Shop.Item item = shop.atSlot(slot);
         // Truly empty cells are needed for the client to generate InventoryDragEvent.
         inventory.setItem(slot, item == null ? null : productButton(item));
      }
      inventory.setItem(4, WheelGui.item(Material.WRITABLE_BOOK, text("help_title"), List.of(text("help_add"), text("help_edit"), text("template_copy"), text("count", holder.products.size()))));
      inventory.setItem(8, WheelGui.item(Material.CLOCK, text("reload_title"), List.of(text("reload_hint"))));
      inventory.setItem(45, WheelGui.item(Material.ENDER_EYE, text("preview_title"), List.of(text("preview_hint"))));
      inventory.setItem(47, WheelGui.item(Material.NAME_TAG, text("shop_title"), List.of(text("shop_text_hint"))));
      inventory.setItem(51, WheelGui.item(Material.BOOK, text("shop_footer"), List.of(text("shop_text_hint"))));
      if (player.hasPermission(com.minevegascasino.plugin.command.SlotCommands.PANEL_PERMISSION))
         inventory.setItem(46, WheelGui.item(Material.COMMAND_BLOCK, Lang.text("admin.panel.title"), List.of()));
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
      lore.add(text("position", item.slot));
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
      preview.add(text("position", item.slot));
      preview.add(text("template_copy"));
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
      // Navigation, close and the destructive action have distinct, stable footer positions.
      inventory.setItem(53, deleteUntil == 0L
         ? WheelGui.item(Material.LAVA_BUCKET, text("delete_title"), List.of(text("delete_hint")))
         : WheelGui.item(Material.RED_STAINED_GLASS_PANE, text("delete_confirm"), List.of(text("delete_notice"))));
      inventory.setItem(45, WheelGui.item(Material.ARROW, text("back"), List.of()));
      inventory.setItem(49, closeButton());
      player.openInventory(inventory);
   }

   public static void clickList(MineVegasCasinoPlugin plugin, Player player, InventoryClickEvent event, Inventory top, ListHolder holder) {
      if (!acceptClick(plugin, player, event, top, holder)) {
         return;
      }
      int slot = event.getRawSlot();
      boolean right = event.getClick() == ClickType.RIGHT;
      ItemStack cursor = source(player, event);
      defer(plugin, player, holder, () -> {
         if (slot == 49) {
            player.closeInventory();
         } else if (!holder.current(plugin)) {
            changed(plugin, player);
         } else if (slot == 8) {
            plugin.reloadShop();
            plugin.msg().send(player, text("reloaded", plugin.shop().items().size()));
            openList(plugin, player);
         } else if (slot == 46) {
            com.minevegascasino.plugin.command.AdminPanel.open(plugin, player);
         } else if (slot == 47 || slot == 51) {
            holder.awaitingChat = true;
            player.closeInventory();
            plugin.chat().ask(player, text("shop_text_hint"), value -> {
               synchronized (holder.shop) {
                  if (!canEdit(plugin, player) || !holder.current(plugin)) return;
                  if (value.length() > 120) { plugin.msg().send(player, text("shop_text_long")); return; }
                  Shop.State before = holder.shop.snapshot();
                  if (slot == 47) holder.shop.title(value); else holder.shop.footer(value);
                  notifySave(plugin, player, holder.shop, before, text("shop_text_saved"));
                  openList(plugin, player);
               }
            });
         } else if (slot == 45) {
            PointsGui.open(plugin, player);
         } else {
            if (!Shop.legalSlot(slot)) return;
            Shop shop = holder.shop;
            Shop.Item item = shop.atSlot(slot);
            if (item != null) {
               if (cursor != null) {
                  if (!right) {
                     plugin.msg().send(player, text("replace_right"));
                     return;
                  }
                  swap(plugin, player, shop, item, cursor);
               }
               openItem(plugin, player, shop.items().indexOf(item));
            } else if (cursor == null) {
               plugin.msg().send(player, text("source_missing"));
               player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6F, 0.7F);
            } else if (shop.items().size() >= Shop.MAX_ITEMS) {
               plugin.msg().send(player, text("full", Shop.MAX_ITEMS));
            } else {
               Shop.State before = shop.snapshot();
               Shop.Item added = shop.addStack(cursor, 100L, slot);
               if (notifySave(plugin, player, shop, before, text("added", added.id, 100))) {
                  openItem(plugin, player, shop.items().indexOf(added));
               } else {
                  openList(plugin, player);
               }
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
      if (right && slot != 24 && slot != 23) {
         return;
      }
      ItemStack replacement = slot == 23 ? source(player, event) : null;
      defer(plugin, player, holder, () -> {
         if (slot == 45) {
            openList(plugin, player);
            return;
         }
         if (slot == 49) {
            player.closeInventory();
            return;
         }
         if (!holder.current(plugin)) {
            changed(plugin, player);
            return;
         }
         Shop.Item item = holder.item;
         Shop.State actionBefore = holder.shop.snapshot();
         switch (slot) {
            case 19 -> ask(plugin, player, holder, text("ask_cost", Points.fmt(item.cost)), (value, before) -> {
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
               notifySave(plugin, player, holder.shop, before, text("cost_updated", Points.fmt(cost)));
            });
            case 20 -> ask(plugin, player, holder, text("ask_name"), (value, before) -> {
               item.name = value.equals("-") ? "" : value;
               notifySave(plugin, player, holder.shop, before, text("name_updated"));
            });
            case 21 -> ask(plugin, player, holder, text("ask_lore"), (value, before) -> {
               List<String> lore = value.equals("-") ? new ArrayList<>() : new ArrayList<>(item.lore);
               if (!value.equals("-")) {
                  if (lore.size() >= 12) {
                     plugin.msg().send(player, text("lore_full"));
                     return;
                  }
                  lore.add(value);
               }
               item.setLore(lore);
               notifySave(plugin, player, holder.shop, before, text("lore_updated", lore.size()));
            });
            case 22 -> ask(plugin, player, holder, text("ask_amount", maxAmount(item)), (value, before) -> {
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
               notifySave(plugin, player, holder.shop, before, text("amount_updated", item.amount()));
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
                  notifySave(plugin, player, holder.shop, actionBefore, text("commands_cleared"));
                  openItem(plugin, player, holder.index);
               } else {
                  ask(plugin, player, holder, text("ask_command", "{player}"), (value, before) -> {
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
                        notifySave(plugin, player, holder.shop, before, text("command_added", value));
                     }
                  });
               }
            }
            case 39, 41 -> {
               holder.shop.move(holder.index, slot == 39 ? -1 : 1);
               notifySave(plugin, player, holder.shop, actionBefore, text("moved"));
               openList(plugin, player);
            }
            case 53 -> {
               if (holder.deleteUntil > System.currentTimeMillis()) {
                  holder.shop.remove(holder.index);
                  notifySave(plugin, player, holder.shop, actionBefore, text("deleted", item.id));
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

   /** Only ordinary pickup/place in the real bottom inventory may use vanilla movement. */
   static boolean ordinaryClick(ClickType click, InventoryAction action, boolean creative) {
      if (creative || (click != ClickType.LEFT && click != ClickType.RIGHT)) return false;
      return switch (action) {
         case NOTHING, PICKUP_ALL, PICKUP_HALF, PICKUP_ONE, PICKUP_SOME,
            PLACE_ALL, PLACE_ONE, PLACE_SOME, SWAP_WITH_CURSOR -> true;
         default -> false;
      };
   }

   private static boolean acceptClick(MineVegasCasinoPlugin plugin, Player player, InventoryClickEvent event, Inventory top, View holder) {
      boolean cancelled = event.isCancelled();
      event.setCancelled(true);
      if (cancelled || !holder.viewer.equals(player.getUniqueId()) || !holder.activeView() || holder.queued
         || player.getOpenInventory().getTopInventory() != top || !canEdit(plugin, player)
         || !ordinaryClick(event.getClick(), event.getAction(), event instanceof InventoryCreativeEvent)) return false;
      if (event.getClickedInventory() != top) {
         if (event.getRawSlot() >= top.getSize() && event.getClickedInventory() == event.getView().getBottomInventory()) {
            event.setCancelled(false);
         }
         return false;
      }
      return true;
   }

   enum DragRoute { BOTTOM, TEMPLATE, DENY }

   static DragRoute dragRoute(java.util.Set<Integer> slots, int topSize, boolean listView) {
      if (slots.isEmpty()) return DragRoute.DENY;
      boolean bottom = false;
      boolean top = false;
      for (int slot : slots) {
         if (slot < 0 || slot >= topSize + 36) return DragRoute.DENY;
         if (slot >= topSize) bottom = true;
         else if (!listView || !Shop.legalSlot(slot)) return DragRoute.DENY;
         else top = true;
      }
      return top ? (bottom ? DragRoute.DENY : DragRoute.TEMPLATE) : DragRoute.BOTTOM;
   }

   public static void drag(MineVegasCasinoPlugin plugin, Player player, InventoryDragEvent event, Inventory top) {
      if (!(top.getHolder() instanceof View holder)) return;
      boolean cancelled = event.isCancelled();
      event.setCancelled(true);
      if (cancelled || !holder.viewer.equals(player.getUniqueId()) || !holder.activeView() || holder.queued
         || player.getOpenInventory().getTopInventory() != top || !canEdit(plugin, player)) return;
      DragRoute route = dragRoute(event.getRawSlots(), top.getSize(), holder instanceof ListHolder);
      if (route == DragRoute.BOTTOM) {
         event.setCancelled(false);
         return;
      }
      if (route != DragRoute.TEMPLATE || !(holder instanceof ListHolder list)) {
         plugin.msg().send(player, text("drag_rejected"));
         return;
      }
      ItemStack template = validCopy(event.getOldCursor());
      List<Integer> slots = event.getRawSlots().stream().sorted().toList();
      if (template == null) return;
      // Cancellation preserves the entire original cursor; never set/return a copied template.
      defer(plugin, player, holder, () -> {
         if (!list.current(plugin)) { changed(plugin, player); return; }
         if (slots.stream().anyMatch(slot -> list.shop.atSlot(slot) != null)) {
            plugin.msg().send(player, text("replace_right"));
            return;
         }
         if (list.shop.items().size() + slots.size() > Shop.MAX_ITEMS) {
            plugin.msg().send(player, text("full", Shop.MAX_ITEMS));
            return;
         }
         Shop.State before = list.shop.snapshot();
         for (int slot : slots) list.shop.addStack(template, 100L, slot);
         notifySave(plugin, player, list.shop, before, text("drag_added", slots.size()));
         openList(plugin, player);
      });
   }

   public static void close(Player player, Inventory inventory) {
      if (inventory.getHolder() instanceof View holder && !holder.awaitingChat) {
         ACTIVE.remove(player.getUniqueId(), holder);
      }
   }

   private static void defer(MineVegasCasinoPlugin plugin, Player player, View holder, Runnable action) {
      holder.queued = true;
      Sched.playerLater(plugin, player, () -> {
         synchronized (holder.shop) {
            holder.queued = false;
            if (canEdit(plugin, player) && holder.activeView() && plugin.shop() == holder.shop
               && player.getOpenInventory().getTopInventory() == holder.inventory) {
               action.run();
            }
         }
      }, 1L);
   }

   private static void ask(MineVegasCasinoPlugin plugin, Player player, ItemHolder holder, String prompt, BiConsumer<String, Shop.State> action) {
      PointsGui.Offer before = PointsGui.Offer.snapshot(holder.item);
      holder.awaitingChat = true;
      player.closeInventory();
      plugin.chat().ask(player, prompt, value -> {
         synchronized (holder.shop) {
            if (!canEdit(plugin, player)) return;
            if (!holder.current(plugin) || !before.matchesCurrent()) {
               changed(plugin, player);
               return;
            }
            action.accept(value, holder.shop.snapshot());
            openItem(plugin, player, holder.index);
         }
      });
   }

   private static void changed(MineVegasCasinoPlugin plugin, Player player) {
      plugin.msg().send(player, text("changed"));
      openList(plugin, player);
   }

   private static void swap(MineVegasCasinoPlugin plugin, Player player, Shop shop, Shop.Item item, ItemStack replacement) {
      Shop.State before = shop.snapshot();
      item.setStack(replacement);
      notifySave(plugin, player, shop, before, text("swapped", item.id, replacement.getType().name(), item.amount()));
   }

   private static boolean notifySave(MineVegasCasinoPlugin plugin, Player player, Shop shop, Shop.State before, String message) {
      boolean saved = shop.save(plugin);
      if (!saved) shop.restore(before);
      plugin.msg().send(player, saved ? message : text("save_failed"));
      return saved;
   }

   private static int maxAmount(Shop.Item item) {
      return item.custom() ? Math.clamp(item.stack.getMaxStackSize(), 1, 64) : 64;
   }

   static ItemStack source(Player player, InventoryClickEvent event) {
      return event == null ? null : validCopy(event.getCursor());
   }

   private static ItemStack validCopy(ItemStack stack) {
      return stack != null && !stack.isEmpty() && stack.getAmount() > 0 ? stack.clone() : null;
   }

   private abstract static class View implements InventoryHolder {
      final UUID viewer;
      final Shop shop;
      final long revision;
      Inventory inventory;
      boolean queued;
      boolean awaitingChat;

      View(UUID viewer, Shop shop) {
         this.viewer = viewer;
         this.shop = shop;
         this.revision = shop.revision();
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
      private final PointsGui.Offer offer;

      ItemHolder(UUID viewer, Shop shop, Shop.Item item, int index, long deleteUntil) {
         super(viewer, shop);
         this.item = item;
         this.index = index;
         this.deleteUntil = deleteUntil;
         this.offer = PointsGui.Offer.snapshot(item);
      }

      boolean current(MineVegasCasinoPlugin plugin) {
         return activeView() && plugin.shop() == shop && revision == shop.revision() && index >= 0 && index < shop.items().size()
            && shop.items().get(index) == item && offer.matchesCurrent();
      }
   }

   public static final class ListHolder extends View {
      private final List<Shop.Item> products;
      private final List<PointsGui.Offer> offers;

      ListHolder(UUID viewer, Shop shop) {
         super(viewer, shop);
         this.products = List.copyOf(shop.items());
         this.offers = products.stream().map(PointsGui.Offer::snapshot).toList();
      }

      boolean current(MineVegasCasinoPlugin plugin) {
         return activeView() && plugin.shop() == shop && revision == shop.revision() && products.equals(shop.items())
            && offers.stream().allMatch(PointsGui.Offer::matchesCurrent);
      }
   }
}
