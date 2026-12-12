package com.minevegascasino.plugin.games.poker;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.data.RankGui;
import com.minevegascasino.plugin.economy.Points;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineRef;
import com.minevegascasino.plugin.machine.MachineView;
import com.minevegascasino.plugin.util.Sched;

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
   private final java.util.LinkedHashSet<UUID> joined = new java.util.LinkedHashSet<>();
   private volatile long version;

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

   public synchronized int ante() {
      return this.ante;
   }

   public synchronized void ante(int var1) {
      int next = Math.max(1, var1);
      if (this.ante != next) { this.ante = next; this.version++; }
   }

   public synchronized UUID seat(int var1) {
      return var1 >= 0 && var1 < 3 ? this.seats[var1] : null;
   }

   public synchronized String name(int var1) {
      return var1 >= 0 && var1 < 3 ? this.names[var1] : null;
   }

   public synchronized int count() {
      int var1 = 0;

      for (UUID var5 : this.seats) {
         if (var5 != null) {
            var1++;
         }
      }

      return var1;
   }

   public synchronized int seatOf(UUID var1) {
      for (int var2 = 0; var2 < 3; var2++) {
         if (var1.equals(this.seats[var2])) {
            return var2;
         }
      }

      return -1;
   }

   public synchronized boolean has(UUID var1) {
      return this.seatOf(var1) >= 0;
   }

   public synchronized UUID host() {
      return this.joined.stream().filter(this::has).findFirst().orElse(null);
   }

   public synchronized boolean isHost(UUID var1) {
      UUID var2 = this.host();
      return var2 != null && var2.equals(var1);
   }

   public synchronized int sit(Player player) {
      int current = this.seatOf(player.getUniqueId());
      if (current >= 0) return current;
      for (int index = 0; index < SEATS; index++) if (this.seats[index] == null) return this.sitAt(player, index);
      return -1;
   }

   public synchronized int sitAt(Player player, int index) {
      if (index < 0 || index >= SEATS) return -1;
      UUID id = player.getUniqueId();
      if (this.seats[index] != null && !id.equals(this.seats[index])) return -1;
      int old = this.seatOf(id);
      if (old >= 0 && old != index) { this.seats[old] = null; this.names[old] = null; }
      this.seats[index] = id;
      this.names[index] = player.getName();
      this.joined.add(id);
      this.version++;
      return index;
   }

   public synchronized boolean leave(UUID var1) {
      int var2 = this.seatOf(var1);
      if (var2 < 0) {
         return false;
      }

      this.seats[var2] = null;
      this.names[var2] = null;
      this.joined.remove(var1);
      this.version++;
      return true;
   }

   public synchronized void clear() {
      this.joined.clear();
      this.version++;
      for (int var1 = 0; var1 < 3; var1++) {
         this.seats[var1] = null;
         this.names[var1] = null;
      }
   }

   public synchronized List<Player> onlinePlayers() {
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

   public synchronized void prune() {
      for (int var1 = 0; var1 < 3; var1++) {
         if (this.seats[var1] != null && Bukkit.getPlayer(this.seats[var1]) == null) {
            this.leave(this.seats[var1]);
         }
      }
   }

   public static void open(MineVegasCasinoPlugin var0, Player var1, Machine var2) {
      if (!var0.machines().isCurrent(var2)) { var1.closeInventory(); return; }
      PokerRound active = var0.roundTask(var2);
      if (active != null) {
         var seat = active.seatOf(var1.getUniqueId());
         if (seat != null && !active.over() && active.dealt()) PokerRound.openTurn(var0, var1, active, seat);
         else var0.msg().send(var1, Lang.text("hardening.listeners.round_occupied"));
         return;
      }
      PokerLobby var3 = var0.lobby(var2);
      if (var3 == null) { var1.closeInventory(); return; }
      var3.prune();
      PokerLobby.Holder var4 = new PokerLobby.Holder(var2, var3, var1.getUniqueId());
      Inventory var5 = Bukkit.createInventory(var4, 45, Msg.component(Lang.text("poker.lobby.title", var2.name)));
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
            Lang.text("game.common.how-to"),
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
      var15.add(Lang.text("game.common.balance", WheelGui.fmt(var0.eco().balance(var1))));
      var15.add(Lang.text("poker.lobby.ante", WheelGui.fmt(var3.ante())));
      var15.add(Lang.text("poker.lobby.bet-hint"));
      var15.add(var22 < 0
         ? Lang.text("poker.lobby.not_seated", var3.count())
         : Lang.text("poker.lobby.seated", var3.count(), seatName(var22), var22 + 1));
      var15.add("");
      var15.add(Lang.text("poker.lobby.pot_example", WheelGui.fmt(var10)));
      var15.add(Lang.text("poker.lobby.payout_example", WheelGui.fmt((long)(var10 * 0.8))));
      var15.add("");
      var15.add(Lang.text("poker.lobby.points", Points.fmt(var13), var9.pointsPer));
      var15.add(Lang.text("poker.lobby.machine_totals", var2.totals().spins(), WheelGui.fmt(var2.totals().moneyIn()), WheelGui.fmt(var2.totals().moneyOut())));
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

         var5.setItem(20 + var17, WheelGui.betButton(var9.betIcon(var18), var18 == var3.ante(), var18, var19));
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
      var5.setItem(40, var26
         ? WheelGui.currencyItem(var9.dealIcon, Lang.text("poker.lobby.deal"), var20)
         : WheelGui.item(Material.GRAY_CONCRETE, Lang.text("poker.lobby.deal_disabled"), var20));
      var5.setItem(29, WheelGui.currencyItem(var9.currencyIcon, Lang.text("poker.lobby.play_solo"), List.of(Lang.text("poker.lobby.solo_no_wait"), Lang.text("poker.lobby.solo_rules"))));
      var5.setItem(33, WheelGui.item(Material.PAPER, Lang.text("poker.gui.pay_table"), PokerGui.payTableLore(var3.ante(), var2, var1.getUniqueId())));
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

   public static void click(MineVegasCasinoPlugin plugin, Player player, InventoryClickEvent event, Inventory top, Holder holder) {
      boolean cancelled = event.isCancelled();
      event.setCancelled(true);
      if (cancelled || event.getClickedInventory() != top || !holder.owner.equals(player.getUniqueId()) || holder.queued
         || !holder.machineRef().isCurrent(plugin.machines()) || !player.hasPermission("minevegascasino.use")) return;
      holder.queued = true;
      com.minevegascasino.plugin.util.Sched.playerLater(plugin, player, () -> {
         holder.queued = false;
         if (!holder.machineRef().isCurrent(plugin.machines()) || !player.isOnline() || player.getOpenInventory().getTopInventory() != top || !player.hasPermission("minevegascasino.use")) return;
         clickNow(plugin, player, event, top, holder);
      }, 1L);
   }

   private static void clickNow(MineVegasCasinoPlugin var0, Player var1, InventoryClickEvent var2, Inventory var3, PokerLobby.Holder var4) {
      var2.setCancelled(true);
      if (!var4.machineRef().isCurrent(var0.machines())) { var1.closeInventory(); return; }
      if (var2.getClickedInventory() == var3) {
         Machine var5 = var4.machine;
         PokerLobby var6 = var0.lobby(var5);
         if (var6 == null) { var1.closeInventory(); return; }
         var6.prune();
         if (var4.lobby != var6 || var4.version != var6.version || var5.busy || var0.machines().get(var5.name) != var5) {
            var1.closeInventory();
            if (var4.machineRef().isCurrent(var0.machines()) && !var5.busy) open(var0, var1, var5);
            return;
         }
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
               if (var5.busy) {
                  var0.msg().send(var1, Lang.text("poker.lobby.message.round_in_progress"));
               } else {
                  if (var6.seatOf(var1.getUniqueId()) == var8) {
                     var6.leave(var1.getUniqueId());
                     var0.msg().send(var1, Lang.text("poker.lobby.message.left", var8 + 1));
                  } else {
                     if (var6.seat(var8) != null) {
                        var0.msg().send(var1, Lang.text("poker.lobby.message.seat_taken"));
                        return;
                     }

                     if (!var1.hasPermission("minevegascasino.use")) {
                        var0.msg().send(var1, Lang.text("poker.lobby.message.no_permission"));
                        return;
                     }

                     int var13 = var6.sitAt(var1, var8);
                     if (var13 < 0) {
                        var0.msg().send(var1, Lang.text("poker.lobby.message.full"));
                        return;
                     }

                     var0.msg().send(var1, Lang.text("poker.lobby.message.seated", var13 + 1, seatName(var13)));
                  }

                  refresh(var0, var5);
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

   private static void start(MineVegasCasinoPlugin plugin, Player host, Machine machine) {
      if (!plugin.machines().isCurrent(machine)) { host.closeInventory(); return; }
      PokerLobby lobby = plugin.lobby(machine);
      if (lobby == null) return;
      if (!plugin.cfg().ready() || machine.busy || !lobby.isHost(host.getUniqueId())) return;
      lobby.prune();
      List<Player> players = lobby.onlinePlayers();
      if (players.size() < 2) {
         plugin.msg().send(host, Lang.text("poker.lobby.message.not_enough_players"));
         return;
      }
      MachineRef ref = MachineRef.capture(machine);
      long version = lobby.version;
      int ante = lobby.ante();
      List<PokerRound.Sit> participants = new ArrayList<>();
      for (Player player : players) participants.add(new PokerRound.Sit(player, lobby.seatOf(player.getUniqueId())));
      java.util.concurrent.atomic.AtomicInteger remaining = new java.util.concurrent.atomic.AtomicInteger(players.size());
      java.util.concurrent.atomic.AtomicBoolean failed = new java.util.concurrent.atomic.AtomicBoolean();
      java.util.concurrent.atomic.AtomicBoolean completed = new java.util.concurrent.atomic.AtomicBoolean();
      // Expiry owns no money/reservations and cannot retry or launch a late round.
      Sched.later(plugin, () -> completed.set(true), 60L);
      for (Player player : players) Sched.player(plugin, player, () -> {
         World world = Bukkit.getWorld(machine.worldName);
         if (!ref.isCurrent(plugin.machines()) || !player.isOnline() || !player.hasPermission("minevegascasino.use")
            || world == null || !player.getWorld().equals(world) || player.getLocation().distanceSquared(machine.center(world)) > 64.0
            || plugin.isSpinning(player) || !plugin.eco().has(player, ante)) failed.set(true);
         if (remaining.decrementAndGet() != 0 || !completed.compareAndSet(false, true)) return;
         if (failed.get()) {
            PokerRound.tell(plugin, host, Lang.text("poker.lobby.message.deal_failed"));
            return;
         }
         org.bukkit.Location at = machine.at();
         if (at == null) return;
         Sched.runAt(plugin, at, () -> {
            if (!ref.isCurrent(plugin.machines()) || lobby.version != version || machine.busy) return;
            if (PokerRound.start(plugin, machine, ante, participants)) {
               lobby.clear();
               for (Player viewer : players) Sched.player(plugin, viewer, () -> {
                  if (viewer.getOpenInventory().getTopInventory().getHolder() instanceof MachineView view
                     && view.machineRef().equals(ref)) viewer.closeInventory();
               });
            } else {
               PokerRound.tell(plugin, host, Lang.text("poker.lobby.message.deal_failed"));
               refresh(plugin, machine);
            }
         });
      });
   }

   public static void refresh(MineVegasCasinoPlugin plugin, Machine machine) {
      if (!plugin.machines().isCurrent(machine)) return;
      MachineRef ref = MachineRef.capture(machine);
      for (Player viewer : Bukkit.getOnlinePlayers()) {
         com.minevegascasino.plugin.util.Sched.player(plugin, viewer, () -> {
            if (ref.isCurrent(plugin.machines()) && viewer.getOpenInventory().getTopInventory().getHolder() instanceof Holder holder
               && holder.machine == machine && holder.machineRef().equals(ref))
               open(plugin, viewer, machine);
         });
      }
   }

   public static final class Holder implements InventoryHolder, MachineView {
      private final MachineRef ref;

      @Override
      public MachineRef machineRef() { return this.ref; }
      public final Machine machine;
      private Inventory inv;
      private final PokerLobby lobby;
      private final long version;
      private final UUID owner;
      private boolean queued;

      Holder(Machine machine, PokerLobby lobby, UUID owner) {
         this.machine = machine;
         this.ref = MachineRef.capture(machine);
         this.owner = owner;
         this.lobby = lobby;
         this.version = lobby.version;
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
