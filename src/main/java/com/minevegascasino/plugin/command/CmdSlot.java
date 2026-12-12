package com.minevegascasino.plugin.command;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.command.SlotCommands.Access;
import com.minevegascasino.plugin.command.SlotCommands.Action;
import com.minevegascasino.plugin.command.SlotCommands.DebugAction;
import com.minevegascasino.plugin.command.SlotCommands.GameType;
import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.config.SymbolDef;
import com.minevegascasino.plugin.data.Stats;
import com.minevegascasino.plugin.economy.Points;
import com.minevegascasino.plugin.games.slot.Odds;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineManager;
import com.minevegascasino.plugin.shop.PointsGui;
import com.minevegascasino.plugin.shop.ShopEdit;
import com.minevegascasino.plugin.util.Debug;
import com.minevegascasino.plugin.util.Sched;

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
   public boolean onCommand(@org.jetbrains.annotations.NotNull CommandSender sender, @org.jetbrains.annotations.NotNull Command command, @org.jetbrains.annotations.NotNull String label, String @org.jetbrains.annotations.NotNull [] args) {
      Action action = SlotCommands.resolve(args);
      Access access = this.access(sender);
      String denial = switch (SlotCommands.denial(action, access)) {
         case NONE -> null;
         case USE -> Lang.text("command.denied.use");
         case ADMIN -> switch (action) {
            case POINTS_EDIT -> Lang.text("command.denied.shop-edit");
            case POINTS_LOOK -> Lang.text("command.denied.points-look");
            case POINTS_GIVE, POINTS_TAKE, POINTS_SET, POINTS_USAGE -> Lang.text("command.denied.points-write");
            case STATS_OTHER -> Lang.text("command.denied.stats-other");
            default -> Lang.text("command.denied.admin");
         };
         case PRIVATE_STATS -> SlotCommands.allowed(Action.STATS_ME, access)
            ? Lang.text("command.denied.stats-global-help")
            : Lang.text("command.denied.stats-global");
         case PLAYER_ONLY -> switch (action) {
            case CREATE -> Lang.text("command.denied.create-console");
            case POINTS_EDIT, SHOP -> Lang.text("command.denied.edit-console");
            case POINTS, POINTS_ME -> access.admin()
               ? Lang.text("command.denied.points-console")
               : Lang.text("command.denied.players-only");
            case STATS_ME -> access.admin()
               ? Lang.text("command.denied.stats-console")
               : Lang.text("command.denied.players-only");
            default -> Lang.text("command.denied.players-only");
         };
      };
      if (denial != null) {
         this.plugin.msg().send(sender, denial);
         return true;
      }

      if (args.length >= 3 && List.of("帮助", "help", "?").contains(args[args.length - 1].toLowerCase(Locale.ROOT))) {
         HelpLinks.usage(sender, action);
         return true;
      }
      switch (action) {
         case BET -> this.bet(sender, (Player)sender, args);
         case RATE -> this.rate(sender, args);
         case STATS, STATS_TODAY, STATS_ME, STATS_OTHER -> this.stats(sender, action, args);
         case POINTS, POINTS_ME, POINTS_EDIT, POINTS_LOOK, POINTS_GIVE, POINTS_TAKE, POINTS_SET, POINTS_USAGE -> this.pointsCmd(sender, action, args);
         case ADMIN, ADMIN_HELP, PANEL, FACTOR, RENAME, CREATE, REMOVE, LIST, ODDS, ENTITIES, DOCTOR, DEBUG, SHOP, RELOAD -> this.admin(sender, access, action, args);
         case HELP -> this.help(sender, access);
      }
      return true;
   }

   private Access access(CommandSender sender) {
      return new Access(sender instanceof Player, sender.hasPermission(SlotCommands.USE_PERMISSION),
         sender.hasPermission(SlotCommands.ADMIN_PERMISSION), this.plugin.cfg().statsPublic);
   }

   private void bet(CommandSender sender, Player player, String[] args) {
      if (args.length < 2) {
         this.plugin.msg().send(sender, Lang.text("command.bet.usage"));
         return;
      }

      int amount;
      try {
         amount = Integer.parseInt(args[1]);
      } catch (NumberFormatException ex) {
         this.plugin.msg().send(sender, Lang.text("command.bet.invalid"));
         return;
      }

      if (!this.plugin.cfg().tiers.contains(amount)) {
         this.plugin.msg().send(sender, Lang.text("command.bet.tiers", this.plugin.cfg().tiers));
         return;
      }

      this.plugin.setBet(player, amount);
      this.plugin.msg().send(sender, Lang.text("command.bet.success", amount));
   }

   private void pointsCmd(CommandSender sender, Action action, String[] args) {
      if (action == Action.POINTS_EDIT) {
         ShopEdit.openList(this.plugin, (Player)sender);
         return;
      }
      Points points = this.plugin.points();
      if (action == Action.POINTS || action == Action.POINTS_ME) {
         Player player = (Player)sender;
         UUID id = player.getUniqueId();
         this.plugin.msg().send(player, Lang.text("command.points.self", Points.fmt(points.get(id)), Points.fmt(points.spentOf(id))));
         PointsGui.open(this.plugin, player);
         return;
      }
      if (action == Action.POINTS_USAGE || (action != Action.POINTS_LOOK && args.length < 4)) {
         this.plugin.msg().send(sender, Lang.text("command.points.modify-usage"));
         return;
      }
      if (args.length < 3) {
         this.plugin.msg().send(sender, Lang.text("command.points.query-usage"));
         return;
      }

      long amount = 0L;
      if (action != Action.POINTS_LOOK) {
         try {
            amount = Long.parseLong(args[3]);
         } catch (NumberFormatException ex) {
            this.plugin.msg().send(sender, Lang.text("command.points.invalid-amount"));
            return;
         }
         if (amount < 0L) {
            this.plugin.msg().send(sender, Lang.text("command.points.negative-amount"));
            return;
         }
      }

      UUID id = this.resolvePlayer(args[2]);
      if (id == null) {
         this.plugin.msg().send(sender, Lang.text("command.errors.player-not-found", args[2]));
         return;
      }
      String knownName = points.nameOf(id);
      String name = knownName.isEmpty() ? args[2] : knownName;
      switch (action) {
         case POINTS_LOOK -> this.plugin.msg().send(sender, Lang.text("command.points.lookup", args[2], Points.fmt(points.get(id)), Points.fmt(points.spentOf(id)), Points.fmt(points.redeemedOf(id))));
         case POINTS_GIVE -> {
            long balance = points.give(id, name, amount);
            this.plugin.msg().send(sender, Lang.text("command.points.granted", name, Points.fmt(amount), Points.fmt(balance)));
         }
         case POINTS_TAKE -> {
            long removed = points.take(id, amount);
            this.plugin.msg().send(sender, Lang.text("command.points.taken", name, Points.fmt(removed), Points.fmt(points.get(id))));
         }
         case POINTS_SET -> {
            long previous = points.set(id, name, amount);
            this.plugin.msg().send(sender, Lang.text("command.points.set", name, Points.fmt(previous), Points.fmt(points.get(id))));
         }
         default -> throw new IllegalArgumentException(action.name());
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

   private void admin(CommandSender sender, Access access, Action action, String[] args) {
      if (action == Action.RELOAD) {
         this.reload(sender);
         return;
      }
      if (action == Action.ADMIN_HELP || action == Action.ADMIN) {
         this.adminHelp(sender, access);
         return;
      }
      if (action == Action.PANEL) {
         AdminPanel.open(this.plugin, (Player)sender);
         return;
      }
      if (!this.plugin.cfg().ready()) {
         this.plugin.msg().send(sender, Lang.text("command.admin.config-unavailable"));
         return;
      }
      switch (action) {
         case FACTOR -> this.factor(sender, args);
         case RENAME -> this.rename(sender, args);
         case CREATE -> {
            if (args.length < 3) {
               HelpLinks.usage(sender, Action.CREATE);
               return;
            }
            GameType type = args.length < 4 ? GameType.SLOT : SlotCommands.gameType(args[3]);
            if (type == null) {
               this.plugin.msg().send(sender, Lang.text("command.admin.machine-type"));
               HelpLinks.usage(sender, Action.CREATE);
               return;
            }
            Machine.Kind kind = Machine.Kind.valueOf(type.name());
            this.create(sender, (Player)sender, args[2], kind);
         }
         case REMOVE -> {
            if (args.length < 3) {
               this.plugin.msg().send(sender, Lang.text("command.admin.remove-usage"));
               return;
            }
            if (this.plugin.machines().remove(args[2])) {
               this.plugin.msg().send(sender, Lang.text("command.admin.removed", args[2]));
            } else {
               this.plugin.msg().send(sender, Lang.text("command.errors.machine-not-found", args[2]));
            }
         }
         case LIST -> this.list(sender);
         case ODDS -> this.odds(sender);
         case ENTITIES -> this.entities(sender, args);
         case DOCTOR -> this.doctor(sender);
         case DEBUG -> this.debug(sender, args);
         case SHOP -> ShopEdit.openList(this.plugin, (Player)sender);
         default -> throw new IllegalArgumentException(action.name());
      }
   }

   private void factor(CommandSender sender, String[] args) {
      if (args.length < 3) {
         HelpLinks.send(sender, "admin.factor.help", "/slot 管理 倍率 ");
         return;
      }
      Machine machine = this.plugin.machines().get(args[2]);
      if (machine == null) { this.plugin.msg().send(sender, Lang.text("command.errors.machine-not-found", args[2])); return; }
      if (args.length == 3) {
         this.plugin.msg().send(sender, Lang.text("admin.factor.current", machine.name, com.minevegascasino.plugin.machine.Payouts.format(machine.payoutFactor())));
         return;
      }
      double factor;
      try { factor = com.minevegascasino.plugin.machine.Payouts.validate(Double.parseDouble(args[3])); }
      catch (IllegalArgumentException ex) { this.plugin.msg().send(sender, Lang.text("admin.factor.invalid")); return; }
      Runnable update = this.factorUpdate(sender, machine, factor);
      var location = machine.at();
      if (location == null || !Sched.folia()) update.run();
      else Sched.runAt(this.plugin, location, update);
   }

   private Runnable factorUpdate(CommandSender sender, Machine machine, double factor) {
      return () -> {
         if (!sender.hasPermission(SlotCommands.ADMIN_PERMISSION)) return;
         if (this.plugin.machines().get(machine.name) != machine) return;
         if (machine.busy) { this.plugin.msg().send(sender, Lang.text("admin.factor.busy")); return; }
         machine.payoutFactor(factor);
         this.plugin.requestSave();
         this.plugin.msg().send(sender, Lang.text("admin.factor.updated", machine.name, com.minevegascasino.plugin.machine.Payouts.format(factor)));
      };
   }

   private void rename(CommandSender sender, String[] args) {
      if (args.length < 4) {
         this.plugin.msg().send(sender, Lang.text("command.admin.rename-usage"));
         return;
      }
      Machine machine = this.plugin.machines().get(args[2]);
      if (machine == null) { this.plugin.msg().send(sender, Lang.text("command.errors.machine-not-found", args[2])); return; }
      String target = args[3];
      if (!target.matches("[A-Za-z0-9_\\-\\u4e00-\\u9fa5]{1,24}")) {
         this.plugin.msg().send(sender, Lang.text("command.admin.invalid-name"));
         return;
      }
      if (this.plugin.machines().get(target) != null && this.plugin.machines().get(target) != machine) {
         this.plugin.msg().send(sender, Lang.text("command.admin.machine-duplicate", target));
         return;
      }
      Runnable update = () -> {
         if (!sender.hasPermission(SlotCommands.ADMIN_PERMISSION)) return;
         if (machine.busy) { this.plugin.msg().send(sender, Lang.text("admin.rename.busy")); return; }
         if (this.plugin.machines().rename(machine.name, target)) {
            this.plugin.msg().send(sender, Lang.text("admin.rename.updated", args[2], target));
         } else {
            this.plugin.msg().send(sender, Lang.text("admin.rename.failed", args[2], target));
         }
      };
      var location = machine.at();
      if (location == null || !Sched.folia()) update.run();
      else Sched.runAt(this.plugin, location, update);
   }

   private void create(CommandSender var1, Player var2, String var3, Machine.Kind var4) {
      if (this.plugin.machines().get(var3) != null) {
         this.plugin.msg().send(var1, Lang.text("command.admin.machine-duplicate", var3));
      } else if (!var3.matches("[A-Za-z0-9_\\-\\u4e00-\\u9fa5]{1,24}")) {
         this.plugin.msg().send(var1, Lang.text("command.admin.invalid-name"));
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
            this.plugin.msg().send(var1, Lang.text("command.admin.solid", var9.getX(), var9.getY(), var9.getZ()));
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
                        ? Lang.text("command.admin.occupied", var15.name)
                        : Lang.text("command.admin.create-failed")
                  );
            } else {
               String var13 = MachineManager.kindName(var4);
               String var14 = var13.equals(var12.name) ? "&e" + var12.name : "&e" + var13 + " &e" + var12.name;
               this.plugin.msg().send(var1, Lang.text("command.admin.created", var14, var6.getName(), var12.bx, var12.by, var12.bz));
               this.plugin.msg().send(var1, Lang.text("command.admin.footprint", var12.kind.columns(), var12.kind.rows()));
            }
         }
      }
   }

   private void entities(CommandSender var1, String[] var2) {
      boolean var3 = var2.length >= 3 && SlotCommands.cleanEntities(var2[2]);
      this.plugin.machines().audit(var3x -> this.backToMain(var1, () -> this.showEntities(var1, var3, var3x)));
   }

   private void showEntities(CommandSender var1, boolean var2, List<MachineManager.Health> var3) {
      if (var3.isEmpty()) {
         this.plugin.msg().send(var1, Lang.text("command.report.entities.empty"));
      } else {
         int var4 = 0;
         int var5 = 0;
         this.plugin.msg().raw(var1, Lang.text("command.report.entities.title"));

         for (MachineManager.Health var7 : var3) {
            if (var7.actual() < 0) {
               this.plugin.msg().raw(var1, Lang.text("command.report.entities.unloaded", var7.name(), var7.expected()));
            } else {
               var4 += var7.expected();
               var5 += var7.actual();
               String var8 = var7.extra() > 0 ? Lang.text("command.report.entities.extra", var7.extra()) : Lang.text("command.report.entities.normal");
               this.plugin.msg().raw(var1, Lang.text("command.report.entities.row", var7.name(), var7.expected(), var7.actual(), var8));
            }
         }

         this.plugin.msg().raw(var1, Lang.text("command.report.entities.total", var4, var5, var5 > var4 ? Lang.text("command.report.entities.extra", var5 - var4) : Lang.text("command.report.entities.match")));
         if (!var2) {
            if (var5 > var4) {
               this.plugin.msg().send(var1, Lang.text("command.report.entities.cleanup-hint"));
            }
         } else {
            this.plugin.machines().purgeEach(var2x -> this.plugin.machines().ensureAll(var3x -> this.backToMain(var1, () -> {
               this.plugin.msg().send(var1, Lang.text("command.report.entities.cleanup-done", var2x, var3x > 0 ? Lang.text("command.report.entities.cleanup-repaired", var3x) : ""));
               this.plugin.getLogger().info(Lang.text("command.report.entities.cleanup-log", var1.getName(), var2x, var3x));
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
      this.plugin.msg().raw(var1, Lang.text("command.report.doctor.title"));
      this.plugin
         .msg()
         .raw(
            var1,
            Lang.text("command.report.doctor.server", String.format(Locale.ROOT, "%.2f", var2[0]), String.format(Locale.ROOT, "%.2f", var2[1]), String.format(Locale.ROOT, "%.2f", var2[2]), var7, var4.maxMemory() / var5, Bukkit.getOnlinePlayers().size())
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
            Lang.text("command.report.doctor.plugin", var11, var10, var9, var10 > var9 ? Lang.text("command.report.entities.extra", var10 - var9) : "", this.plugin.running().size(), this.plugin.machines().spawnedTotal(), this.plugin.machines().despawnedTotal(), this.plugin.machines().rebuildTotal())
         );
      if (Sched.folia()) {
         this.plugin.msg().raw(var1, Lang.text("command.report.doctor.folia-skip"));
      } else {
         for (World var25 : Bukkit.getWorlds()) {
            int var14 = 0;
            int var15 = 0;
            int var16 = 0;
            int var17 = 0;
            int var18 = 0;

            for (Entity entity : var25.getEntities()) {
               switch (entity) {
                  case Display ignored -> var14++;
                  case Interaction ignored -> var15++;
                  case Item ignored -> var16++;
                  case LivingEntity ignored -> var17++;
                  default -> var18++;
               }
            }

            this.plugin
               .msg()
               .raw(
                  var1,
                  Lang.text("command.report.doctor.world", var25.getName(), var14, var15, var17, var16, var18)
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
            this.plugin.msg().raw(var1, Lang.text("command.report.doctor.nearby-skip", var26.getName()));
            continue;
         }

         this.plugin.msg().raw(var1, Lang.text("command.report.doctor.nearby", var26.getName(), var28, var31));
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
            var30.append(var30.isEmpty() ? "" : "&7, ").append(Lang.text("command.report.doctor.leaking-machine", var36.name, var39, var41));
         }
      }

      this.plugin.msg().raw(var1, Lang.text("command.report.doctor.tagged", var27, !var30.isEmpty() ? Lang.text("command.report.doctor.tagged-leaks", var30) : Lang.text("command.report.doctor.tagged-normal")));
      StringBuilder var34 = new StringBuilder();

      for (Machine var40 : this.plugin.machines().all()) {
         int var42 = MachineManager.chunkSpan(var40);
         if (var42 > 1) {
            var34.append(var34.isEmpty() ? "" : "&7, ").append(Lang.text("command.report.doctor.spanning-machine", var40.name, var42));
         }
      }

      if (!var34.isEmpty()) {
         this.plugin.msg().raw(var1, Lang.text("command.report.doctor.spanning", var34));
      }

      if (var2[0] < 18.0) {
         this.plugin.msg().raw(var1, Lang.text("command.report.doctor.low-tps"));
      } else {
         this.plugin.msg().raw(var1, Lang.text("command.report.doctor.normal-tps"));
      }
   }

   private void debug(CommandSender var1, String[] var2) {
      DebugAction mode = var2.length >= 3 ? SlotCommands.debugAction(var2[2]) : DebugAction.LIST;
      if (var2.length >= 3) {
         if (mode == DebugAction.CLEAR) {
            int var13 = this.plugin.debug().all().size();
            this.plugin.debug().clear();
            this.plugin.msg().send(var1, Lang.text("command.debug.cleared", var13));
            return;
         }

         if (mode == DebugAction.OFF) {
            if (var2.length < 4) {
               this.plugin.msg().send(var1, Lang.text("command.debug.cancel-usage"));
               return;
            }

            UUID var12 = this.resolvePlayer(var2[3]);
            if (var12 == null) {
               this.plugin.msg().send(var1, Lang.text("command.errors.player-not-found-short", var2[3]));
               return;
            }

            this.plugin.msg().send(var1, this.plugin.debug().remove(var12) ? Lang.text("command.debug.cancelled", var2[3]) : Lang.text("command.debug.not-active", var2[3]));
            return;
         }
      }

      if (var2.length >= 4 && mode == DebugAction.TARGET) {
         UUID var10 = this.resolvePlayer(var2[2]);
         if (var10 == null) {
            this.plugin.msg().send(var1, Lang.text("command.errors.player-not-found", var2[2]));
         } else {
            Machine var11 = this.plugin.machines().get(var2[3]);
            if (var11 == null) {
               this.plugin.msg().send(var1, Lang.text("command.errors.machine-not-found", var2[3]));
               StringBuilder var15 = new StringBuilder();

               for (Machine var7 : this.plugin.machines().all()) {
                  var15.append(var15.isEmpty() ? "" : "&7, ").append("&e").append(var7.name);
               }

               if (!var15.isEmpty()) {
                  this.plugin.msg().raw(var1, Lang.text("command.debug.existing-machines", var15));
               }
            } else {
               String var14 = this.plugin.points().nameOf(var10);
               if (var14.isEmpty()) {
                  var14 = var2[2];
               }

               Debug.Entry var6;
               try {
                  var6 = Debug.make(var10, var14, var11, this.plugin.cfg(), var2.length >= 5 ? SlotCommands.debugTarget(var2[4]) : "max");
               } catch (IllegalArgumentException var8) {
                  this.plugin.msg().send(var1, "&c" + var8.getMessage());
                  return;
               }

               this.plugin.debug().put(var6);
               this.plugin.msg().send(var1, Lang.text("command.debug.created", var14, var11.name, var6.label()));
               this.plugin.msg().send(var1, Lang.text("command.debug.one-round"));
               this.plugin.getLogger().info(Lang.text("command.debug.log", var1.getName(), var14, var11.name, var11.kind.displayName(), var6.pick));
            }
         }
      } else {
         List<Debug.Entry> var9 = this.plugin.debug().all();
         this.plugin.msg().raw(var1, Lang.text("command.debug.title"));
         if (var9.isEmpty()) {
            this.plugin.msg().raw(var1, Lang.text("command.debug.none"));
         } else {
            for (Debug.Entry var5 : var9) {
               this.plugin.msg().raw(var1, " &8· &f" + var5.playerName + " &7@ &e" + var5.machine + " &8→ &f" + var5.label());
            }
         }

         this.plugin.msg().raw(var1, Lang.text("command.debug.usage"));
         this.plugin.msg().raw(var1, Lang.text("command.debug.targets"));
         this.plugin.msg().raw(var1, Lang.text("command.debug.cancel-help"));
         this.plugin.msg().raw(var1, Lang.text("command.debug.clear-help"));
         this.plugin.msg().raw(var1, Lang.text("command.debug.limit"));
      }
   }

   private void list(CommandSender var1) {
      if (this.plugin.machines().all().isEmpty()) {
         this.plugin.msg().send(var1, Lang.text("command.report.list.empty"));
      } else {
         this.plugin.msg().raw(var1, Lang.text("command.report.list.title"));

         for (Machine var3 : this.plugin.machines().all()) {
            this.plugin
               .msg()
               .raw(
                  var1,
                  Lang.text("command.report.list.row", var3.name, var3.worldName, var3.bx, var3.by, var3.bz, var3.totals().spins(), fmt(var3.totals().moneyIn()), fmt(var3.totals().moneyOut()), String.format("%.1f", var3.actualRtp() * 100.0))
               );
         }

         this.plugin
            .msg()
            .raw(
               var1,
               Lang.text("command.report.list.odds", String.format("%.2f", this.plugin.cfg().odds.rtp() * 100.0), String.format("%.2f", this.plugin.cfg().odds.hitRate() * 100.0))
            );
      }
   }

   private void odds(CommandSender var1) {
      SlotConfig var2 = this.plugin.cfg();
      Odds var3 = var2.odds;
      this.plugin.msg().raw(var1, Lang.text("command.report.odds.title"));
      this.plugin
         .msg()
         .raw(
            var1,
            Lang.text("command.report.odds.summary", String.format("%.2f", var3.rtp() * 100.0), String.format("%.2f", var3.hitRate() * 100.0), String.format("%.2f", var3.tripleRate() * 100.0))
         );
      this.plugin.msg().raw(var1, Lang.text("command.report.odds.columns"));

      for (int var4 = 0; var4 < var2.symbols.size(); var4++) {
         SymbolDef var5 = var2.symbols.get(var4);
         double var6 = var3.probability(var4);
         double var8 = var6 * var6 * var6;
         double var10 = var6 * var6 - var8;
         this.plugin
            .msg()
            .raw(
               var1,
               Lang.text("command.report.odds.row", var5.coloredName(), String.format("%d", var3.weight(var4)), String.format("%.2f", var6 * 100.0), String.format("%.2f", var10 * 100.0), trim(var3.pairPay(var4)), String.format("%.3f", var8 * 100.0), trim(var3.triplePay(var4)))
            );
      }

      double var12 = var3.rtpByEnumeration();
      if (Math.abs(var12 - var3.rtp()) > 1.0E-9) {
         this.plugin.msg().raw(var1, Lang.text("command.report.odds.mismatch", var12, var3.rtp()));
      }
   }

   private void reload(CommandSender var1) {
      this.plugin.reloadEverything();
      if (!this.plugin.cfg().ready()) {
         this.plugin.msg().send(var1, Lang.text("command.report.reload.invalid"));
      } else {
         this.plugin
            .msg()
            .send(
               var1,
               Lang.text("command.report.reload.done", String.format("%d", this.plugin.cfg().symbols.size()), String.format("%.2f", this.plugin.cfg().odds.rtp() * 100.0), String.format("%.2f", this.plugin.cfg().odds.hitRate() * 100.0))
            );
      }
   }

   private static final int RATES_PER_PAGE = 10;

   private static final class Rate {
      final Machine.Kind kind;
      final String name;
      long in;
      long out;
      long rounds;

      Rate(Machine.Kind kind, String name) {
         this.kind = kind;
         this.name = name;
      }

      void add(Machine machine) {
         Machine.Totals totals = machine.totals();
         in += Math.round(totals.moneyIn());
         out += Math.round(totals.moneyOut());
         rounds += totals.spins();
      }

      double ratio() { return in > 0 ? (double) out / in : -1.0; }
   }

   private void rate(CommandSender sender, String[] args) {
      boolean details = args.length > 1 && (args[1].equals("明细") || args[1].equalsIgnoreCase("machines"));
      int page = 1;
      if (details && args.length > 2) {
         try { page = Integer.parseInt(args[2]); }
         catch (NumberFormatException invalid) { page = 0; }
      }
      if (page < 1 || args.length > (details ? 3 : 1)) {
         this.plugin.msg().raw(sender, Lang.text("command.report.rate.usage"));
         return;
      }
      for (String line : rateLines(this.plugin.machines().all(), details, page)) {
         this.plugin.msg().raw(sender, line);
      }
   }

   static List<String> rateLines(Iterable<Machine> machines, boolean details, int page) {
      List<Rate> rows = new ArrayList<>();
      if (!details) {
         for (Machine.Kind kind : Machine.Kind.values()) rows.add(new Rate(kind, null));
      }
      for (Machine machine : machines) {
         if (machine.retired()) continue;
         if (details) {
            Rate row = new Rate(machine.kind, machine.name);
            row.add(machine);
            rows.add(row);
         } else {
            rows.get(machine.kind.ordinal()).add(machine);
         }
      }
      rows.sort((a, b) -> {
         int order = Double.compare(b.ratio(), a.ratio());
         if (order == 0) order = Long.compare(b.in, a.in);
         return order == 0 && details ? a.name.compareTo(b.name) : order;
      });
      int pages = details ? Math.max(1, Math.ceilDiv(rows.size(), RATES_PER_PAGE)) : 1;
      if (page < 1 || page > pages) return List.of(Lang.text("command.report.rate.invalid-page", pages));
      List<String> lines = new ArrayList<>();
      lines.add(details ? Lang.text("command.report.rate.details", page, pages, rows.size())
         : Lang.text("command.report.rate.title"));
      int start = (page - 1) * RATES_PER_PAGE;
      int end = details ? Math.min(rows.size(), start + RATES_PER_PAGE) : rows.size();
      long totalIn = 0, totalOut = 0;
      for (int i = start; i < end; i++) {
         Rate row = rows.get(i);
         totalIn += row.in;
         totalOut += row.out;
         String label = row.kind.displayName();
         if (details) label = Lang.text("command.report.rate.machine", row.name, label);
         lines.add(row.in <= 0 ? Lang.text("command.report.rate.unplayed", label)
            : Lang.text("command.report.rate.row", i + 1, label, MachineManager.fmt(row.in), MachineManager.fmt(row.out),
               rateColor(row.ratio()), pct(row.ratio()), row.rounds));
      }
      if (!details && totalIn > 0) {
         double ratio = (double) totalOut / totalIn;
         lines.add(Lang.text("command.report.rate.server", MachineManager.fmt(totalIn), MachineManager.fmt(totalOut), rateColor(ratio), pct(ratio)));
      }
      if (!details || page < pages) lines.add(Lang.text("command.report.rate.hint", details ? page + 1 : 1));
      return lines;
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
      this.plugin.getLogger().log(java.util.logging.Level.FINE, Lang.text("command.stats.schedule-failed"), var4);
      }
   }

   private void stats(CommandSender sender, Action action, String[] args) {
      if (sender instanceof Player player) {
         long now = System.currentTimeMillis();
         Long last = this.statsCool.get(player.getUniqueId());
         if (last != null && now - last < STATS_COOLDOWN_MS) {
            this.plugin.msg().send(sender, Lang.text("command.stats.cooldown"));
            return;
         }
         this.statsCool.put(player.getUniqueId(), now);
         if (this.statsCool.size() > 512) {
            this.statsCool.values().removeIf(stamp -> now - stamp > 60000L);
         }
      }
      File ledger = new File(this.plugin.getDataFolder(), "ledger");
      switch (action) {
         case STATS -> this.total(sender, ledger);
         case STATS_TODAY -> {
            LocalDate today = LocalDate.now();
            this.flow(sender, ledger, Lang.text("command.stats.today"), null, null, today, today);
         }
         case STATS_ME -> {
            if (sender instanceof Player player) {
               this.flow(sender, ledger, Lang.text("command.stats.personal"), player.getUniqueId(), player.getName(), null, null);
            } else {
               this.plugin.msg().send(sender, Lang.text("command.denied.stats-console"));
            }
         }
         case STATS_OTHER -> {
            Player player = Bukkit.getPlayerExact(args[1]);
            this.flow(sender, ledger, Lang.text("command.stats.player", args[1]), player == null ? null : player.getUniqueId(), player == null ? args[1] : player.getName(), null, null);
         }
         default -> throw new IllegalArgumentException(action.name());
      }
   }

   private void total(CommandSender var1, File var2) {
      LocalDate var3 = LocalDate.now();
      STATS_POOL.execute(() -> {
         Stats.Totals var4;
         Stats.Totals var5;
         Map<Machine.Kind, Stats.Totals> var6;
         try {
            var4 = Stats.scan(var2, null, null, null, null);
            var5 = Stats.scan(var2, var3, var3, null, null);
            var6 = Stats.byKind(var2);
         } catch (RuntimeException var10) {
            this.plugin.getLogger().warning(Lang.text("command.stats.log-total", var10));
            var4 = new Stats.Totals();
            var5 = new Stats.Totals();
            var6 = new HashMap<>();
         }

         Stats.Totals var7 = var4;
         Stats.Totals var8 = var5;
         Map<Machine.Kind, Stats.Totals> var9 = var6;
         this.backToMain(var1, () -> this.printTotal(var1, var7, var9, var8));
      });
   }

   private void printTotal(CommandSender var1, Stats.Totals var2, Map<Machine.Kind, Stats.Totals> var3, Stats.Totals var4) {
      this.plugin.msg().raw(var1, Lang.text("command.report.total.title"));
      if (var2.empty()) {
         this.plugin.msg().raw(var1, Lang.text("command.report.total.empty"));
      } else {
         this.plugin.msg().raw(var1, Lang.text("command.report.total.all-time"));
         this.plugin.msg().raw(var1, Lang.text("command.report.total.amounts", MachineManager.fmt(var2.bet), MachineManager.fmt(var2.pay)));
         this.plugin
            .msg()
            .raw(var1, Lang.text("command.report.total.net", money(var2.bet - var2.pay), pct(var2.rtp()), MachineManager.fmt(var2.rounds)));
         if (var2.missingRounds > 0L) {
            this.plugin.msg().raw(var1, Lang.text("command.report.total.legacy-rounds", MachineManager.fmt(var2.missingRounds)));
         }

         if (var4.empty()) {
            this.plugin.msg().raw(var1, Lang.text("command.report.total.today-empty"));
         } else {
            this.plugin
               .msg()
               .raw(
                  var1,
                  Lang.text("command.report.total.today", MachineManager.fmt(var4.bet), MachineManager.fmt(var4.pay), money(var4.bet - var4.pay), MachineManager.fmt(var4.rounds))
               );
         }

         ArrayList<Machine.Kind> var5 = new ArrayList<>(var3.keySet());
         var5.sort((var1x, var2x) -> Long.compare(var3.get(var2x).bet, var3.get(var1x).bet));
         if (!var5.isEmpty()) {
            this.plugin.msg().raw(var1, Lang.text("command.report.total.by-machine"));
         }

         for (Machine.Kind var7 : var5) {
            Stats.Totals var8 = var3.get(var7);
            this.plugin
               .msg()
               .raw(
                  var1,
                  Lang.text("command.report.total.machine", MachineManager.kindName(var7), MachineManager.fmt(var8.bet), MachineManager.fmt(var8.pay), money(var8.bet - var8.pay), MachineManager.fmt(var8.rounds), var8.missingRounds > 0L ? Lang.text("command.report.total.legacy-marker") : "")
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
            this.plugin.getLogger().warning(Lang.text("command.stats.log-flow", var11));
            return;
         }

         Stats.Totals var10 = var8;
         this.backToMain(var1, () -> this.printFlow(var1, var3, var10, var9, var6 != null));
      });
   }

   private void printFlow(CommandSender var1, String var2, Stats.Totals var3, LocalDate var4, boolean var5) {
      this.plugin.msg().raw(var1, Lang.text("command.report.flow.title", var2));
      if (var3.empty()) {
         this.plugin.msg().raw(var1, Lang.text("command.report.flow.empty"));
         if (var4 != null) {
            this.plugin.msg().raw(var1, Lang.text("command.report.flow.started", day(var4)));
         } else {
            this.plugin.msg().raw(var1, Lang.text("command.report.flow.not-started"));
         }
      } else {
         long var6 = var3.net();
         this.plugin
            .msg()
            .raw(
               var1,
               Lang.text("command.report.flow.amounts", MachineManager.fmt(var3.bet), MachineManager.fmt(var3.pay), MachineManager.fmt(var3.rounds))
            );
         this.plugin.msg().raw(var1, Lang.text("command.report.flow.net", money(var6), var6 > 0L ? Lang.text("command.report.flow.profit") : (var6 < 0L ? Lang.text("command.report.flow.loss") : Lang.text("command.report.flow.break-even"))));
         this.plugin.msg().raw(var1, Lang.text("command.report.flow.extremes", MachineManager.fmt(var3.bestGain), MachineManager.fmt(var3.worstLoss)));
         if (var3.missingRounds > 0L) {
            this.plugin.msg().raw(var1, Lang.text("command.report.flow.legacy-rounds", MachineManager.fmt(var3.missingRounds)));
         }

         if (var4 != null && !var5) {
            this.plugin.msg().raw(var1, Lang.text("command.report.flow.since", day(var4)));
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

   private void help(CommandSender sender, Access access) {
      this.plugin.msg().raw(sender, "&8&m────────────&r &6&lMineVegas&r &8&m────────────&r");
      if (SlotCommands.allowed(Action.BET, access)) {
         this.plugin.msg().raw(sender, Lang.text("command.help.player"));
         this.plugin.msg().raw(sender, Lang.text("command.help.right-click"));
         this.plugin.msg().raw(sender, Lang.text("command.help.spin"));
      }
      for (HelpLinks.Entry entry : HelpLinks.playerEntries(access)) HelpLinks.send(sender, entry);
      if (access.admin()) {
         this.adminHelp(sender, access);
      } else if (!access.use()) {
         this.plugin.msg().send(sender, Lang.text("command.denied.use"));
      }
   }

   private void adminHelp(CommandSender sender, Access access) {
      List<HelpLinks.Entry> administration = HelpLinks.adminEntries(access, sender.hasPermission(SlotCommands.PANEL_PERMISSION));
      if (!administration.isEmpty()) {
         this.plugin.msg().raw(sender, Lang.text("command.help.admin"));
         this.plugin.msg().raw(sender, Lang.text("command.help.details"));
         for (HelpLinks.Entry entry : administration) HelpLinks.send(sender, entry);
      }
      List<HelpLinks.Entry> points = HelpLinks.pointsEntries(access);
      if (!points.isEmpty()) {
         this.plugin.msg().raw(sender, Lang.text("command.help.points-admin"));
         for (HelpLinks.Entry entry : points) HelpLinks.send(sender, entry);
      }
   }

   private static String fmt(double var0) {
      return String.valueOf(Math.round(var0 * 100.0) / 100.0);
   }

   private static String trim(double var0) {
      return var0 == Math.rint(var0) ? String.valueOf((long)var0) : String.valueOf(var0);
   }

   @Override
   public List<String> onTabComplete(@org.jetbrains.annotations.NotNull CommandSender sender, @org.jetbrains.annotations.NotNull Command command, @org.jetbrains.annotations.NotNull String label, String @org.jetbrains.annotations.NotNull [] args) {
      var completions = SlotCommands.complete(args, this.access(sender),
         () -> this.plugin.cfg().tiers.stream().map(String::valueOf).toList(),
         () -> Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(),
         () -> this.plugin.machines().all().stream().map(machine -> machine.name).toList());
      boolean managementOptions = args.length == 2 && SlotCommands.resolve(new String[]{args[0]}) == Action.ADMIN;
      return !managementOptions || sender.hasPermission(SlotCommands.PANEL_PERMISSION) ? completions
         : completions.stream().filter(value -> !Action.PANEL.spellings().contains(value)).toList();
   }
}
