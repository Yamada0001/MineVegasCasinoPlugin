package com.minevegascasino.plugin.machine;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.data.RankGui;
import com.minevegascasino.plugin.games.blackjack.BlackjackGui;
import com.minevegascasino.plugin.games.blackjack.BlackjackTask;
import com.minevegascasino.plugin.games.derby.DerbyGui;
import com.minevegascasino.plugin.games.plinko.PlinkoGui;
import com.minevegascasino.plugin.games.poker.PokerGui;
import com.minevegascasino.plugin.games.poker.PokerLobby;
import com.minevegascasino.plugin.games.poker.PokerRound;
import com.minevegascasino.plugin.games.poker.PokerTask;
import com.minevegascasino.plugin.games.roulette.RouletteGui;
import com.minevegascasino.plugin.games.slot.SlotGui;
import com.minevegascasino.plugin.games.wheel.WheelGui;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.shop.PointsGui;
import com.minevegascasino.plugin.shop.ShopEdit;
import com.minevegascasino.plugin.util.Sched;

import java.util.List;
import org.bukkit.event.inventory.ClickType;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

public final class Listeners implements Listener {
   private final MineVegasCasinoPlugin plugin;
   private final Map<UUID, Long> lastOpen = new ConcurrentHashMap<>();
   private static final long OPEN_COOLDOWN_MS = 300L;

   public Listeners(MineVegasCasinoPlugin var1) {
      this.plugin = var1;
   }

   @EventHandler
   public void onQuit(PlayerQuitEvent var1) {
      this.lastOpen.remove(var1.getPlayer().getUniqueId());
      this.plugin.leavePokerLobbies(var1.getPlayer().getUniqueId());
      ShopEdit.invalidate(var1.getPlayer().getUniqueId());
   }

   @EventHandler
   public void onJoin(org.bukkit.event.player.PlayerJoinEvent var1) {
      // Reconnect support: re-open the running game GUI so a dropped player can resume their turn.
      Player player = var1.getPlayer();
      Sched.playerLater(this.plugin, player, () -> {
         if (!player.isOnline()) return;
         this.plugin.gameResults().deliver(this.plugin, player);
         if (!player.hasPermission("minevegascasino.use")) return;
         for (var activeTask : this.plugin.running()) {
            if (!activeTask.participantIds().contains(player.getUniqueId()) || !this.plugin.taskActive(activeTask)) continue;
            Machine machine = activeTask.machine();
            if (!machine.busy || !machine.worldName.equals(player.getWorld().getName())
                || this.plugin.machines().tooFarToUse(player, machine)) continue;
            switch (machine.kind) {
               case BLACKJACK -> {
                  BlackjackTask task = this.plugin.blackjackTask(machine);
                  if (task != null && task.playerId().equals(player.getUniqueId())) BlackjackGui.openTurn(this.plugin, player, task);
               }
               case POKER -> {
                  PokerRound round = this.plugin.roundTask(machine);
                  if (round != null && round.has(player.getUniqueId())) {
                     PokerRound.Seat seat = round.seatOf(player.getUniqueId());
                     if (seat != null) PokerRound.openTurn(this.plugin, player, round, seat);
                  } else {
                     PokerTask task = this.plugin.pokerTask(machine);
                     if (task != null && task.playerId().equals(player.getUniqueId())) PokerGui.openTurn(this.plugin, player, task);
                  }
               }
               case SICBO, MINES, SCRATCH, PRESSDICE, MEMORY, VOYAGE ->
                  this.plugin.arcade().resume(player, machine);
               case SLOT -> SlotGui.openPanel(this.plugin, player, machine);
               case WHEEL -> WheelGui.openPanel(this.plugin, player, machine);
               case DERBY -> DerbyGui.open(this.plugin, player, machine);
               case PLINKO -> PlinkoGui.open(this.plugin, player, machine);
               case ROULETTE -> RouletteGui.open(this.plugin, player, machine);
            }
            break;
         }
      }, 20L);
   }

