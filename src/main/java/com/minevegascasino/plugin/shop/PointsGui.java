package com.minevegascasino.plugin.shop;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.economy.Points;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.util.Sched;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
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
      if (!canUse(var0, var1)) {
         return;
      }
      Shop var2 = var0.shop();
      PointsGui.Holder var3 = new PointsGui.Holder(var1.getUniqueId(), var2);
      Inventory var4 = Bukkit.createInventory(var3, 54, Msg.c(var2.title()));
      var3.bind(var4);
      WheelGui.fillDark(var4);
      var4.setItem(4, balance(var0, var1));
      List<Shop.Item> var5 = var2.items();

      for (int var6 = 0; var6 < var5.size() && var6 < ITEM_SLOTS.length; var6++) {
         Shop.Item var7 = var5.get(var6);
         int var8 = ITEM_SLOTS[var6];
         var4.setItem(var8, button(var0, var1, var7));
         var3.slots.put(var8, Offer.snapshot(var7));
      }

      var4.setItem(
         48,
         WheelGui.item(
            Material.BOOK, Lang.text("hardening.shop.help"), List.of(var2.footer(), "", Lang.text("hardening.shop.rate", Math.max(1, var0.cfg().pointsPer)), Lang.text("hardening.shop.eligible"))
         )
      );
      var4.setItem(49, WheelGui.item(Material.BARRIER, Lang.text("hardening.editor.close"), List.of()));
      var1.openInventory(var4);
   }

   private static ItemStack balance(MineVegasCasinoPlugin var0, Player var1) {
      Points var2 = var0.points();
      long var3 = var2.get(var1.getUniqueId());
      long var5 = var2.spentOf(var1.getUniqueId());
      long var7 = var2.redeemedOf(var1.getUniqueId());
      return WheelGui.item(
         Material.SUNFLOWER,
         Lang.text("hardening.shop.balance", Points.fmt(var3)),
         List.of(
            Lang.text("hardening.shop.balance_amount", Points.fmt(var3)),
            Lang.text("hardening.shop.spent", Points.fmt(var5)),
            Lang.text("hardening.shop.redeemed", Points.fmt(var7)),
            "",
            Lang.text("hardening.shop.rate", Math.max(1, var0.cfg().pointsPer))
         )
      );
   }

   static ItemStack button(MineVegasCasinoPlugin var0, Player var1, Shop.Item var2) {
      long var3 = var0.points().get(var1.getUniqueId());
      boolean var5 = var3 >= var2.cost;
      List<String> var6 = new ArrayList<>(var2.displayLore());
      if (!var6.isEmpty()) {
         var6.add("");
      }

      if (var5) {
         var6.add(Lang.text("hardening.shop.price", Points.fmt(var2.cost)));
         var6.add(Lang.text("hardening.shop.buy"));
      } else {
         var6.add(Lang.text("hardening.shop.price", Points.fmt(var2.cost)));
         var6.add(Lang.text("hardening.shop.missing", Points.fmt(var2.cost - var3)));
      }

      return Shop.icon(var2, var6);
   }

   static boolean canUse(MineVegasCasinoPlugin plugin, Player player) {
      if (!player.isOnline()) {
         return false;
      }
      if (!player.hasPermission("minevegascasino.use")) {
         plugin.msg().send(player, Lang.text("hardening.shop.denied"));
         return false;
      }
      return true;
   }

   static void buy(MineVegasCasinoPlugin plugin, Player player, Holder holder, Offer offer) {
      // Check again on the entity thread immediately before committing points or delivery.
      if (!canUse(plugin, player)) {
         return;
      }
      Shop shop = plugin.shop();
      if (shop != holder.shop || !shop.items().contains(offer.item) || !offer.matchesCurrent()) {
         plugin.msg().send(player, Lang.text("hardening.shop.changed"));
         open(plugin, player);
         return;
      }
      if (!offer.commands.isEmpty() && Sched.folia()) {
         plugin.msg().send(player, Lang.text("hardening.shop.folia_commands"));
         return;
      }
      if (offer.cost <= 0 || offer.cost > Points.MAX || !offer.deliverable()) {
         plugin.msg().send(player, Lang.text("hardening.shop.unavailable"));
         return;
      }
      Points points = plugin.points();
      UUID playerId = player.getUniqueId();
      long balance = points.get(playerId);
      if (balance < offer.cost) {
         plugin.msg().send(player, Lang.text("hardening.shop.insufficient", Points.fmt(offer.cost), Points.fmt(balance)));
         player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6F, 0.7F);
         return;
      }
      if (!points.redeem(playerId, offer.cost, Lang.text("hardening.shop.ledger_redeem", plain(offer.label)))) {
         plugin.msg().send(player, Lang.text("hardening.shop.unavailable"));
         return;
      }

      Delivery outcome = deliver(plugin, player, offer);
      switch (outcome) {
         case FAILED -> {
            long restored = points.refund(playerId, player.getName(), offer.cost, Lang.text("hardening.shop.ledger_refund", plain(offer.label)));
            if (restored == offer.cost) {
               plugin.msg().send(player, Lang.text("hardening.shop.refunded", Points.fmt(restored)));
            } else {
               plugin.msg().send(player, Lang.text("hardening.shop.refund_short", Points.fmt(restored)));
               plugin.getLogger().warning(Lang.text("hardening.shop.log_refund_short", playerId, offer.item.id, restored, offer.cost));
            }
         }
         case PARTIAL_FAILURE, UNCERTAIN -> plugin.msg().send(player, Lang.text("hardening.shop.manual_review"));
         case COMMANDS_DISPATCHED -> plugin.msg().send(player, Lang.text("hardening.shop.dispatched", offer.label, Points.fmt(offer.cost)));
         case DELIVERED -> {
            plugin.msg().send(player, Lang.text("hardening.shop.success", offer.label, Points.fmt(offer.cost), Points.fmt(points.get(playerId))));
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7F, 1.4F);
         }
      }
      if (player.isOnline() && player.getOpenInventory().getTopInventory() == holder.getInventory()) {
         open(plugin, player);
      }
   }

   public static void click(MineVegasCasinoPlugin plugin, Player player, InventoryClickEvent event, Inventory top, PointsGui.Holder holder) {
      boolean cancelled = event.isCancelled();
      event.setCancelled(true);
      if (cancelled || event.getClickedInventory() != top || event.getClick() != ClickType.LEFT
         || !holder.viewer.equals(player.getUniqueId()) || holder.purchaseQueued) {
         return;
      }
      int slot = event.getRawSlot();
      PointsGui.Offer offer = holder.slots.get(slot);
      if (slot != 49 && (offer == null || !PointsGui.canUse(plugin, player))) {
         return;
      }
      holder.purchaseQueued = true;
      Sched.playerLater(plugin, player, () -> {
         holder.purchaseQueued = false;
         if (!player.isOnline() || player.getOpenInventory().getTopInventory() != top) {
            return;
         }
         if (slot == 49) {
            player.closeInventory();
         } else {
            PointsGui.buy(plugin, player, holder, offer);
         }
      }, 1L);
   }
   private static Delivery deliver(MineVegasCasinoPlugin plugin, Player player, Offer offer) {
      boolean itemDelivered = false;
      int dispatched = 0;
      try {
         if (offer.reward != null) {
            HashMap<Integer, ItemStack> leftovers = player.getInventory().addItem(offer.reward.clone());
            for (ItemStack leftover : leftovers.values()) {
               if (!player.getWorld().dropItemNaturally(player.getLocation(), leftover).isValid()) {
                  plugin.getLogger().warning(Lang.text("hardening.shop.log_drop", player.getUniqueId(), offer.item.id));
                  return Delivery.UNCERTAIN;
               }
            }
            itemDelivered = true;
         }
         for (String command : offer.commands) {
            if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("{player}", player.getName()))) {
               plugin.getLogger().warning(Lang.text("hardening.shop.log_command", player.getUniqueId(), offer.item.id, dispatched + 1));
               return Delivery.afterRejectedCommand(itemDelivered, dispatched);
            }
            ++dispatched;
         }
      } catch (RuntimeException ex) {
         // Inventory APIs or a command may throw after applying side effects.
         plugin.getLogger().log(Level.SEVERE, Lang.text("hardening.shop.log_uncertain", player.getUniqueId(), offer.item.id), ex);
         return itemDelivered || dispatched > 0 ? Delivery.PARTIAL_FAILURE : Delivery.UNCERTAIN;
      }
      return dispatched > 0 ? Delivery.COMMANDS_DISPATCHED : Delivery.DELIVERED;
   }

   enum Delivery {
      DELIVERED, COMMANDS_DISPATCHED, FAILED, PARTIAL_FAILURE, UNCERTAIN;

      static Delivery afterRejectedCommand(boolean itemDelivered, int dispatched) {
         return itemDelivered || dispatched > 0 ? PARTIAL_FAILURE : FAILED;
      }
   }

   record Offer(Shop.Item item, long cost, String label, List<String> lore, ItemStack reward, List<String> commands) {
      static Offer snapshot(Shop.Item item) {
         return new Offer(item, item.cost, item.label(), List.copyOf(item.displayLore()), item.reward(), List.copyOf(item.commands));
      }

      boolean matchesCurrent() {
         return cost == item.cost && label.equals(item.label()) && lore.equals(item.displayLore())
            && Objects.equals(reward, item.reward()) && commands.equals(item.commands);
      }

      boolean deliverable() {
         return (reward != null || !commands.isEmpty())
            && (reward == null || (!reward.getType().isAir() && reward.getAmount() > 0))
            && commands.stream().noneMatch(String::isBlank);
      }
   }

   static String plain(String var0) {
      return var0 == null ? "" : ChatColor.stripColor(Msg.c(var0));
   }

   public static final class Holder implements InventoryHolder {
      final Map<Integer, Offer> slots = new LinkedHashMap<>();
      final UUID viewer;
      final Shop shop;
      private Inventory inv;
      boolean purchaseQueued;

      Holder(UUID viewer, Shop shop) {
         this.viewer = viewer;
         this.shop = shop;
      }

      void bind(Inventory var1) {
         this.inv = var1;
      }

      @Override
      public @org.jetbrains.annotations.NotNull Inventory getInventory() {
         return Objects.requireNonNull(this.inv, "Inventory must be bound before use");
      }
   }
}
