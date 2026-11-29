package com.minevegascasino.plugin;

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
   private static final String[] SEAT_NAME = new String[]{"左侧", "中间", "右侧"};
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

   PokerLobby(Machine var1, int var2) {
      this.machine = var1;
      this.ante = Math.max(1, var2);
   }

   public static String seatName(int var0) {
      return SEAT_NAME[Math.max(0, Math.min(2, var0))];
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
      ArrayList var1 = new ArrayList(3);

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
      Inventory var5 = Bukkit.createInventory(var4, 45, Msg.c("&8德州扑克 &8· &f" + var2.name));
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
            "&e&l多人怎么玩",
            List.of(
               "&8· &7点座位入座，&f入座不扣钱",
               "&8· &7凑够两个人，房主点「开局发牌」&8（这时才扣底注）",
               "&8· &7每人两张暗牌，只有自己看得到",
               "&8· &7翻三张公共牌，轮到你选「跟注」或「弃牌」",
               "&8· &7跟注再押一份底注，弃牌就退出这把",
               "&8· &7最后比牌，牌最大的赢走整池",
               "",
               "&7池里只派出 &e80%&7，其余是抽水"
            )
         )
      );
      long var10 = var3.ante() * 2L * Math.max(2, var3.count());
      Points var12 = var0.points();
      long var13 = var12 == null ? 0L : var12.get(var1.getUniqueId());
      ArrayList var15 = new ArrayList();
      var15.add("&7底注 &e" + WheelGui.fmt(var3.ante()) + " &7金币 &8· &7入座免费");
      var15.add("&7已入座 &f" + var3.count() + " &7/ &f3 &8· &7你 &f" + (var22 < 0 ? "还没入座" : seatName(var22) + " " + (var22 + 1) + " 号位"));
      var15.add("");
      var15.add("&7两人各跟一次注，池子 &e" + WheelGui.fmt(var10));
      var15.add("&7赢家可以拿走 &e" + WheelGui.fmt((long)(var10 * 0.8)));
      var15.add("");
      var15.add("&7我的积分 &e" + Points.fmt(var13) + " &8· &7每局按投入 &f" + var9.pointsPer + "&7:&f1 &7计 &8（&f/slot points &8兑换）");
      var15.add("&8本机累计 " + var2.spins + " 局 &8· &7投入 " + WheelGui.fmt(var2.moneyIn) + " &8· &7派出 " + WheelGui.fmt(var2.moneyOut));
      var5.setItem(4, WheelGui.item(Material.SUNFLOWER, "&6&l德州扑克 &8· &7多人桌", var15));
      RankGui.addEntry(var0, var5, var2);
      var5.setItem(8, WheelGui.item(Material.BARRIER, "&c关闭", List.of()));

      for (int var16 = 0; var16 < 3; var16++) {
         var5.setItem(SEAT_SLOT[var16], seatCard(var3, var1, var16));
      }

      var5.setItem(17, WheelGui.item(Material.OAK_STAIRS, "&7桌位示意", List.of("&7左侧 &8· &f1 号位", "&7中间 &8· &f2 号位", "&7右侧 &8· &f3 号位")));
      List var23 = var9.tiers;

      for (int var17 = 0; var17 < var23.size() && var17 < 5; var17++) {
         int var18 = (Integer)var23.get(var17);
         ArrayList var19 = new ArrayList(1);
         if (var3.count() > 1) {
            var19.add("&8桌上已经有人，注额锁定");
         } else if (var3.host() != null && !var3.isHost(var1.getUniqueId())) {
            var19.add("&8底注由房主定");
         }

         var5.setItem(20 + var17, WheelGui.betButton(var18 == var3.ante(), var17, var18, var19));
      }

      UUID var24 = var3.host();
      boolean var25 = var24 != null && var24.equals(var1.getUniqueId());
      boolean var26 = var25 && var3.count() >= 2 && !var2.busy;
      ArrayList var20 = new ArrayList(2);
      if (!var25) {
         var20.add(var24 == null ? "&7先坐下再开局" : "&7只有房主（" + var3.name(var3.seatOf(var24)) + "）能开局");
      } else if (var3.count() < 2) {
         var20.add("&7还差 &f" + (2 - var3.count()) + " &7个人");
      } else {
         var20.add("&7人齐了，点这个开打");
      }

      var20.add("&7开局时一次性扣全桌底注 &e" + WheelGui.fmt(var3.ante()));
      var5.setItem(40, WheelGui.item(var26 ? Material.EMERALD_BLOCK : Material.GRAY_CONCRETE, var26 ? "&a&l开局发牌" : "&8&l开局发牌", var20));
      var5.setItem(29, WheelGui.item(Material.GOLD_INGOT, "&6单人挑战庄家", List.of("&7不想等人，就自己跟庄家打", "&7规则和赔率在下一页")));
      var5.setItem(33, WheelGui.item(Material.PAPER, "&7赔率表", PokerGui.payTableLore(var3.ante())));
      var1.openInventory(var5);
   }

   private static ItemStack seatCard(PokerLobby var0, Player var1, int var2) {
      String var3 = var2 + 1 + " 号位 &8· &7" + seatName(var2);
      String var4 = "&8桌面" + seatName(var2) + "的那把椅子";
      UUID var5 = var0.seat(var2);
      if (var5 == null) {
         return WheelGui.item(Material.WHITE_CONCRETE, "&f&l" + var3, List.of("&7空着，可以坐", "", "&e▶ 点一下坐这里", var4));
      }

      if (var5.equals(var1.getUniqueId())) {
         ItemStack var8 = WheelGui.item(Material.LIME_CONCRETE, "&a&l" + var3, List.of("&a▶ 你就坐在这", "&7再点一下起身", var4));
         ItemMeta var9 = var8.getItemMeta();
         if (var9 != null) {
            var9.setEnchantmentGlintOverride(Boolean.TRUE);
            var8.setItemMeta(var9);
         }

         return var8;
      } else {
         boolean var6 = var0.isHost(var5);
         ArrayList var7 = new ArrayList(3);
         var7.add("&f" + var0.name(var2));
         var7.add(var6 ? "&6★ 房主，由他开局" : "&7已入座，等开局");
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
                  var0.msg().send(var1, "&e这张桌子正在打牌，等这一把结束。");
               } else {
                  if (var6.seatOf(var1.getUniqueId()) == var12) {
                     var6.leave(var1.getUniqueId());
                     var0.msg().send(var1, "&7你离开了 " + (var12 + 1) + " 号位。");
                  } else {
                     if (var6.seat(var12) != null) {
                        var0.msg().send(var1, "&e这个位子有人了，选别的。");
                        return;
                     }

                     if (!var1.hasPermission("minevegascasino.use")) {
                        var0.msg().send(var1, "&c你没有使用赌场机器的权限。");
                        return;
                     }

                     int var13 = var6.sit(var1);
                     if (var13 < 0) {
                        var0.msg().send(var1, "&e桌子满了。");
                        return;
                     }

                     var0.msg().send(var1, "&a你坐在 " + (var13 + 1) + " 号位（" + seatName(var13) + "）。");
                  }

                  open(var0, var1, var5);
               }
            } else if (var7 >= 20 && var7 < 25) {
               int var11 = var7 - 20;
               List var10 = var0.cfg().tiers;
               if (var11 < var10.size()) {
                  if (var6.host() != null && !var6.isHost(var1.getUniqueId())) {
                     var0.msg().send(var1, "&e底注由房主定。");
                  } else if (var6.count() > 1) {
                     var0.msg().send(var1, "&e已经有人入座，底注锁定了。");
                  } else {
                     var6.ante((Integer)var10.get(var11));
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
         var0.msg().send(var1, "&c机器配置有问题，暂时不能玩。");
      } else if (var2.busy) {
         var0.msg().send(var1, "&e桌子还在打牌。");
      } else if (!var3.isHost(var1.getUniqueId())) {
         var0.msg().send(var1, "&e只有房主能开局。");
      } else {
         var3.prune();
         List<Player> var4 = var3.onlinePlayers();
         if (var4.size() < 2) {
            var0.msg().send(var1, "&e至少两个人才能开多人局，一个人可以点「单人挑战庄家」。");
         } else {
            World var5 = Bukkit.getWorld(var2.worldName);

            for (Player var12 : var4) {
               if (!var12.hasPermission("minevegascasino.use")) {
                  var0.msg().send(var1, "&e" + var12.getName() + " 没有赌场权限，先让他起身。");
                  return;
               }

               if (var5 == null || !var12.getWorld().equals(var5) || var12.getLocation().distanceSquared(var2.center(var5)) > 64.0) {
                  var0.msg().send(var1, "&e" + var12.getName() + " 不在桌边，先让他回来。");
                  var0.msg().send(var12, "&e你离 " + var2.name + " 太远了，先回来再开局。");
                  return;
               }

               if (!var0.eco().has(var12, var3.ante())) {
                  var0.msg().send(var1, "&e" + var12.getName() + " 的金币不够 " + var3.ante() + "，先让他起身。");
                  var0.msg().send(var12, "&c你的金币不够这一桌的底注 &f" + var3.ante() + "&c。");
                  return;
               }

               if (var0.isSpinning(var12)) {
                  var0.msg().send(var1, "&e" + var12.getName() + " 手上还有别的局没结算，稍等。");
                  return;
               }
            }

            int var11 = var3.ante();
            ArrayList var7 = new ArrayList(var4.size());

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
               var0.msg().send(var1, "&c开局失败，底注已全部退回。");
            }

            return;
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
      public Inventory getInventory() {
         return this.inv;
      }
   }
}
