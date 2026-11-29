package com.minevegascasino.plugin.games.poker;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.data.RankGui;
import com.minevegascasino.plugin.economy.Points;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public final class PokerLobby {
   public static final int SEATS = 3;
   private static final String[] SEAT_KEYS = {"left", "middle", "right"};
   private static final int SIZE = 45;
   private static final int[] SEAT_SLOT = new int[]{11, 13, 15};
   private static final int BAND_FROM = 9;
   private static final int BAND_TO = 17;
   private static final int GUIDE_SLOT = 17;
   private static final int BET_SLOT = 20;
   private static final int BET_MAX = 5;
   private static final int SOLO_SLOT = 29;
   private static final int ODDS_SLOT = 33;
   private static final int START_SLOT = 40;
   private static final int CLOSE_SLOT = 8;
   private final Machine machine;
   private final UUID[] seats = new UUID[3];
   private final String[] names = new String[3];
   private int ante;

   public PokerLobby(Machine var1, int var2) {
      this.machine = var1;
      this.ante = Math.max(1, var2);
   }

   public static String seatName(int var0) {
      return Lang.text("poker.lobby.seat." + SEAT_KEYS[Math.clamp(var0, 0, SEAT_KEYS.length - 1)]);
   }

   public Machine machine() {
      return this.machine;
   }

   public int ante() {
      return this.ante;
   }

   public void ante(int var1) {
      this.ante = Math.max(1, var1);
   }

   public UUID seat(int var1) {
      return var1 >= 0 && var1 < 3 ? this.seats[var1] : null;
   }

   public String name(int var1) {
      return var1 >= 0 && var1 < 3 ? this.names[var1] : null;
   }

   public int count() {
      int var1 = 0;

      for (UUID var5 : this.seats) {
         if (var5 != null) {
            var1++;
         }
      }

      return var1;
   }

   public int seatOf(UUID var1) {
      for (int var2 = 0; var2 < 3; var2++) {
         if (var1.equals(this.seats[var2])) {
            return var2;
         }
      }

      return -1;
   }

   public boolean has(UUID var1) {
      return this.seatOf(var1) >= 0;
   }

   public UUID host() {
      for (UUID var4 : this.seats) {
         if (var4 != null) {
            return var4;
         }
      }

      return null;
   }

   public boolean isHost(UUID var1) {
      UUID var2 = this.host();
      return var2 != null && var2.equals(var1);
   }

   public int sit(Player var1) {
      int var2 = this.seatOf(var1.getUniqueId());
      if (var2 >= 0) {
         return var2;
      }

      for (int var3 = 0; var3 < 3; var3++) {
         if (this.seats[var3] == null) {
            this.seats[var3] = var1.getUniqueId();
            this.names[var3] = var1.getName();
            return var3;
         }
      }

      return -1;
   }

   public boolean leave(UUID var1) {
      int var2 = this.seatOf(var1);
      if (var2 < 0) {
         return false;
      }

      this.seats[var2] = null;
      this.names[var2] = null;
      return true;
   }

   public void clear() {
      for (int var1 = 0; var1 < 3; var1++) {
         this.seats[var1] = null;
         this.names[var1] = null;
      }
   }

   public List<Player> onlinePlayers() {
      ArrayList<Player> var1 = new ArrayList<>(3);

      for (UUID var5 : this.seats) {
         if (var5 != null) {
            Player var6 = Bukkit.getPlayer(var5);
            if (var6 != null) {
               var1.add(var6);
            }
         }
      }

      return var1;
   }

   public void prune() {
      for (int var1 = 0; var1 < 3; var1++) {
         if (this.seats[var1] != null && Bukkit.getPlayer(this.seats[var1]) == null) {
            this.seats[var1] = null;
            this.names[var1] = null;
         }
      }
   }

   public static void open(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      PokerLobby var3 = var0.lobby(var2);
      var3.prune();
      PokerLobby.Holder var4 = new PokerLobby.Holder(var2);
      Inventory var5 = Bukkit.createInventory(var4, 45, Msg.c(Lang.text("poker.lobby.title", var2.name)));
      var4.bind(var5);
      ItemStack var6 = WheelGui.item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());

      for (int var7 = 0; var7 < 45; var7++) {
         var5.setItem(var7, var6);
      }

      ItemStack var21 = WheelGui.item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());

      for (int var8 = 9; var8 <= 17; var8++) {
         var5.setItem(var8, var21);
      }

      int var22 = var3.seatOf(var1.getUniqueId());
      SlotConfig var9 = var0.cfg();
      var5.setItem(
         0,
         WheelGui.item(
            Material.BOOK,
            Lang.text("poker.lobby.rules.heading"),
            List.of(
               Lang.text("poker.lobby.rules.seat"),
               Lang.text("poker.lobby.rules.start"),
               Lang.text("poker.lobby.rules.hole_cards"),
               Lang.text("poker.lobby.rules.turn"),
               Lang.text("poker.lobby.rules.call"),
               Lang.text("poker.lobby.rules.showdown"),
               "",
               Lang.text("poker.lobby.rules.rake")
            )
         )
      );
      long var10 = var3.ante() * 2L * Math.max(2, var3.count());
      Points var12 = var0.points();
      long var13 = var12 == null ? 0L : var12.get(var1.getUniqueId());
      ArrayList<String> var15 = new ArrayList<>();
      var15.add(Lang.text("poker.lobby.ante", WheelGui.fmt(var3.ante())));
      var15.add(var22 < 0
         ? Lang.text("poker.lobby.not_seated", var3.count())
         : Lang.text("poker.lobby.seated", var3.count(), seatName(var22), var22 + 1));
      var15.add("");
      var15.add(Lang.text("poker.lobby.pot_example", WheelGui.fmt(var10)));
      var15.add(Lang.text("poker.lobby.payout_example", WheelGui.fmt((long)(var10 * 0.8))));
      var15.add("");
      var15.add(Lang.text("poker.lobby.points", Points.fmt(var13), var9.pointsPer));
      var15.add(Lang.text("poker.lobby.machine_totals", var2.spins, WheelGui.fmt(var2.moneyIn), WheelGui.fmt(var2.moneyOut)));
      var5.setItem(4, WheelGui.item(Material.SUNFLOWER, Lang.text("poker.lobby.heading"), var15));
      RankGui.addEntry(var0, var5, var2);
      var5.setItem(8, WheelGui.item(Material.BARRIER, Lang.text("poker.gui.close"), List.of()));

      for (int var16 = 0; var16 < 3; var16++) {
         var5.setItem(SEAT_SLOT[var16], seatCard(var3, var1, var16));
      }

      var5.setItem(17, WheelGui.item(Material.OAK_STAIRS, Lang.text("poker.lobby.seat_map.heading"), List.of(Lang.text("poker.lobby.seat_map.left"), Lang.text("poker.lobby.seat_map.middle"), Lang.text("poker.lobby.seat_map.right"))));
      List<Integer> var23 = var9.tiers;

      for (int var17 = 0; var17 < var23.size() && var17 < 5; var17++) {
         int var18 = var23.get(var17);
         ArrayList<String> var19 = new ArrayList<>(1);
         if (var3.count() > 1) {
            var19.add(Lang.text("poker.lobby.ante_locked"));
         } else if (var3.host() != null && !var3.isHost(var1.getUniqueId())) {
            var19.add(Lang.text("poker.lobby.host_sets_ante"));
         }

         var5.setItem(20 + var17, WheelGui.betButton(var18 == var3.ante(), var17, var18, var19));
      }

      UUID var24 = var3.host();
      boolean var25 = var24 != null && var24.equals(var1.getUniqueId());
      boolean var26 = var25 && var3.count() >= 2 && !var2.busy;
      ArrayList<String> var20 = new ArrayList<>(2);
      if (!var25) {
         var20.add(var24 == null ? Lang.text("poker.lobby.sit_first") : Lang.text("poker.lobby.only_host_deals", var3.name(var3.seatOf(var24))));
      } else if (var3.count() < 2) {
         var20.add(Lang.text("poker.lobby.players_needed", 2 - var3.count()));
      } else {
         var20.add(Lang.text("poker.lobby.ready"));
      }

      var20.add(Lang.text("poker.lobby.charge_ante", WheelGui.fmt(var3.ante())));
      var5.setItem(40, WheelGui.item(var26 ? Material.EMERALD_BLOCK : Material.GRAY_CONCRETE, var26 ? Lang.text("poker.lobby.deal") : Lang.text("poker.lobby.deal_disabled"), var20));
      var5.setItem(29, WheelGui.item(Material.GOLD_INGOT, Lang.text("poker.lobby.play_solo"), List.of(Lang.text("poker.lobby.solo_no_wait"), Lang.text("poker.lobby.solo_rules"))));
      var5.setItem(33, WheelGui.item(Material.PAPER, Lang.text("poker.gui.pay_table"), PokerGui.payTableLore(var3.ante())));
      var1.openInventory(var5);
   }

   private static ItemStack seatCard(PokerLobby var0, Player var1, int var2) {
      String var3 = Lang.text("poker.lobby.seat_card.heading", var2 + 1, seatName(var2));
      String var4 = Lang.text("poker.lobby.seat_card.location", seatName(var2));
      UUID var5 = var0.seat(var2);
      if (var5 == null) {
         return WheelGui.item(Material.WHITE_CONCRETE, "&f&l" + var3, List.of(Lang.text("poker.lobby.seat_card.empty"), "", Lang.text("poker.lobby.seat_card.select"), var4));
      }

      if (var5.equals(var1.getUniqueId())) {
         ItemStack var8 = WheelGui.item(Material.LIME_CONCRETE, "&a&l" + var3, List.of(Lang.text("poker.lobby.seat_card.yours"), Lang.text("poker.lobby.seat_card.leave"), var4));
         ItemMeta var9 = var8.getItemMeta();
         if (var9 != null) {
            var9.setEnchantmentGlintOverride(Boolean.TRUE);
            var8.setItemMeta(var9);
         }

         return var8;
      } else {
         boolean var6 = var0.isHost(var5);
         ArrayList<String> var7 = new ArrayList<>(3);
         var7.add("&f" + var0.name(var2));
         var7.add(var6 ? Lang.text("poker.lobby.seat_card.host") : Lang.text("poker.lobby.seat_card.waiting"));
         var7.add(var4);
         return WheelGui.item(var6 ? Material.ORANGE_CONCRETE : Material.LIGHT_BLUE_CONCRETE, (var6 ? "&6&l" : "&b&l") + var3, var7);
      }
   }

   public static void click(MineVegasCasinoPlugin var0, Player var1, InventoryClickEvent var2, Inventory var3, PokerLobby.Holder var4) {
      var2.setCancelled(true);
      if (var2.getClickedInventory() == var3) {
         Machine var5 = var4.machine;
         PokerLobby var6 = var0.lobby(var5);
         int var7 = var2.getRawSlot();
         if (var7 == 8) {
            var1.closeInventory();
         } else if (var7 == 7) {
            RankGui.open(var0, var1, var5);
         } else {
            int var8 = -1;

            for (int var9 = 0; var9 < SEAT_SLOT.length; var9++) {
               if (var7 == SEAT_SLOT[var9]) {
                  var8 = var9;
                  break;
               }
            }

            if (var8 >= 0) {
               int var12 = var8;
               if (var5.busy) {
                  var0.msg().send(var1, Lang.text("poker.lobby.message.round_in_progress"));
               } else {
                  if (var6.seatOf(var1.getUniqueId()) == var12) {
                     var6.leave(var1.getUniqueId());
                     var0.msg().send(var1, Lang.text("poker.lobby.message.left", var12 + 1));
                  } else {
                     if (var6.seat(var12) != null) {
                        var0.msg().send(var1, Lang.text("poker.lobby.message.seat_taken"));
                        return;
                     }

                     if (!var1.hasPermission("minevegascasino.use")) {
                        var0.msg().send(var1, Lang.text("poker.lobby.message.no_permission"));
                        return;
                     }

                     int var13 = var6.sit(var1);
                     if (var13 < 0) {
                        var0.msg().send(var1, Lang.text("poker.lobby.message.full"));
                        return;
                     }

                     var0.msg().send(var1, Lang.text("poker.lobby.message.seated", var13 + 1, seatName(var13)));
                  }

                  open(var0, var1, var5);
               }
            } else if (var7 >= 20 && var7 < 25) {
               int var11 = var7 - 20;
               List<Integer> var10 = var0.cfg().tiers;
               if (var11 < var10.size()) {
                  if (var6.host() != null && !var6.isHost(var1.getUniqueId())) {
                     var0.msg().send(var1, Lang.text("poker.lobby.message.host_sets_ante"));
                  } else if (var6.count() > 1) {
                     var0.msg().send(var1, Lang.text("poker.lobby.message.ante_locked"));
                  } else {
                     var6.ante(var10.get(var11));
                     var0.setBet(var1, var6.ante());
                     open(var0, var1, var5);
                  }
               }
            } else if (var7 == 40) {
               start(var0, var1, var5);
            } else {
               if (var7 == 29) {
                  var1.closeInventory();
                  PokerGui.open(var0, var1, var5);
               }
            }
         }
      }
   }

   private static void start(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      PokerLobby var3 = var0.lobby(var2);
      if (!var0.cfg().ready()) {
         var0.msg().send(var1, Lang.text("poker.lobby.message.invalid_config"));
      } else if (var2.busy) {
         var0.msg().send(var1, Lang.text("poker.lobby.message.busy"));
      } else if (!var3.isHost(var1.getUniqueId())) {
         var0.msg().send(var1, Lang.text("poker.lobby.message.only_host_deals"));
      } else {
         var3.prune();
         List<Player> var4 = var3.onlinePlayers();
         if (var4.size() < 2) {
            var0.msg().send(var1, Lang.text("poker.lobby.message.not_enough_players"));
         } else {
            World var5 = Bukkit.getWorld(var2.worldName);

            for (Player var12 : var4) {
               if (!var12.hasPermission("minevegascasino.use")) {
                  var0.msg().send(var1, Lang.text("poker.lobby.message.player_no_permission", var12.getName()));
                  return;
               }

               if (var5 == null || !var12.getWorld().equals(var5) || var12.getLocation().distanceSquared(var2.center(var5)) > 64.0) {
                  var0.msg().send(var1, Lang.text("poker.lobby.message.player_too_far", var12.getName()));
                  var0.msg().send(var12, Lang.text("poker.lobby.message.you_too_far", var2.name));
                  return;
               }

               if (!var0.eco().has(var12, var3.ante())) {
                  var0.msg().send(var1, Lang.text("poker.lobby.message.player_cannot_afford", var12.getName(), var3.ante()));
                  var0.msg().send(var12, Lang.text("poker.lobby.message.you_cannot_afford", var3.ante()));
                  return;
               }

               if (var0.isSpinning(var12)) {
                  var0.msg().send(var1, Lang.text("poker.lobby.message.player_pending", var12.getName()));
                  return;
               }
            }

            int var11 = var3.ante();
            ArrayList<PokerRound.Sit> var7 = new ArrayList<>(var4.size());

            for (Player var9 : var4) {
               int var10 = var3.seatOf(var9.getUniqueId());
               var7.add(new PokerRound.Sit(var9, Math.max(0, var10)));
            }

            var3.clear();

            for (Player var14 : var4) {
               if (var14.getOpenInventory().getTopInventory().getHolder() instanceof PokerLobby.Holder) {
                  var14.closeInventory();
               }
            }

            if (!PokerRound.start(var0, var2, var11, var7)) {
               var0.msg().send(var1, Lang.text("poker.lobby.message.deal_failed"));
            }

         }
      }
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
      public @org.jetbrains.annotations.NotNull Inventory getInventory() {
         return java.util.Objects.requireNonNull(this.inv, "Inventory must be bound before use");
      }
   }
}