   @EventHandler
   public void onChunkLoad(ChunkLoadEvent var1) {
      if (this.plugin.machines().hasMachineAtChunk(var1.getWorld(), var1.getChunk().getX(), var1.getChunk().getZ())) {
         World var2 = var1.getWorld();
         int var3 = var1.getChunk().getX();
         int var4 = var1.getChunk().getZ();
         Location var5 = new Location(var2, (var3 << 4) + 8, 0.0, (var4 << 4) + 8);
         Sched.runAt(this.plugin, var5, () -> this.plugin.machines().ensureAtChunk(var2, var3, var4));
      }
   }

   @EventHandler
   public void onEntitiesLoad(org.bukkit.event.world.EntitiesLoadEvent event) {
      // Entity loads also occur in chunks with no remaining machine registry entry.
      for (Entity entity : event.getEntities()) this.plugin.machines().removeOrphan(entity);
   }

   @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
   public void onInteractEntity(PlayerInteractEntityEvent var1) {
      if (var1.getHand() == EquipmentSlot.HAND) {
         Machine var2 = this.plugin.machines().machineOf(var1.getRightClicked());
         if (var2 != null) {
            var1.setCancelled(true);
            Player var3 = var1.getPlayer();
            if (!var3.hasPermission("minevegascasino.use")) {
               this.plugin.msg().send(var3, Lang.text("hardening.listeners.denied"));
            } else if (this.plugin.machines().tooFarToUse(var3, var2)) {
               var3.sendActionBar(LegacyComponentSerializer.legacyAmpersand().deserialize(Lang.text("hardening.listeners.distance")));
            } else {
               long var4 = System.currentTimeMillis();
               Long var6 = this.lastOpen.put(var3.getUniqueId(), var4);
               if (var6 == null || var4 - var6 >= 300L) {
                  switch (var2.kind) {
                     case WHEEL:
                        WheelGui.openPanel(this.plugin, var3, var2);
                        break;
                     case DERBY:
                        DerbyGui.open(this.plugin, var3, var2);
                        break;
                     case PLINKO:
                        PlinkoGui.open(this.plugin, var3, var2);
                        break;
                     case ROULETTE:
                        RouletteGui.open(this.plugin, var3, var2);
                        break;
                     case BLACKJACK:
                        BlackjackTask var9 = this.plugin.blackjackTask(var2);
                        if (var9 == null) {
                           BlackjackGui.open(this.plugin, var3, var2);
                        } else if (var9.playerId().equals(var3.getUniqueId())) {
                           BlackjackGui.openTurn(this.plugin, var3, var9);
                        } else {
                           this.plugin.msg().send(var3, Lang.text("hardening.listeners.occupied"));
                        }
                        break;
                     case POKER:
                        PokerRound var7 = this.plugin.roundTask(var2);
                        if (var7 != null) {
                           if (!var7.has(var3.getUniqueId())) {
                              this.plugin.msg().send(var3, Lang.text("hardening.listeners.round_occupied"));
                           } else if (var7.over()) {
                              this.plugin.msg().send(var3, Lang.text("hardening.listeners.round_over"));
                           } else if (!var7.dealt()) {
                              this.plugin.msg().send(var3, Lang.text("hardening.listeners.dealing"));
                           } else {
                              PokerRound.Seat seat = var7.seatOf(var3.getUniqueId());
                              if (seat == null) {
                                 var3.closeInventory();
                                 return;
                              }
                              PokerRound.openTurn(this.plugin, var3, var7, seat);
                              if (!var7.canAct(var3.getUniqueId())) {
                                 this.plugin.msg().send(var3, Lang.text("hardening.listeners.not_turn"));
                              }
                           }

                           return;
                        }

                        PokerTask var8 = this.plugin.pokerTask(var2);
                        if (var8 == null) {
                           PokerLobby.open(this.plugin, var3, var2);
                        } else if (var8.playerId().equals(var3.getUniqueId())) {
                           if (!var8.canCall() && !var8.canFold()) {
                              this.plugin.msg().send(var3, Lang.text("hardening.listeners.result_pending"));
                           } else {
                              PokerGui.openTurn(this.plugin, var3, var8);
                           }
                        } else {
                           this.plugin.msg().send(var3, Lang.text("hardening.listeners.occupied"));
                        }
                        break;
                     case SICBO, MINES, SCRATCH, PRESSDICE, MEMORY, VOYAGE:
                        // The main integration supplies the arcade GUI dispatch here.
                        break;
                     default:
                        SlotGui.openPanel(this.plugin, var3, var2);
                  }
               }
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onInventoryClick(InventoryClickEvent var1) {
      Inventory var2 = var1.getView().getTopInventory();
      InventoryHolder var3 = var2.getHolder();
      if (var1.getWhoClicked() instanceof Player var4) {
         if (var3 instanceof MachineView view && !view.machineRef().isCurrent(this.plugin.machines())) {
            var1.setCancelled(true);
            Sched.player(this.plugin, var4, () -> {
               if (var4.getOpenInventory().getTopInventory() == var2) var4.closeInventory();
            });
            return;
         }
         // Extension point: dispatch future machine-specific holders after this shared epoch guard.
         if (isGameView(var3)) {
            if (var1.isCancelled()) {
               return;
            }
            if (!var4.hasPermission("minevegascasino.use")) {
               var1.setCancelled(true);
               this.plugin.msg().send(var4, Lang.text("hardening.listeners.denied"));
               return;
            }
            if (var3 instanceof MachineView view && !(var3 instanceof RankGui.Holder)
                && this.plugin.machines().tooFarToUse(var4, view.machine())) {
               var1.setCancelled(true);
               Sched.playerLater(this.plugin, var4, () -> {
                  if (var4.getOpenInventory().getTopInventory() != var2) return;
                  var4.closeInventory();
                  this.plugin.msg().send(var4, Lang.text("hardening.listeners.distance"));
               }, 1L);
               return;
            }
            if (var1.getClick() != ClickType.LEFT && var1.getClick() != ClickType.RIGHT) {
               var1.setCancelled(true);
               return;
            }
         }
         if (var3 instanceof SlotGui.Holder var18) {
            this.clickSlot(this.plugin, var4, var1, var2, var18);
         } else if (var3 instanceof WheelGui.Holder var6) {
            this.clickWheel(this.plugin, var4, var1, var2, var6);
         } else if (var3 instanceof DerbyGui.Holder var7) {
            this.clickDerby(this.plugin, var4, var1, var2, var7);
         } else if (var3 instanceof PlinkoGui.Holder var8) {
            this.clickPlinko(this.plugin, var4, var1, var2, var8);
         } else if (var3 instanceof RouletteGui.Holder var9) {
            this.clickRoulette(this.plugin, var4, var1, var2, var9);
         } else if (var3 instanceof BlackjackGui.Holder var10) {
            this.clickBlackjack(this.plugin, var4, var1, var2, var10);
         } else if (var3 instanceof PokerGui.Holder var11) {
            this.clickPoker(this.plugin, var4, var1, var2, var11);
         } else if (var3 instanceof PokerLobby.Holder var12) {
            PokerLobby.click(this.plugin, var4, var1, var2, var12);
         } else if (var3 instanceof PokerRound.Holder var13) {
            PokerRound.click(this.plugin, var4, var1, var2, var13);
         } else if (var3 instanceof RankGui.Holder var14) {
            this.clickRank(this.plugin, var4, var1, var2, var14);
         } else if (var3 instanceof PointsGui.Holder var15) {
            PointsGui.click(this.plugin, var4, var1, var2, var15);
         } else if (var3 instanceof ShopEdit.ListHolder var16) {
            ShopEdit.clickList(this.plugin, var4, var1, var2, var16);
         } else if (var3 instanceof ShopEdit.ItemHolder var17) {
            ShopEdit.clickItem(this.plugin, var4, var1, var2, var17);
         }
      }
   }


   private void clickSlot(MineVegasCasinoPlugin var1, Player var2, InventoryClickEvent var3, Inventory var4, SlotGui.Holder var5) {
      var3.setCancelled(true);
      if (var3.getClickedInventory() == var4) {
         int var6 = var3.getRawSlot();
         SlotConfig var7 = var1.cfg();
         if (var5.kind == SlotGui.Kind.PANEL) {
            if (var6 == 7) {
               this.nextTick(var2, () -> RankGui.open(var1, var2, var5.machine));
            } else if (var6 == 0) {
               this.nextTick(var2, () -> SlotGui.openPaytable(var1, var2, var5.machine));
            } else if (var6 == 8) {
               var2.closeInventory();
            } else if (var6 == 22) {
               if (var1.startSpin(var2, var5.machine)) {
                  var2.closeInventory();
               }
            } else {
               int var8 = var6 - WheelGui.betStart(var7.tiers.size());
               List<Integer> var9 = var7.tiers;
               if (var8 >= 0 && var8 < var9.size() && var8 < 9) {
                  var1.setBet(var2, var9.get(var8));
                  var2.playSound(var2.getLocation(), Sound.UI_BUTTON_CLICK, 0.6F, 1.6F);
                  this.nextTick(var2, () -> SlotGui.openPanel(var1, var2, var5.machine));
               }
            }
         } else {
            if (var5.kind == SlotGui.Kind.PAYTABLE) {
               if (var6 == 40) {
                  this.nextTick(var2, () -> SlotGui.openPanel(var1, var2, var5.machine));
               } else if (var6 == 44) {
                  var2.closeInventory();
               }
            }
         }
      }
   }

   private void clickWheel(MineVegasCasinoPlugin var1, Player var2, InventoryClickEvent var3, Inventory var4, WheelGui.Holder var5) {
      var3.setCancelled(true);
      if (var3.getClickedInventory() == var4) {
         int var6 = var3.getRawSlot();
         SlotConfig var7 = var1.cfg();
         if (var5.kind == WheelGui.Kind.PANEL) {
            if (var6 == 7) {
               this.nextTick(var2, () -> RankGui.open(var1, var2, var5.machine));
            } else if (var6 == 0) {
               this.nextTick(var2, () -> WheelGui.openPaytable(var1, var2, var5.machine));
            } else if (var6 == 8) {
               var2.closeInventory();
            } else if (var6 == 22) {
               if (var1.startSpin(var2, var5.machine)) {
                  var2.closeInventory();
               }
            } else {
               int var8 = var6 - WheelGui.betStart(var7.tiers.size());
               List<Integer> var9 = var7.tiers;
               if (var8 >= 0 && var8 < var9.size() && var8 < 9) {
                  var1.setBet(var2, var9.get(var8));
                  var2.playSound(var2.getLocation(), Sound.UI_BUTTON_CLICK, 0.6F, 1.6F);
                  this.nextTick(var2, () -> WheelGui.openPanel(var1, var2, var5.machine));
               }
            }
         } else {
            if (var6 == 40) {
               this.nextTick(var2, () -> WheelGui.openPanel(var1, var2, var5.machine));
            } else if (var6 == 44) {
               var2.closeInventory();
            }
         }
      }
   }

   private void clickDerby(MineVegasCasinoPlugin var1, Player var2, InventoryClickEvent var3, Inventory var4, DerbyGui.Holder var5) {
      var3.setCancelled(true);
      if (var3.getClickedInventory() == var4) {
         int var6 = var3.getRawSlot();
         SlotConfig var7 = var1.cfg();
         if (var6 == 7) {
            this.nextTick(var2, () -> RankGui.open(var1, var2, var5.machine));
         } else if (var6 == 8) {
            var2.closeInventory();
         } else if (var6 == 24) {
            if (var1.startSpin(var2, var5.machine)) {
               var2.closeInventory();
            }
         } else {
            int var8 = var6 - WheelGui.betStart(var7.tiers.size());
            List<Integer> var9 = var7.tiers;
            if (var8 >= 0 && var8 < var9.size() && var8 < 9) {
               var1.setBet(var2, var9.get(var8));
               var2.playSound(var2.getLocation(), Sound.UI_BUTTON_CLICK, 0.6F, 1.6F);
               this.nextTick(var2, () -> DerbyGui.open(var1, var2, var5.machine));
            } else {
               int var10 = var6 - 18;
               if (var10 >= 0 && var10 < 4) {
                  var1.setLane(var2, var10);
                  var2.playSound(var2.getLocation(), Sound.UI_BUTTON_CLICK, 0.6F, 1.3F);
                  this.nextTick(var2, () -> DerbyGui.open(var1, var2, var5.machine));
               }
            }
         }
      }
   }

   private void clickPlinko(MineVegasCasinoPlugin var1, Player var2, InventoryClickEvent var3, Inventory var4, PlinkoGui.Holder var5) {
      var3.setCancelled(true);
      if (var3.getClickedInventory() == var4) {
         int var6 = var3.getRawSlot();
         SlotConfig var7 = var1.cfg();
         if (var6 == 7) {
            this.nextTick(var2, () -> RankGui.open(var1, var2, var5.machine));
         } else if (var6 == 8) {
            var2.closeInventory();
         } else if (var6 == 22) {
            if (var1.startSpin(var2, var5.machine)) {
               var2.closeInventory();
            }
         } else {
            int var8 = var6 - WheelGui.betStart(var7.tiers.size());
            List<Integer> var9 = var7.tiers;
            if (var8 >= 0 && var8 < var9.size() && var8 < 9) {
               var1.setBet(var2, var9.get(var8));
               var2.playSound(var2.getLocation(), Sound.UI_BUTTON_CLICK, 0.6F, 1.6F);
               this.nextTick(var2, () -> PlinkoGui.open(var1, var2, var5.machine));
            }
         }
      }
   }

   private void clickRoulette(MineVegasCasinoPlugin var1, Player var2, InventoryClickEvent var3, Inventory var4, RouletteGui.Holder var5) {
      var3.setCancelled(true);
      if (var3.getClickedInventory() == var4) {
         int var6 = var3.getRawSlot();
         SlotConfig var7 = var1.cfg();
         if (var6 == 7) {
            this.nextTick(var2, () -> RankGui.open(var1, var2, var5.machine));
         } else if (var6 == 8) {
            var2.closeInventory();
         } else if (var6 == 22) {
            if (var1.startSpin(var2, var5.machine)) {
               var2.closeInventory();
            }
         } else {
            int var8 = var6 - WheelGui.betStart(var7.tiers.size());
            List<Integer> var9 = var7.tiers;
            if (var8 >= 0 && var8 < var9.size() && var8 < 9) {
               var1.setBet(var2, var9.get(var8));
               var2.playSound(var2.getLocation(), Sound.UI_BUTTON_CLICK, 0.6F, 1.6F);
               this.nextTick(var2, () -> RouletteGui.open(var1, var2, var5.machine));
            } else {
               int var10 = var6 - 18;
               if (var10 >= 0 && var10 < 3) {
                  var1.setColor(var2, var10);
                  var2.playSound(var2.getLocation(), Sound.UI_BUTTON_CLICK, 0.6F, 1.2F);
                  this.nextTick(var2, () -> RouletteGui.open(var1, var2, var5.machine));
               }
            }
         }
      }
   }

   private void clickBlackjack(MineVegasCasinoPlugin var1, Player var2, InventoryClickEvent var3, Inventory var4, BlackjackGui.Holder var5) {
      var3.setCancelled(true);
      if (var3.getClickedInventory() == var4) {
         int var6 = var3.getRawSlot();
         BlackjackTask var7 = var5.task;
         if (var7 != null) {
            if (!var7.playerId().equals(var2.getUniqueId())) {
               var2.closeInventory();
            } else {
               switch (var6) {
                  case 8 -> var2.closeInventory();
                  case 11 -> {
                     var2.closeInventory();
                     this.machineAction(var5.machineRef(), var7::hit);
                  }
                  case 13 -> {
                     var2.closeInventory();
                     this.machineAction(var5.machineRef(), var7::stand);
                  }
                  case 15 -> {
                     if (var7.canDouble()) {
                        var2.closeInventory();
                        this.machineAction(var5.machineRef(), var7::doubleDown);
                     } else {
                        var2.playSound(var2.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6F, 0.8F);
                     }
                  }
                  default -> {
                  }
               }
            }
         } else {
            SlotConfig var8 = var1.cfg();
            if (var6 == 7) {
               this.nextTick(var2, () -> RankGui.open(var1, var2, var5.machine));
            } else if (var6 == 8) {
               var2.closeInventory();
            } else if (var6 == 22) {
               if (var1.startSpin(var2, var5.machine)) {
                  var2.closeInventory();
               }
            } else {
               int var9 = var6 - WheelGui.betStart(var8.tiers.size());
               List<Integer> var10 = var8.tiers;
               if (var9 >= 0 && var9 < var10.size() && var9 < 9) {
                  var1.setBet(var2, var10.get(var9));
                  var2.playSound(var2.getLocation(), Sound.UI_BUTTON_CLICK, 0.6F, 1.6F);
                  this.nextTick(var2, () -> BlackjackGui.open(var1, var2, var5.machine));
               }
            }
         }
      }
   }

   private void clickPoker(MineVegasCasinoPlugin var1, Player var2, InventoryClickEvent var3, Inventory var4, PokerGui.Holder var5) {
      var3.setCancelled(true);
      if (var3.getClickedInventory() == var4) {
         int var6 = var3.getRawSlot();
         PokerTask var7 = var5.task;
         if (var7 != null) {
            if (!var7.playerId().equals(var2.getUniqueId())) {
               var2.closeInventory();
            } else {
               switch (var6) {
                  case 8:
                     var2.closeInventory();
                     break;
                  case 11:
                     if (var7.canCall()) {
                        var2.closeInventory();
                        this.machineAction(var5.machineRef(), var7::call);
                     } else {
                        var2.playSound(var2.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6F, 0.8F);
                     }
                     break;
                  case 13:
                     if (var7.canFold()) {
                        var2.closeInventory();
                        this.machineAction(var5.machineRef(), var7::fold);
                     }
               }
            }
         } else {
            SlotConfig var8 = var1.cfg();
            if (var6 == 7) {
               this.nextTick(var2, () -> RankGui.open(var1, var2, var5.machine));
            } else if (var6 == 8) {
               var2.closeInventory();
            } else if (var6 == 22) {
               if (var1.startSpin(var2, var5.machine)) {
                  var2.closeInventory();
               }
            } else {
               int var9 = var6 - WheelGui.betStart(var8.tiers.size());
               List<Integer> var10 = var8.tiers;
               if (var9 >= 0 && var9 < var10.size() && var9 < 9) {
                  var1.setBet(var2, var10.get(var9));
                  var2.playSound(var2.getLocation(), Sound.UI_BUTTON_CLICK, 0.6F, 1.6F);
                  this.nextTick(var2, () -> PokerGui.open(var1, var2, var5.machine));
               }
            }
         }
      }
   }

   private void clickRank(MineVegasCasinoPlugin var1, Player var2, InventoryClickEvent var3, Inventory var4, RankGui.Holder var5) {
      var3.setCancelled(true);
      if (var3.getClickedInventory() == var4) {
         int var6 = var3.getRawSlot();
         if (var6 == RankGui.BACK_SLOT) {
            this.nextTick(var2, () -> RankGui.backTo(var1, var2, var5.machine));
         } else if (var6 == RankGui.CLOSE_SLOT) {
            var2.closeInventory();
         }
      }
   }

   private void machineAction(MachineRef ref, Runnable action) {
      Location at = ref.machine().at();
      if (at != null) Sched.runAt(this.plugin, at, () -> {
         if (ref.isCurrent(this.plugin.machines())) action.run();
      });
   }

   private void nextTick(Player player, Runnable action) {
      Inventory current = player.getOpenInventory().getTopInventory();
      MachineRef ref = current.getHolder() instanceof MachineView view ? view.machineRef() : null;
      Sched.playerLater(this.plugin, player, () -> {
         if ((ref == null || ref.isCurrent(this.plugin.machines())) && player.isOnline()
            && player.getOpenInventory().getTopInventory() == current && player.hasPermission("minevegascasino.use")) {
            action.run();
         }
      }, 1L);
   }

   private static boolean isGameView(InventoryHolder holder) {
      return holder instanceof MachineView;
   }

   @EventHandler
   public void onInventoryClose(InventoryCloseEvent event) {
      if (event.getPlayer() instanceof Player player) ShopEdit.close(player, event.getInventory());
   }

   @EventHandler(priority = EventPriority.LOWEST)
   public void onInventoryDrag(InventoryDragEvent var1) {
      Inventory var2 = var1.getView().getTopInventory();
      InventoryHolder var3 = var2.getHolder();
      if (var3 instanceof ShopEdit.ListHolder || var3 instanceof ShopEdit.ItemHolder) {
         if (var1.getWhoClicked() instanceof Player player) {
            ShopEdit.drag(this.plugin, player, var1, var2);
         } else {
            var1.setCancelled(true);
         }
      } else if (isGameView(var3) || var3 instanceof PointsGui.Holder) {
         var1.setCancelled(true);
      }
   }

   @EventHandler(priority = EventPriority.LOWEST)
   public void onEntityDamage(EntityDamageEvent var1) {
      Entity var2 = var1.getEntity();
      if (this.plugin.machines().isOurEntity(var2)) {
         var1.setCancelled(true);
      }
   }

   private Machine owner(org.bukkit.block.Block block) {
      return this.plugin.machines().machineOwningBlock(block.getWorld(), block.getX(), block.getY(), block.getZ());
   }

   private <E extends org.bukkit.event.block.BlockEvent & org.bukkit.event.Cancellable> void protect(E event, Player player) {
      Machine machine = owner(event.getBlock());
      if (machine == null) return;
      event.setCancelled(true);
      player.sendActionBar(LegacyComponentSerializer.legacyAmpersand()
         .deserialize(Lang.text("hardening.listeners.block-protected", machine.name)));
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onBlockBreak(org.bukkit.event.block.BlockBreakEvent event) {
      protect(event, event.getPlayer());
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onBlockPlace(org.bukkit.event.block.BlockPlaceEvent event) {
      protect(event, event.getPlayer());
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onBlockBurn(org.bukkit.event.block.BlockBurnEvent event) {
      if (owner(event.getBlock()) != null) event.setCancelled(true);
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onBlockExplode(org.bukkit.event.block.BlockExplodeEvent event) {
      event.blockList().removeIf(block -> owner(block) != null);
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onEntityExplode(org.bukkit.event.entity.EntityExplodeEvent event) {
      event.blockList().removeIf(block -> owner(block) != null);
   }

   private boolean crossesShield(List<org.bukkit.block.Block> blocks, org.bukkit.block.BlockFace direction) {
      for (var block : blocks) {
         if (owner(block) != null || owner(block.getRelative(direction)) != null) return true;
      }
      return false;
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onPistonExtend(org.bukkit.event.block.BlockPistonExtendEvent event) {
      if (owner(event.getBlock()) != null || owner(event.getBlock().getRelative(event.getDirection())) != null
          || crossesShield(event.getBlocks(), event.getDirection())) event.setCancelled(true);
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onPistonRetract(org.bukkit.event.block.BlockPistonRetractEvent event) {
      if (crossesShield(event.getBlocks(), event.getDirection())) event.setCancelled(true);
   }
}
