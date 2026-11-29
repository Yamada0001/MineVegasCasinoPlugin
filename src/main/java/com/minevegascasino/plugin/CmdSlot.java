package com.minevegascasino.plugin;

import java.io.File;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

public final class CmdSlot implements CommandExecutor, TabCompleter {
   private final MineVegasCasinoPlugin plugin;
   private static final ThreadPoolExecutor STATS_POOL = statsPool();
   private final Map<UUID, Long> statsCool = new ConcurrentHashMap<>();
   private static final long STATS_COOLDOWN_MS = 1500L;

   public CmdSlot(MineVegasCasinoPlugin var1) {
      this.plugin = var1;
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var4.length == 0) {
         this.help(var1);
         return true;
      }

      String var5 = var4[0].toLowerCase(Locale.ROOT);
      switch (var5) {
         case "bet":
            if (var1 instanceof Player var8) {
               if (var4.length < 2) {
                  this.plugin.msg().send(var1, "&e用法：&7/slot bet <金币>");
                  return true;
               }

               int var9;
               try {
                  var9 = Integer.parseInt(var4[1]);
               } catch (NumberFormatException var11) {
                  this.plugin.msg().send(var1, "&c注额必须是整数。");
                  return true;
               }

               if (!this.plugin.cfg().tiers.contains(var9)) {
                  this.plugin.msg().send(var1, "&c注额只能是 " + this.plugin.cfg().tiers + " 其中之一。");
                  return true;
               }

               this.plugin.setBet(var8, var9);
               this.plugin.msg().send(var1, "&a注额已设为 &e" + var9 + " &a金币。");
               return true;
            }

            this.plugin.msg().send(var1, "&c这个命令只能玩家用。");
            return true;
         case "admin":
            return this.admin(var1, var4);
         case "rate":
         case "rtp":
         case "回报率":
            this.rate(var1);
            return true;
         case "stats":
         case "stat":
         case "总账":
         case "盈亏":
         case "profit":
            this.stats(var1, var4);
            return true;
         case "points":
         case "积分":
         case "shop":
         case "商店":
         case "兑换":
            return this.pointsCmd(var1, var4);
         default:
            this.help(var1);
            return true;
      }
   }

   private boolean pointsCmd(CommandSender var1, String[] var2) {
      String var3 = var2.length > 1 ? var2[1].toLowerCase(Locale.ROOT) : "";
      Points var4 = this.plugin.points();
      if (!var3.equals("edit") && !var3.equals("editor") && !var3.equals("编辑") && !var3.equals("管理")) {
         if (!var3.isEmpty() && !var3.equals("me") && !var3.equals("我")) {
            if (!var3.equals("look") && !var3.equals("check") && !var3.equals("查")) {
               if (!var1.hasPermission("minevegascasino.admin")) {
                  this.plugin.msg().send(var1, "&c只有管理员能改积分。");
                  return true;
               }

               if (var2.length < 4) {
                  this.plugin.msg().send(var1, "&e用法：&7/slot points give|take|set <玩家> <数量>");
                  return true;
               }

               long var16;
               try {
                  var16 = Long.parseLong(var2[3]);
               } catch (NumberFormatException var13) {
                  this.plugin.msg().send(var1, "&c数量必须是整数。");
                  return true;
               }

               if (var16 < 0L) {
                  this.plugin.msg().send(var1, "&c数量不能是负数。");
                  return true;
               }

               UUID var7 = this.resolvePlayer(var2[2]);
               if (var7 == null) {
                  this.plugin.msg().send(var1, "&c找不到玩家 &e" + var2[2] + "&c（没在服务器登录过）。");
                  return true;
               }

               String var8 = var4.nameOf(var7).isEmpty() ? var2[2] : var4.nameOf(var7);
               switch (var3) {
                  case "give":
                  case "add":
                  case "给":
                     long var18 = var4.give(var7, var8, var16);
                     this.plugin.msg().send(var1, "&a已给 &f" + var8 + " &e" + Points.fmt(var16) + " &a积分，现在有 &e" + Points.fmt(var18) + "&a。");
                     break;
                  case "take":
                  case "remove":
                  case "扣":
                     long var17 = var4.take(var7, var16);
                     this.plugin.msg().send(var1, "&a已从 &f" + var8 + " &a扣掉 &e" + Points.fmt(var17) + " &a积分，现在有 &e" + Points.fmt(var4.get(var7)) + "&a。");
                     break;
                  case "set":
                  case "设":
                     long var11 = var4.set(var7, var8, var16);
                     this.plugin.msg().send(var1, "&a已把 &f" + var8 + " &a的积分从 &e" + Points.fmt(var11) + " &a改成 &e" + Points.fmt(var4.get(var7)) + "&a。");
                     break;
                  default:
                     this.plugin.msg().send(var1, "&e用法：&7/slot points give|take|set <玩家> <数量>");
               }

               return true;
            } else if (!var1.hasPermission("minevegascasino.admin")) {
               this.plugin.msg().send(var1, "&c只有管理员能查别人的积分。");
               return true;
            } else if (var2.length < 3) {
               this.plugin.msg().send(var1, "&e用法：&7/slot points look <玩家>");
               return true;
            } else {
               UUID var15 = this.resolvePlayer(var2[2]);
               if (var15 == null) {
                  this.plugin.msg().send(var1, "&c找不到玩家 &e" + var2[2] + "&c（没在服务器登录过）。");
                  return true;
               } else {
                  this.plugin
                     .msg()
                     .send(
                        var1,
                        "&f"
                           + var2[2]
                           + " &7的积分：&e"
                           + Points.fmt(var4.get(var15))
                           + " &8| &7累计消费 &f"
                           + Points.fmt(var4.spentOf(var15))
                           + " &8| &7已兑换 &f"
                           + Points.fmt(var4.redeemedOf(var15))
                     );
                  return true;
               }
            }
         } else if (var1 instanceof Player var14) {
            this.plugin
               .msg()
               .send(var14, "&7你的积分：&e" + Points.fmt(var4.get(var14.getUniqueId())) + "&7，累计消费 &f" + Points.fmt(var4.spentOf(var14.getUniqueId())) + " &7金币。");
            PointsGui.open(this.plugin, var14);
            return true;
         } else {
            this.plugin.msg().send(var1, "&c这个命令要在游戏里用；查别人用 &e/slot points look <玩家>&c。");
            return true;
         }
      } else if (!var1.hasPermission("minevegascasino.admin")) {
         this.plugin.msg().send(var1, "&c只有管理员能编辑商店。");
         return true;
      } else if (var1 instanceof Player var5) {
         ShopEdit.openList(this.plugin, var5);
         return true;
      } else {
         this.plugin.msg().send(var1, "&c编辑商店要在游戏里开界面。");
         return true;
      }
   }

   private UUID resolvePlayer(String var1) {
      UUID var2 = this.plugin.points().findByName(var1);
      if (var2 != null) {
         return var2;
      }

      OfflinePlayer var3 = Bukkit.getOfflinePlayer(var1);
      return !var3.hasPlayedBefore() && !var3.isOnline() ? null : var3.getUniqueId();
   }

   private boolean admin(CommandSender var1, String[] var2) {
      if (!var1.hasPermission("minevegascasino.admin")) {
         this.plugin.msg().send(var1, "&c你没有管理权限。");
         return true;
      }

      if (var2.length >= 2 && var2[1].equalsIgnoreCase("reload")) {
         this.reload(var1);
         return true;
      }

      if (!this.plugin.cfg().ready()) {
         this.plugin.msg().send(var1, "&c配置当前不可用（先看控制台日志），修好 config.yml 再 /slot admin reload。");
         return true;
      }

      if (var2.length < 2) {
         this.adminHelp(var1);
         return true;
      }

      String var3 = var2[1].toLowerCase(Locale.ROOT);
      switch (var3) {
         case "create":
            if (!(var1 instanceof Player var9)) {
               this.plugin.msg().send(var1, "&c建机器只能玩家用（要取你的位置和朝向）。");
               return true;
            }

            if (var2.length < 3) {
               this.plugin.msg().send(var1, "&e用法：&7/slot admin create <名称> [slot|wheel|derby|plinko|roulette|blackjack]");
               return true;
            }

            Machine.Kind var7 = Machine.Kind.SLOT;
            if (var2.length >= 4) {
               String var8 = var2[3].toLowerCase(Locale.ROOT);
               if (var8.equals("wheel") || var8.equals("轮盘") || var8.equals("fortune")) {
                  var7 = Machine.Kind.WHEEL;
               } else if (var8.equals("derby") || var8.equals("鸭子") || var8.equals("duck")) {
                  var7 = Machine.Kind.DERBY;
               } else if (var8.equals("plinko") || var8.equals("弹珠") || var8.equals("弹珠机")) {
                  var7 = Machine.Kind.PLINKO;
               } else if (var8.equals("roulette") || var8.equals("轮盘桌") || var8.equals("赌桌")) {
                  var7 = Machine.Kind.ROULETTE;
               } else if (var8.equals("blackjack") || var8.equals("21点") || var8.equals("21") || var8.equals("二十一点")) {
                  var7 = Machine.Kind.BLACKJACK;
               } else if (!var8.equals("poker") && !var8.equals("pokerholdem") && !var8.equals("扑克") && !var8.equals("德州")) {
                  if (!var8.equals("slot") && !var8.equals("老虎机")) {
                     this.plugin.msg().send(var1, "&c类型只能是 &eslot&c、&ewheel&c、&ederby&c、&eplinko&c、&eroulette&c、&eblackjack&c、&epoker&c。");
                     return true;
                  }
               } else {
                  var7 = Machine.Kind.POKER;
               }
            }

            this.create(var1, var9, var2[2], var7);
            break;
         case "remove":
            if (var2.length < 3) {
               this.plugin.msg().send(var1, "&e用法：&7/slot admin remove <名称>");
               return true;
            }

            if (this.plugin.machines().remove(var2[2])) {
               this.plugin.msg().send(var1, "&a已删除摇奖机 &e" + var2[2] + " &a（展示实体已清掉）。");
            } else {
               this.plugin.msg().send(var1, "&c没有叫 &e" + var2[2] + " &c的机器。");
            }
            break;
         case "list":
            this.list(var1);
            break;
         case "odds":
            this.odds(var1);
            break;
         case "entities":
         case "ent":
         case "实体":
            this.entities(var1, var2);
            break;
         case "doctor":
         case "diag":
         case "体检":
            this.doctor(var1);
            break;
         case "debug":
         case "调试":
            this.debug(var1, var2);
            break;
         case "shop":
         case "store":
         case "兑换":
         case "商店":
            if (!(var1 instanceof Player var6)) {
               this.plugin.msg().send(var1, "&c编辑商店要在游戏里开界面。");
               return true;
            }

            ShopEdit.openList(this.plugin, var6);
            break;
         case "reload":
            this.reload(var1);
            break;
         default:
            this.adminHelp(var1);
      }

      return true;
   }

   private void create(CommandSender var1, Player var2, String var3, Machine.Kind var4) {
      if (this.plugin.machines().get(var3) != null) {
         this.plugin.msg().send(var1, "&c已经有一台叫 &e" + var3 + " &c的机器。");
      } else if (!var3.matches("[A-Za-z0-9_\\-\\u4e00-\\u9fa5]{1,24}")) {
         this.plugin.msg().send(var1, "&c名称只能用字母、数字、下划线、短横线或中文，最多 24 字。");
      } else {
         Location var5 = var2.getLocation().clone();
         World var6 = var5.getWorld();
         Vector var7 = var5.getDirection().setY(0);
         if (var7.lengthSquared() < 1.0E-6) {
            var7 = new Location(var6, 0.0, 0.0, 0.0, var5.getYaw(), 0.0F).getDirection().setY(0);
         }

         var7.normalize();
         Location var8 = var5.clone().add(var7.multiply(1.2));
         Block var9 = var6.getBlockAt(var8.getBlockX(), var8.getBlockY(), var8.getBlockZ());
         if (var9.getType().isSolid()) {
            this.plugin.msg().send(var1, "&c这个位置（" + var9.getX() + "," + var9.getY() + "," + var9.getZ() + "）是实心方块，机器会嵌进去。退一步再建。");
         } else {
            float var10 = (var5.getYaw() + 180.0F) % 360.0F;
            Location var11 = new Location(var6, var8.getBlockX(), var8.getBlockY(), var8.getBlockZ());
            Machine var12 = this.plugin.machines().create(var4, var3, var11, var10);
            if (var12 == null) {
               Machine var15 = this.plugin.machines().at(var11);
               this.plugin
                  .msg()
                  .send(
                     var1,
                     var15 != null
                        ? "&c这个位置已经有 &e" + var15.name + " &c了。先 &7/slot admin remove " + var15.name + " &c再放新的，别两套叠在一起。"
                        : "&c建失败了，看控制台日志。刚才那一套已经回滚，可以直接重试。"
                  );
            } else {
               String var13 = MachineManager.kindName(var4);
               String var14 = var13.equals(var12.name) ? "&e" + var12.name : "&e" + var13 + " &e" + var12.name;
               this.plugin.msg().send(var1, "&a已建好" + var14 + " &a：" + var6.getName() + " " + var12.bx + "," + var12.by + "," + var12.bz);
               this.plugin.msg().send(var1, "&7占地 &f" + var12.kind.columns() + "x" + var12.kind.rows() + " &7格，锚点格是这一格；右键它打开界面。");
            }
         }
      }
   }

   private void entities(CommandSender var1, String[] var2) {
      boolean var3 = var2.length >= 3 && (var2[2].equalsIgnoreCase("fix") || var2[2].equals("清理") || var2[2].equals("清"));
      this.plugin.machines().audit(var3x -> this.backToMain(var1, () -> this.showEntities(var1, var3, var3x)));
   }

   private void showEntities(CommandSender var1, boolean var2, List<MachineManager.Health> var3) {
      if (var3.isEmpty()) {
         this.plugin.msg().send(var1, "&7还没有任何摇奖机。");
      } else {
         int var4 = 0;
         int var5 = 0;
         this.plugin.msg().raw(var1, "&8&m────────&r &6&l实体体检 &8&m────────");

         for (MachineManager.Health var7 : var3) {
            if (var7.actual() < 0) {
               this.plugin.msg().raw(var1, " &e" + var7.name() + " &8| &7应有 &f" + var7.expected() + " &8实际 &7- &8区块没加载，跳过");
            } else {
               var4 += var7.expected();
               var5 += var7.actual();
               String var8 = var7.extra() > 0 ? " &c多 " + var7.extra() : " &a正常";
               this.plugin.msg().raw(var1, " &e" + var7.name() + " &8| &7应有 &f" + var7.expected() + " &8实际 &f" + var7.actual() + var8);
            }
         }

         this.plugin.msg().raw(var1, " &8合计 &7应有 &f" + var4 + " &8实际 &f" + var5 + (var5 > var4 ? " &c多 " + (var5 - var4) : " &a对得上"));
         if (!var2) {
            if (var5 > var4) {
               this.plugin.msg().send(var1, "&e有多余实体：&7/slot admin entities fix &e一键清掉");
            }
         } else {
            this.plugin.machines().purgeEach(var2x -> this.plugin.machines().ensureAll(var3x -> this.backToMain(var1, () -> {
               this.plugin.msg().send(var1, "&a已清掉 &f" + var2x + " &a个叠出来的实体" + (var3x > 0 ? "，补齐 &f" + var3x + " &a台缺部件的机器" : "") + "。");
               this.plugin.getLogger().info("[实体] " + var1.getName() + " 手动清理了 " + var2x + " 个多余实体，补齐 " + var3x + " 台");
            })));
         }
      }
   }

   private void doctor(CommandSender var1) {
      double[] var2 = Bukkit.getTPS();
      this.plugin.machines().audit(var3 -> this.backToMain(var1, () -> this.printDoctor(var1, var2, var3)));
   }

   private void printDoctor(CommandSender var1, double[] var2, List<MachineManager.Health> var3) {
      Runtime var4 = Runtime.getRuntime();
      long var5 = 1048576L;
      long var7 = (var4.totalMemory() - var4.freeMemory()) / var5;
      this.plugin.msg().raw(var1, "&8&m────────&r &6&l服务端体检 &8&m────────");
      this.plugin
         .msg()
         .raw(
            var1,
            " &7TPS &f"
               + String.format(Locale.ROOT, "%.2f %.2f %.2f", var2[0], var2[1], var2[2])
               + " &8| &7内存 &f"
               + var7
               + "/"
               + var4.maxMemory() / var5
               + " MB &8| &7在线 &f"
               + Bukkit.getOnlinePlayers().size()
         );
      int var9 = 0;
      int var10 = 0;
      int var11 = 0;

      for (MachineManager.Health var13 : var3) {
         var11++;
         if (var13.actual() >= 0) {
            var9 += var13.expected();
            var10 += var13.actual();
         }
      }

      this.plugin
         .msg()
         .raw(
            var1,
            " &7本插件 &f机器 "
               + var11
               + " · 实体 &f"
               + var10
               + "/"
               + var9
               + (var10 > var9 ? " &c多 " + (var10 - var9) : "")
               + " &8| &7对局中 &f"
               + this.plugin.running().size()
               + " &8| &7累计 建"
               + this.plugin.machines().spawnedTotal()
               + " 拆"
               + this.plugin.machines().despawnedTotal()
               + " 重建"
               + this.plugin.machines().rebuildTotal()
         );
      if (Sched.folia()) {
         this.plugin.msg().raw(var1, " &8（Folia 核心不提供全服实体统计，本段跳过）");
      } else {
         for (World var25 : Bukkit.getWorlds()) {
            int var14 = 0;
            int var15 = 0;
            int var16 = 0;
            int var17 = 0;
            int var18 = 0;

            for (Entity var20 : var25.getEntities()) {
               if (var20 instanceof Display) {
                  var14++;
               } else if (var20 instanceof Interaction) {
                  var15++;
               } else if (var20 instanceof Item) {
                  var16++;
               } else if (var20 instanceof LivingEntity) {
                  var17++;
               } else {
                  var18++;
               }
            }

            this.plugin
               .msg()
               .raw(
                  var1,
                  " &7" + var25.getName() + " &8: &f展示 " + var14 + " &8/ &f判定 " + var15 + " &8/ &f生物 " + var17 + " &8/ &f掉落物 " + var16 + " &8/ &f其他 " + var18
               );
         }
      }

      for (Player var26 : Bukkit.getOnlinePlayers()) {
         int var28 = 0;
         int var31 = 0;

         try {
            for (Entity var38 : var26.getNearbyEntities(64.0, 64.0, 64.0)) {
               if (var38 instanceof Display) {
                  var28++;
               } else if (var38 instanceof Interaction) {
                  var31++;
               }
            }
         } catch (RuntimeException var21) {
            this.plugin.msg().raw(var1, " &7" + var26.getName() + " 周围 64 格 &8: &7跨区域读不到，跳过");
            continue;
         }

         this.plugin.msg().raw(var1, " &7" + var26.getName() + " 周围 64 格 &8: &f展示 " + var28 + " &8/ &f判定 " + var31);
      }

      Map<String, Integer> var24 = this.plugin.machines().tagCounts();
      int var27 = 0;

      for (int var32 : var24.values()) {
         var27 += var32;
      }

      StringBuilder var30 = new StringBuilder();

      for (Machine var36 : this.plugin.machines().all()) {
         int var39 = var24.getOrDefault(var36.name, 0);
         int var41 = MachineManager.expectedEntities(var36);
         if (var39 > var41) {
            var30.append(var30.length() == 0 ? "" : "&7, ").append("&c").append(var36.name).append("&8 实际&f").append(var39).append("&8/&f").append(var41);
         }
      }

      this.plugin.msg().raw(var1, " &7带标签实体合计 &f" + var27 + (var30.length() > 0 ? " &8| &7在漏： " + var30 : " &a| 没有超额的机器"));
      StringBuilder var34 = new StringBuilder();

      for (Machine var40 : this.plugin.machines().all()) {
         int var42 = MachineManager.chunkSpan(var40);
         if (var42 > 1) {
            var34.append(var34.length() == 0 ? "" : "&7, ").append("&e").append(var40.name).append("&8(").append(var42).append("块)");
         }
      }

      if (var34.length() > 0) {
         this.plugin.msg().raw(var1, " &7跨区块的机器 &8: " + var34 + " &8（区块单独加载时可能反复重建）");
      }

      if (var2[0] < 18.0) {
         this.plugin.msg().raw(var1, " &cTPS 偏低：服务端在卡。把这张截图发出来查 tick。");
      } else {
         this.plugin.msg().raw(var1, " &aTPS 正常：服务端没卡，掉帧来自客户端渲染量（实体数 / 模型面数 / 光影）。");
      }
   }

   private void debug(CommandSender var1, String[] var2) {
      if (var2.length >= 3) {
         String var3 = var2[2].toLowerCase(Locale.ROOT);
         if (var3.equals("clear") || var3.equals("清空")) {
            int var13 = this.plugin.debug().all().size();
            this.plugin.debug().clear();
            this.plugin.msg().send(var1, "&a已清空全部调试挂载（" + var13 + " 条）。");
            return;
         }

         if (var3.equals("off") || var3.equals("取消")) {
            if (var2.length < 4) {
               this.plugin.msg().send(var1, "&e用法：&7/slot admin debug off <玩家>");
               return;
            }

            UUID var12 = this.resolvePlayer(var2[3]);
            if (var12 == null) {
               this.plugin.msg().send(var1, "&c找不到玩家 &e" + var2[3] + "&c。");
               return;
            }

            this.plugin.msg().send(var1, this.plugin.debug().remove(var12) ? "&a已取消 &f" + var2[3] + " &a的调试。" : "&7" + var2[3] + " 身上没有挂着的调试。");
            return;
         }
      }

      if (var2.length >= 4 && !var2[2].equalsIgnoreCase("list") && !var2[2].equals("列表")) {
         UUID var10 = this.resolvePlayer(var2[2]);
         if (var10 == null) {
            this.plugin.msg().send(var1, "&c找不到玩家 &e" + var2[2] + "&c（没在服务器登录过）。");
         } else {
            Machine var11 = this.plugin.machines().get(var2[3]);
            if (var11 == null) {
               this.plugin.msg().send(var1, "&c没有叫 &e" + var2[3] + " &c的机器。");
               StringBuilder var15 = new StringBuilder();

               for (Machine var7 : this.plugin.machines().all()) {
                  var15.append(var15.length() == 0 ? "" : "&7, ").append("&e").append(var7.name);
               }

               if (var15.length() > 0) {
                  this.plugin.msg().raw(var1, " &7现有机器： " + var15);
               }
            } else {
               String var14 = this.plugin.points().nameOf(var10);
               if (var14 == null || var14.isEmpty()) {
                  var14 = var2[2];
               }

               Debug.Entry var6;
               try {
                  var6 = Debug.make(var10, var14, var11, this.plugin.cfg(), var2.length >= 5 ? var2[4] : "max");
               } catch (IllegalArgumentException var8) {
                  this.plugin.msg().send(var1, "&c" + var8.getMessage());
                  return;
               }

               this.plugin.debug().put(var6);
               this.plugin.msg().send(var1, "&a已挂好：&f" + var14 + " &a下一把在 &e" + var11.name + " &a必中 &f" + var6.label + "&a。");
               this.plugin.msg().send(var1, "&7只生效一把，取用后自动删除；插件重载会全部清空。");
               this.plugin.getLogger().info("[调试] " + var1.getName() + " -> " + var14 + " @" + var11.name + " (" + var11.kind + ") pick=" + var6.pick);
            }
         }
      } else {
         List<Debug.Entry> var9 = this.plugin.debug().all();
         this.plugin.msg().raw(var1, "&8&m──────&r &6&l赌场调试 &8&m──────");
         if (var9.isEmpty()) {
            this.plugin.msg().raw(var1, " &7当前没有挂着的调试。");
         } else {
            for (Debug.Entry var5 : var9) {
               this.plugin.msg().raw(var1, " &8· &f" + var5.playerName + " &7@ &e" + var5.machine + " &8→ &f" + var5.label);
            }
         }

         this.plugin.msg().raw(var1, " &e/slot admin debug <玩家> <机器> [max|编号]");
         this.plugin.msg().raw(var1, " &8  max 最高档 · hit 跟着押注走 · 数字指定档位");
         this.plugin.msg().raw(var1, " &7/slot admin debug off <玩家> &8· 取消某人");
         this.plugin.msg().raw(var1, " &7/slot admin debug clear &8· 全部清空");
         this.plugin.msg().raw(var1, " &8只生效一把，取用即删；插件重载会全部清空。");
      }
   }

   private void list(CommandSender var1) {
      if (this.plugin.machines().all().isEmpty()) {
         this.plugin.msg().send(var1, "&7还没有任何摇奖机。&e/slot admin create <名称> &7建一台。");
      } else {
         this.plugin.msg().raw(var1, "&8&m────────────&r &6&lMineVegas &8&m────────────");

         for (Machine var3 : this.plugin.machines().all()) {
            this.plugin
               .msg()
               .raw(
                  var1,
                  " &e"
                     + var3.name
                     + " &8| &f"
                     + var3.worldName
                     + " "
                     + var3.bx
                     + ","
                     + var3.by
                     + ","
                     + var3.bz
                     + " &8| &f"
                     + var3.spins
                     + " 次 &8| 投入 "
                     + fmt(var3.moneyIn)
                     + " 派出 "
                     + fmt(var3.moneyOut)
                     + " &8| 实测 "
                     + String.format("%.1f%%", var3.actualRtp() * 100.0)
               );
         }

         this.plugin
            .msg()
            .raw(
               var1,
               " &8理论回收率 "
                  + String.format("%.2f%%", this.plugin.cfg().odds.rtp() * 100.0)
                  + " · 中奖率 "
                  + String.format("%.2f%%", this.plugin.cfg().odds.hitRate() * 100.0)
            );
      }
   }

   private void odds(CommandSender var1) {
      SlotConfig var2 = this.plugin.cfg();
      Odds var3 = var2.odds;
      this.plugin.msg().raw(var1, "&8&m────────────&r &6&l摇奖机赔率表 &8&m────────────");
      this.plugin
         .msg()
         .raw(
            var1,
            String.format(" &7理论回收率 &e%.2f%% &8| &7中奖率 &e%.2f%% &8| &7三连 &e%.2f%%", var3.rtp() * 100.0, var3.hitRate() * 100.0, var3.tripleRate() * 100.0)
         );
      this.plugin.msg().raw(var1, " &8符号  权重  单轴    双星(赔率)        三连(赔率)");

      for (int var4 = 0; var4 < var2.symbols.size(); var4++) {
         SymbolDef var5 = var2.symbols.get(var4);
         double var6 = var3.probability(var4);
         double var8 = var6 * var6 * var6;
         double var10 = var6 * var6 - var8;
         this.plugin
            .msg()
            .raw(
               var1,
               String.format(
                  " %s &8| &f%d &8| &f%.2f%% &8| &f%.2f%% &7(x%s) &8| &f%.3f%% &7(x%s)",
                  var5.coloredName(),
                  var3.weight(var4),
                  var6 * 100.0,
                  var10 * 100.0,
                  trim(var3.pairPay(var4)),
                  var8 * 100.0,
                  trim(var3.triplePay(var4))
               )
            );
      }

      double var12 = var3.rtpByEnumeration();
      if (Math.abs(var12 - var3.rtp()) > 1.0E-9) {
         this.plugin.msg().raw(var1, " &c⚠ 枚举法与解析式不一致：" + var12 + " vs " + var3.rtp());
      }
   }

   private void reload(CommandSender var1) {
      this.plugin.reloadEverything();
      if (!this.plugin.cfg().ready()) {
         this.plugin.msg().send(var1, "&c配置有问题，插件当前不可用，看控制台日志。");
      } else {
         this.plugin
            .msg()
            .send(
               var1,
               String.format(
                  "&a已重载：%d 个图案，理论回收率 &e%.2f%%&a，中奖率 &e%.2f%%&a。",
                  this.plugin.cfg().symbols.size(),
                  this.plugin.cfg().odds.rtp() * 100.0,
                  this.plugin.cfg().odds.hitRate() * 100.0
               )
            );
      }
   }

   private void rate(CommandSender var1) {
      Machine.Kind[] var2 = new Machine.Kind[]{
         Machine.Kind.SLOT, Machine.Kind.WHEEL, Machine.Kind.DERBY, Machine.Kind.PLINKO, Machine.Kind.ROULETTE, Machine.Kind.BLACKJACK, Machine.Kind.POKER
      };
      long[] var3 = new long[var2.length];
      long[] var4 = new long[var2.length];
      long[] var5 = new long[var2.length];

      for (Machine var7 : this.plugin.machines().all()) {
         for (int var8 = 0; var8 < var2.length; var8++) {
            if (var7.kind == var2[var8]) {
               var3[var8] += Math.round(var7.moneyIn);
               var4[var8] += Math.round(var7.moneyOut);
               var5[var8] += var7.spins;
            }
         }
      }

      ArrayList<Integer> var17 = new ArrayList<>(var2.length);

      for (int var18 = 0; var18 < var2.length; var18++) {
         var17.add(var18);
      }

      var17.sort((var2x, var3x) -> {
         double var4x = var3[var2x] <= 0L ? -1.0 : (double)var4[var2x] / var3[var2x];
         double var6 = var3[var3x] <= 0L ? -1.0 : (double)var4[var3x] / var3[var3x];
         return var4x != var6 ? Double.compare(var6, var4x) : Long.compare(var3[var3x], var3[var2x]);
      });
      this.plugin.msg().raw(var1, "&8&m───────&r &6&l机器回报率总榜 &8派出 ÷ 投入 &8&m───────");
      int var19 = 0;
      long var20 = 0L;
      long var10 = 0L;

      for (int var13 : var17) {
         var20 += var3[var13];
         var10 += var4[var13];
         String var14 = MachineManager.kindName(var2[var13]);
         if (var3[var13] <= 0L) {
            this.plugin.msg().raw(var1, " &8#- &7" + var14 + " &8· &7还没有人玩过");
         } else {
            var19++;
            double var15 = (double)var4[var13] / var3[var13];
            this.plugin
               .msg()
               .raw(
                  var1,
                  " &e#"
                     + var19
                     + " &f"
                     + var14
                     + " &8· &7投 &f"
                     + MachineManager.fmt(var3[var13])
                     + " &8· &7出 &f"
                     + MachineManager.fmt(var4[var13])
                     + " &8· "
                     + rateColor(var15)
                     + String.format(Locale.ROOT, "%.1f%%", var15 * 100.0)
                     + " &8("
                     + var5[var13]
                     + " 局)"
               );
         }
      }

      if (var20 > 0L) {
         this.plugin
            .msg()
            .raw(
               var1,
               " &8全服 &7投 &f"
                  + MachineManager.fmt(var20)
                  + " &8· &7出 &f"
                  + MachineManager.fmt(var10)
                  + " &8· "
                  + rateColor((double)var10 / var20)
                  + String.format(Locale.ROOT, "%.1f%%", var10 * 100.0 / var20)
            );
      }
   }

   private static String rateColor(double var0) {
      if (var0 >= 1.0) {
         return "&a&l";
      } else if (var0 >= 0.8) {
         return "&a";
      } else {
         return var0 >= 0.6 ? "&e" : "&c";
      }
   }

   public static void shutdownPool() {
      STATS_POOL.shutdownNow();
   }

   private static ThreadPoolExecutor statsPool() {
      ThreadPoolExecutor var0 = new ThreadPoolExecutor(1, 1, 30L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(8), var0x -> {
         Thread var1 = new Thread(var0x, "MineVegasCasinoPlugin-stats");
         var1.setDaemon(true);
         return var1;
      }, new DiscardOldestPolicy());
      var0.allowCoreThreadTimeOut(true);
      return var0;
   }

   private void backToMain(CommandSender var1, Runnable var2) {
      try {
         if (var1 instanceof Player var3) {
            Sched.player(this.plugin, var3, var2);
         } else {
            Sched.run(this.plugin, var2);
         }
      } catch (RuntimeException var4) {
      }
   }

   private void stats(CommandSender var1, String[] var2) {
      String var3 = var2.length > 1 ? var2[1].toLowerCase(Locale.ROOT) : "";
      File var4 = new File(this.plugin.getDataFolder(), "ledger");
      boolean var5 = var3.isEmpty() || var3.equals("today") || var3.equals("今日");
      if (var5 && !this.plugin.cfg().statsPublic && !var1.hasPermission("minevegascasino.admin")) {
         this.plugin.msg().send(var1, "&c全服总账只有管理员能看。看自己的账敲 &f/slot stats me&c。");
      } else {
         if (var1 instanceof Player var6) {
            long var7 = System.currentTimeMillis();
            Long var9 = this.statsCool.get(var6.getUniqueId());
            if (var9 != null && var7 - var9 < 1500L) {
               this.plugin.msg().send(var1, "&7刚算过一遍，稍等一下再看。");
               return;
            }

            this.statsCool.put(var6.getUniqueId(), var7);
            if (this.statsCool.size() > 512) {
               this.statsCool.values().removeIf(var2x -> var7 - var2x > 60000L);
            }
         }

         if (var3.equals("today") || var3.equals("今日")) {
            this.flow(var1, var4, "今日账目", null, null, LocalDate.now(), LocalDate.now());
         } else if (!var3.equals("me") && !var3.equals("我")) {
            if (var3.isEmpty()) {
               this.total(var1, var4);
            } else if (!var1.hasPermission("minevegascasino.admin")) {
               this.plugin.msg().send(var1, "&c查别人的账要管理员权限。");
            } else {
               Player var11 = Bukkit.getPlayerExact(var2[1]);
               this.flow(var1, var4, var2[1] + " 的赌场账", var11 == null ? null : var11.getUniqueId(), var11 == null ? var2[1] : var11.getName(), null, null);
            }
         } else if (var1 instanceof Player var10) {
            this.flow(var1, var4, "我的赌场账", var10.getUniqueId(), var10.getName(), null, null);
         } else {
            this.plugin.msg().send(var1, "&c控制台没有自己的账，用 &f/slot stats <玩家> &c查。");
         }
      }
   }

   private void total(CommandSender var1, File var2) {
      LocalDate var3 = LocalDate.now();
      STATS_POOL.execute(() -> {
         Stats.Totals var4;
         Stats.Totals var5;
         Map var6;
         try {
            var4 = Stats.scan(var2, null, null, null, null);
            var5 = Stats.scan(var2, var3, var3, null, null);
            var6 = Stats.byKind(var2);
         } catch (RuntimeException var10) {
            this.plugin.getLogger().warning("[总账] 流水统计失败：" + var10);
            var4 = new Stats.Totals();
            var5 = new Stats.Totals();
            var6 = new HashMap();
         }

         Stats.Totals var7 = var4;
         Stats.Totals var8 = var5;
         Map var9 = var6;
         this.backToMain(var1, () -> this.printTotal(var1, var7, var9, var8));
      });
   }

   private void printTotal(CommandSender var1, Stats.Totals var2, Map<Machine.Kind, Stats.Totals> var3, Stats.Totals var4) {
      this.plugin.msg().raw(var1, "&8&m───────&r &6&lMineVegas Casino · 总账 &8&m───────");
      if (var2.empty()) {
         this.plugin.msg().raw(var1, " &7还没有人下过注。");
      } else {
         this.plugin.msg().raw(var1, " &8───── 全历史 ─────");
         this.plugin.msg().raw(var1, " &7总投入 &f" + MachineManager.fmt(var2.bet) + " &8· &7总派出 &f" + MachineManager.fmt(var2.pay));
         this.plugin
            .msg()
            .raw(var1, " &7庄家净收 " + money(var2.bet - var2.pay) + " &8· &7返奖率 &e" + pct(var2.rtp()) + " &8· &7" + MachineManager.fmt(var2.rounds) + " 局");
         if (var2.missingRounds > 0L) {
            this.plugin.msg().raw(var1, " &8其中 &7" + MachineManager.fmt(var2.missingRounds) + " 局 &8为早期记录，只记投注没记派发（带 &7*&8 的机器派出偏低）");
         }

         if (var4.empty()) {
            this.plugin.msg().raw(var1, " &8今日 &7还没有下注记录");
         } else {
            this.plugin
               .msg()
               .raw(
                  var1,
                  " &8今日 &7投 &f"
                     + MachineManager.fmt(var4.bet)
                     + " &8· &7出 &f"
                     + MachineManager.fmt(var4.pay)
                     + " &8· &7净 "
                     + money(var4.bet - var4.pay)
                     + " &8· &7"
                     + MachineManager.fmt(var4.rounds)
                     + " 局"
               );
         }

         ArrayList<Machine.Kind> var5 = new ArrayList<>(var3.keySet());
         var5.sort((var1x, var2x) -> Long.compare(((Stats.Totals)var3.get(var2x)).bet, ((Stats.Totals)var3.get(var1x)).bet));
         if (!var5.isEmpty()) {
            this.plugin.msg().raw(var1, " &8───── 分机器（全历史） ─────");
         }

         for (Machine.Kind var7 : var5) {
            Stats.Totals var8 = (Stats.Totals)var3.get(var7);
            this.plugin
               .msg()
               .raw(
                  var1,
                  " &8· &7"
                     + MachineManager.kindName(var7)
                     + " &8投 &f"
                     + MachineManager.fmt(var8.bet)
                     + " &8出 &f"
                     + MachineManager.fmt(var8.pay)
                     + " &8净 "
                     + money(var8.bet - var8.pay)
                     + " &8("
                     + MachineManager.fmt(var8.rounds)
                     + " 局)"
                     + (var8.missingRounds > 0L ? " &8*" : "")
               );
         }
      }
   }

   private void flow(CommandSender var1, File var2, String var3, UUID var4, String var5, LocalDate var6, LocalDate var7) {
      STATS_POOL.execute(() -> {
         Stats.Totals var8;
         LocalDate var9;
         try {
            var8 = Stats.scan(var2, var6, var7, var4, var5);
            var9 = Stats.firstDay(var2);
         } catch (RuntimeException var11) {
            this.plugin.getLogger().warning("[总账] 统计失败：" + var11);
            return;
         }

         Stats.Totals var10 = var8;
         this.backToMain(var1, () -> this.printFlow(var1, var3, var10, var9, var6 != null));
      });
   }

   private void printFlow(CommandSender var1, String var2, Stats.Totals var3, LocalDate var4, boolean var5) {
      this.plugin.msg().raw(var1, "&8&m───────&r &6&l" + var2 + " &8&m───────");
      if (var3.empty()) {
         this.plugin.msg().raw(var1, " &7没有下注记录。");
         if (var4 != null) {
            this.plugin.msg().raw(var1, " &8流水从 &7" + day(var4) + " &8开始记");
         } else {
            this.plugin.msg().raw(var1, " &8流水功能刚启用，从下一局起才有账");
         }
      } else {
         long var6 = var3.net();
         this.plugin
            .msg()
            .raw(
               var1,
               " &7投入 &f" + MachineManager.fmt(var3.bet) + " &8· &7赢回 &f" + MachineManager.fmt(var3.pay) + " &8· &7" + MachineManager.fmt(var3.rounds) + " 局"
            );
         this.plugin.msg().raw(var1, " &7净 " + money(var6) + " &8(" + (var6 > 0L ? "&a赚了" : (var6 < 0L ? "&c亏了" : "&7不赚不亏")) + "&8)");
         this.plugin.msg().raw(var1, " &8单局最好 &a+" + MachineManager.fmt(var3.bestGain) + " &8· &8最惨 &c-" + MachineManager.fmt(var3.worstLoss));
         if (var3.missingRounds > 0L) {
            this.plugin.msg().raw(var1, " &8其中 &7" + MachineManager.fmt(var3.missingRounds) + " 局 &8为早期记录，当时只记投注没记派发（派出偏低）");
         }

         if (var4 != null && !var5) {
            this.plugin.msg().raw(var1, " &8统计自 &7" + day(var4) + " &8起");
         }
      }
   }

   private static String money(long var0) {
      String var2 = var0 > 0L ? "&a+" : (var0 < 0L ? "&c-" : "&7");
      return var2 + MachineManager.fmt(Math.abs(var0));
   }

   private static String pct(double var0) {
      return String.format(Locale.ROOT, "%.1f%%", var0 * 100.0);
   }

   private static String day(LocalDate var0) {
      return String.format(Locale.ROOT, "%02d-%02d", var0.getMonthValue(), var0.getDayOfMonth());
   }

   private void help(CommandSender var1) {
      this.plugin.msg().raw(var1, "&8&m────────────&r &6&lMineVegas &8&m────────────");
      this.plugin.msg().raw(var1, " &e右键机器 &7→ 打开控制台（选注额 / 看赔付表 / 开摇）");
      this.plugin.msg().raw(var1, " &e点「摇一次」 &7→ 自动关界面，看机器转完出结果");
      this.plugin.msg().raw(var1, " &e/slot bet <金币> &7→ 直接设注额");
      this.plugin.msg().raw(var1, " &e/slot rate &7→ 六类机器的回报率总榜");
      this.plugin.msg().raw(var1, " &e/slot stats &7→ 总账：投入 / 派出 / 盈亏（today 今日 · me 我的）");
      this.plugin.msg().raw(var1, " &e/slot points &7→ 我的积分 + 兑换界面");
      if (var1.hasPermission("minevegascasino.admin")) {
         this.plugin.msg().raw(var1, " &e/slot shop edit &7→ 商店编辑（拿着物品点空位就能上架）");
         this.adminHelp(var1);
      }
   }

   private void adminHelp(CommandSender var1) {
      this.plugin.msg().raw(var1, " &8管理：");
      this.plugin.msg().raw(var1, "  &7/slot admin create <名称> [slot|wheel|derby|plinko|roulette|blackjack|poker]");
      this.plugin.msg().raw(var1, "  &8   （老虎机 / 财富轮盘 / 鸭子赛跑 / 弹珠机 / 轮盘赌桌 / 二十一点 / 扑克桌）");
      this.plugin.msg().raw(var1, "  &7/slot admin remove <名称> &8- 删掉");
      this.plugin.msg().raw(var1, "  &7/slot admin list &8- 机器列表 + 流水 + 实测回收率");
      this.plugin.msg().raw(var1, "  &7/slot admin entities [fix] &8- 实体体检：看有没有叠出来的幽灵实体，fix 一键清");
      this.plugin.msg().raw(var1, "  &7/slot admin doctor &8- 服务端体检：TPS / 内存 / 各世界实体分布");
      this.plugin.msg().raw(var1, "  &7/slot admin debug <玩家> <机器> [max|编号] &8- 下一把必中");
      this.plugin.msg().raw(var1, "  &8   （off 取消某人 · clear 全清 · 只生效一把）");
      this.plugin.msg().raw(var1, "  &7/slot admin odds &8- 赔率表与概率");
      this.plugin.msg().raw(var1, "  &7/slot admin reload &8- 重载 config.yml 与 shop.yml");
      this.plugin.msg().raw(var1, "  &7/slot shop edit &8- 商店编辑：上架自定义物品、改价格/说明");
      this.plugin.msg().raw(var1, "  &7/slot points look <玩家> &8- 查某人积分与消费");
      this.plugin.msg().raw(var1, "  &7/slot points give|take|set <玩家> <数量> &8- 发/扣/设积分");
   }

   private static String fmt(double var0) {
      return String.valueOf(Math.round(var0 * 100.0) / 100.0);
   }

   private static String trim(double var0) {
      return var0 == Math.rint(var0) ? String.valueOf((long)var0) : String.valueOf(var0);
   }

   @Override
   public List<String> onTabComplete(CommandSender var1, Command var2, String var3, String[] var4) {
      ArrayList<String> var5 = new ArrayList<>();
      if (var4.length == 1) {
         var5.add("bet");
         var5.add("rate");
         var5.add("stats");
         var5.add("points");
         if (var1.hasPermission("minevegascasino.admin")) {
            var5.add("admin");
            var5.add("shop");
         }
      } else if (var4.length == 2) {
         if (var4[0].equalsIgnoreCase("bet")) {
            for (int var7 : this.plugin.cfg().tiers) {
               var5.add(String.valueOf(var7));
            }
         } else if (var4[0].equalsIgnoreCase("stats")) {
            var5.addAll(List.of("today", "me"));
            if (var1.hasPermission("minevegascasino.admin")) {
               for (Player var15 : Bukkit.getOnlinePlayers()) {
                  var5.add(var15.getName());
               }
            }
         } else if (!var4[0].equalsIgnoreCase("points") && !var4[0].equalsIgnoreCase("shop")) {
            if (var4[0].equalsIgnoreCase("admin") && var1.hasPermission("minevegascasino.admin")) {
               var5.addAll(List.of("create", "remove", "list", "odds", "shop", "reload", "entities", "doctor", "debug"));
            }
         } else if (var1.hasPermission("minevegascasino.admin")) {
            var5.addAll(List.of("edit", "look", "give", "take", "set"));
         }
      } else if (var4.length == 3 && var4[0].equalsIgnoreCase("points") && var1.hasPermission("minevegascasino.admin")) {
         for (Player var20 : Bukkit.getOnlinePlayers()) {
            var5.add(var20.getName());
         }
      } else if (var4.length == 3 && var4[0].equalsIgnoreCase("admin") && var1.hasPermission("minevegascasino.admin")) {
         if (var4[1].equalsIgnoreCase("remove")) {
            for (Machine var19 : this.plugin.machines().all()) {
               var5.add(var19.name);
            }
         }
      } else if (var4.length == 4 && var4[0].equalsIgnoreCase("admin") && (var4[1].equalsIgnoreCase("debug") || var4[1].equals("调试"))) {
         for (Player var18 : Bukkit.getOnlinePlayers()) {
            var5.add(var18.getName());
         }

         var5.addAll(List.of("off", "clear"));
      } else if (var4.length == 5 && var4[0].equalsIgnoreCase("admin") && (var4[1].equalsIgnoreCase("debug") || var4[1].equals("调试"))) {
         if (!var4[3].equalsIgnoreCase("off") && !var4[3].equals("取消")) {
            for (Machine var17 : this.plugin.machines().all()) {
               var5.add(var17.name);
            }
         } else {
            for (Player var16 : Bukkit.getOnlinePlayers()) {
               var5.add(var16.getName());
            }
         }
      } else if (var4.length != 6 || !var4[0].equalsIgnoreCase("admin") || !var4[1].equalsIgnoreCase("debug") && !var4[1].equals("调试")) {
         if (var4.length == 4 && var4[0].equalsIgnoreCase("admin") && var4[1].equalsIgnoreCase("create") && var1.hasPermission("minevegascasino.admin")) {
            var5.addAll(List.of("slot", "wheel", "derby", "plinko", "roulette", "blackjack", "poker"));
         }
      } else {
         var5.addAll(List.of("max", "hit"));
      }

      String var14 = var4[var4.length - 1].toLowerCase(Locale.ROOT);
      var5.removeIf(var1x -> !var1x.toLowerCase(Locale.ROOT).startsWith(var14));
      return var5;
   }
}
