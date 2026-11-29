package com.minevegascasino.plugin;

import java.util.List;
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

   @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
   public void onInteractEntity(PlayerInteractEntityEvent var1) {
      if (var1.getHand() == EquipmentSlot.HAND) {
         Machine var2 = this.plugin.machines().machineOf(var1.getRightClicked());
         if (var2 != null) {
            var1.setCancelled(true);
            Player var3 = var1.getPlayer();
            if (!var3.hasPermission("minevegascasino.use")) {
               this.plugin.msg().send(var3, "&c你没有使用赌场机器的权限。");
            } else if (this.plugin.machines().tooFarToUse(var3, var2)) {
               var3.sendActionBar(LegacyComponentSerializer.legacyAmpersand().deserialize("&7离机器太远了，走近一点再点"));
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
                           this.plugin.msg().send(var3, "&e这张桌子有人在玩，等他这一局打完。");
                        }
                        break;
                     case POKER:
                        PokerRound var7 = this.plugin.roundTask(var2);
                        if (var7 != null) {
                           if (!var7.has(var3.getUniqueId())) {
                              this.plugin.msg().send(var3, "&e这张桌子正在多人对局，等他们打完再坐。");
                           } else if (var7.over()) {
                              this.plugin.msg().send(var3, "&7这一把已经结算完，等桌面清台。");
                           } else if (!var7.dealt()) {
                              this.plugin.msg().send(var3, "&7还在发牌，稍等一下。");
                           } else {
                              PokerRound.openTurn(this.plugin, var3, var7, var7.seatOf(var3.getUniqueId()));
                              if (!var7.canAct(var3.getUniqueId())) {
                                 this.plugin.msg().send(var3, "&7现在还没轮到你，先看牌。");
                              }
                           }

                           return;
                        }

                        PokerTask var8 = this.plugin.pokerTask(var2);
                        if (var8 == null) {
                           PokerLobby.open(this.plugin, var3, var2);
                        } else if (var8.playerId().equals(var3.getUniqueId())) {
                           if (!var8.canCall() && !var8.canFold()) {
                              this.plugin.msg().send(var3, "&7这局还在发牌/摊牌，等结果出来。");
                           } else {
                              PokerGui.openTurn(this.plugin, var3, var8);
                           }
                        } else {
                           this.plugin.msg().send(var3, "&e这张桌子有人在玩，等他这一局打完。");
                        }
                        break;
                     default:
                        SlotGui.openPanel(this.plugin, var3, var2);
                  }
               }
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.LOWEST)
   public void onInventoryClick(InventoryClickEvent var1) {
      Inventory var2 = var1.getView().getTopInventory();
      InventoryHolder var3 = var2.getHolder();
      if (var1.getWhoClicked() instanceof Player var4) {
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
            this.clickPoints(this.plugin, var4, var1, var2, var15);
         } else if (var3 instanceof ShopEdit.ListHolder var16) {
            ShopEdit.clickList(this.plugin, var4, var1, var2, var16);
         } else if (var3 instanceof ShopEdit.ItemHolder var17) {
            ShopEdit.clickItem(this.plugin, var4, var1, var2, var17);
         }
      }
   }

   private void clickPoints(MineVegasCasinoPlugin var1, Player var2, InventoryClickEvent var3, Inventory var4, PointsGui.Holder var5) {
      var3.setCancelled(true);
      if (var3.getClickedInventory() == var4) {
         int var6 = var3.getRawSlot();
         if (var6 == 49) {
            var2.closeInventory();
         } else {
            Shop.Item var7 = var5.slots.get(var6);
            if (var7 != null) {
               PointsGui.buy(var1, var2, var7);
            }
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
               List var9 = var7.tiers;
               if (var8 >= 0 && var8 < var9.size() && var8 < 9) {
                  var1.setBet(var2, (Integer)var9.get(var8));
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
               List var9 = var7.tiers;
               if (var8 >= 0 && var8 < var9.size() && var8 < 9) {
                  var1.setBet(var2, (Integer)var9.get(var8));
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
            List var9 = var7.tiers;
            if (var8 >= 0 && var8 < var9.size() && var8 < 9) {
               var1.setBet(var2, (Integer)var9.get(var8));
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
            List var9 = var7.tiers;
            if (var8 >= 0 && var8 < var9.size() && var8 < 9) {
               var1.setBet(var2, (Integer)var9.get(var8));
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
            List var9 = var7.tiers;
            if (var8 >= 0 && var8 < var9.size() && var8 < 9) {
               var1.setBet(var2, (Integer)var9.get(var8));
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
                  case 8:
                     var2.closeInventory();
                  case 9:
                  case 10:
                  case 12:
                  case 14:
                  default:
                     break;
                  case 11:
                     var2.closeInventory();
                     var7.hit();
                     break;
                  case 13:
                     var2.closeInventory();
                     var7.stand();
                     break;
                  case 15:
                     if (var7.canDouble()) {
                        var2.closeInventory();
                        var7.doubleDown();
                     } else {
                        var2.playSound(var2.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6F, 0.8F);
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
               List var10 = var8.tiers;
               if (var9 >= 0 && var9 < var10.size() && var9 < 9) {
                  var1.setBet(var2, (Integer)var10.get(var9));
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
                        var7.call();
                     } else {
                        var2.playSound(var2.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6F, 0.8F);
                     }
                     break;
                  case 13:
                     if (var7.canFold()) {
                        var2.closeInventory();
                        var7.fold();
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
               List var10 = var8.tiers;
               if (var9 >= 0 && var9 < var10.size() && var9 < 9) {
                  var1.setBet(var2, (Integer)var10.get(var9));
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
         if (var6 == 40) {
            this.nextTick(var2, () -> RankGui.backTo(var1, var2, var5.machine));
         } else if (var6 == 44) {
            var2.closeInventory();
         }
      }
   }

   private void nextTick(Player var1, Runnable var2) {
      Sched.player(this.plugin, var1, var2);
   }

   @EventHandler(priority = EventPriority.LOWEST)
   public void onInventoryDrag(InventoryDragEvent var1) {
      Inventory var2 = var1.getView().getTopInventory();
      InventoryHolder var3 = var2.getHolder();
      if (var3 instanceof SlotGui.Holder
         || var3 instanceof WheelGui.Holder
         || var3 instanceof DerbyGui.Holder
         || var3 instanceof PlinkoGui.Holder
         || var3 instanceof RouletteGui.Holder
         || var3 instanceof BlackjackGui.Holder
         || var3 instanceof PokerGui.Holder
         || var3 instanceof RankGui.Holder
         || var3 instanceof PointsGui.Holder
         || var3 instanceof ShopEdit.ListHolder
         || var3 instanceof ShopEdit.ItemHolder) {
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
}
