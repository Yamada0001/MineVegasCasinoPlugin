package com.minevegascasino.plugin;

import com.minevegascasino.plugin.command.CmdSlot;
import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.data.Ledger;
import com.minevegascasino.plugin.data.Ranking;
import com.minevegascasino.plugin.economy.Eco;
import com.minevegascasino.plugin.economy.Points;
import com.minevegascasino.plugin.games.blackjack.BlackjackTask;
import com.minevegascasino.plugin.games.derby.DerbyTask;
import com.minevegascasino.plugin.games.derby.RacePlan;
import com.minevegascasino.plugin.games.plinko.PlinkoTask;
import com.minevegascasino.plugin.games.poker.PokerLobby;
import com.minevegascasino.plugin.games.poker.PokerRound;
import com.minevegascasino.plugin.games.poker.PokerTask;
import com.minevegascasino.plugin.games.roulette.RouletteTask;
import com.minevegascasino.plugin.games.shared.GameTask;
import com.minevegascasino.plugin.games.slot.Odds;
import com.minevegascasino.plugin.games.slot.SpinTask;
import com.minevegascasino.plugin.games.wheel.WheelTable;
import com.minevegascasino.plugin.games.wheel.WheelTask;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Listeners;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.machine.MachineManager;
import com.minevegascasino.plugin.shop.Shop;
import com.minevegascasino.plugin.util.ChatInput;
import com.minevegascasino.plugin.util.Debug;
import com.minevegascasino.plugin.util.Sched;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class MineVegasCasinoPlugin extends JavaPlugin {
   private static MineVegasCasinoPlugin instance;
   private SlotConfig config;
   private MachineManager machines;
   private Eco eco;
   private Msg msg;
   private Ranking rank;
   private Ledger ledger;
   private Points points;
   private Shop shop;
   private ChatInput chat;
   private final Debug debug = new Debug();
   private final Random random = new Random();
   private final Map<UUID, Integer> bets = new ConcurrentHashMap<>();
   private final Map<UUID, Integer> lanes = new ConcurrentHashMap<>();
   private final Map<UUID, Integer> colors = new ConcurrentHashMap<>();
   private final Map<Machine, PokerLobby> lobbies = new ConcurrentHashMap<>();
   private final Set<GameTask> running = ConcurrentHashMap.newKeySet();
   private File betsFile;
   private Sched.Handle saveTask;
   private Sched.Handle betsSaveTask;
   private Sched.Handle rankTicker;
   private int auditTick;
   private static final int AUDIT_EVERY = 150;
   private long lastRebuild;

   public static MineVegasCasinoPlugin inst() {
      return instance;
   }

   public SlotConfig cfg() {
      return this.config;
   }

   public MachineManager machines() {
      return this.machines;
   }

   public Eco eco() {
      return this.eco;
   }

   public Msg msg() {
      return this.msg;
   }

   public Ranking rank() {
      return this.rank;
   }

   public Ledger ledger() {
      return this.ledger;
   }

   public Points points() {
      return this.points;
   }

   public Shop shop() {
      return this.shop;
   }

   public ChatInput chat() {
      return this.chat;
   }

   public Debug debug() {
      return this.debug;
   }

   @Override
   public void onEnable() {
      instance = this;
      this.saveDefaultConfig();
      Lang.load(this);
      this.config = new SlotConfig();
      this.config.load(this.getConfig(), this.getLogger());
      this.reportWarnings();
      if (!this.config.ready()) {
         this.getLogger().severe(Lang.text("service.plugin.invalid-symbols"));
         this.getServer().getPluginManager().disablePlugin(this);
      } else {
         this.eco = Eco.hook();
         if (this.eco == null) {
            this.getLogger().severe(Lang.text("service.plugin.missing-economy"));
            this.getServer().getPluginManager().disablePlugin(this);
         } else {
            this.getLogger().info(Lang.text("service.plugin.economy-connected", this.eco.providerName()));
            this.msg = new Msg(this.config.prefix);
            this.chat = new ChatInput(this);
            this.applyPending("ranking.yml", "machines.yml", "players.yml", "points.yml");
            this.ledger = new Ledger(this);
            this.ledger.start();
            this.points = new Points(this);
            this.points.load();
            this.shop = new Shop();
            this.shop.load(this, this.getLogger());
            if (!this.shop.empty()) {
               for (String var2 : this.shop.warnings()) {
                  this.getLogger().warning(Lang.text("service.plugin.shop.warning", var2));
               }
            }

            if (Shop.selfTest()) {
               this.getLogger().info(Lang.text("service.plugin.shop.serialization-ok"));
            } else {
               this.getLogger().severe(Lang.text("service.plugin.shop.serialization-failed"));
            }

            this.rank = new Ranking(this);
            this.rank.load();
            this.machines = new MachineManager(this);
            this.betsFile = new File(this.getDataFolder(), "players.yml");
            this.loadBets();
            this.machines.load();
            int var4 = this.machines.cleanStale();
            if (var4 > 0) {
               this.getLogger().info(Lang.text("service.plugin.stale-displays-cleared", var4));
            }

            try {
               Sched.later(this, () -> {
                  if (this.machines != null) {
                     this.machines.spawnAll();
                  }
               }, 20L);
            } catch (Throwable var3) {
               this.getLogger().warning(Lang.text("service.plugin.machine-start-schedule-failed", var3));
            }

            CmdSlot var5 = new CmdSlot(this);
            var slotCommand = java.util.Objects.requireNonNull(this.getCommand("slot"), "Missing slot command in plugin.yml");
            slotCommand.setExecutor(var5);
            slotCommand.setTabCompleter(var5);

            this.getServer().getPluginManager().registerEvents(new Listeners(this), this);
            this.getServer().getPluginManager().registerEvents(new com.minevegascasino.plugin.command.AdminPanel(this), this);
            this.getServer().getPluginManager().registerEvents(this.chat, this);
            this.rankTicker = Sched.timerGlobal(this, () -> {
               if (this.rank != null) {
                  this.rank.tick();
               }

               if (this.points != null) {
                  this.points.tick();
               }

               if (++this.auditTick % 150 == 0) {
                  this.logEntityAudit();
               }
            }, 40L, 40L);
            this.logSummary();
         }
      }
   }

   @Override
   public void onDisable() {
      com.minevegascasino.plugin.command.AdminPanel.invalidate();
      com.minevegascasino.plugin.shop.ShopEdit.invalidateAll();
      for (GameTask var3 : new ArrayList<>(this.running)) {
         var3.abort();
      }

      this.running.clear();
      if (this.rankTicker != null) {
         Sched.cancel(this.rankTicker);
         this.rankTicker = null;
      }

      if (this.machines != null) {
         this.machines.save();
         this.machines.shutdown();
      }

      if (this.rank != null) {
         this.rank.saveNow();
      }

      if (this.points != null) {
         this.points.saveNow();
      }

      if (this.ledger != null) {
         this.ledger.close();
      }

      if (this.betsSaveTask != null) {
         Sched.cancel(this.betsSaveTask);
         this.betsSaveTask = null;
      }

      this.saveBets();
      if (this.saveTask != null) {
         Sched.cancel(this.saveTask);
         this.saveTask = null;
      }

      CmdSlot.shutdownPool();
      instance = null;
   }

   private void logEntityAudit() {
      this.machines.ensureAll(var1 -> {
         if (var1 > 0) {
            this.getLogger().warning(Lang.text("service.plugin.audit.displays-restored", var1));
         }

         this.machines.audit(this::logAuditRows);
      });
   }

   private void logAuditRows(List<MachineManager.Health> var1) {
      int var2 = 0;
      int var3 = 0;
      int var4 = 0;

      for (MachineManager.Health var6 : var1) {
         if (var6.actual() >= 0) {
            var4++;
            var2 += var6.expected();
            var3 += var6.actual();
         }
      }

      Runtime var9 = Runtime.getRuntime();
      long var10 = 1048576L;
      this.getLogger().info(Lang.text(
         "service.plugin.audit.summary",
         var1.size(),
         var4,
         var3,
         var2,
         this.machines.spawnedTotal(),
         this.machines.despawnedTotal(),
         this.machines.rebuildTotal(),
         this.running.size(),
         Bukkit.getOnlinePlayers().size(),
         (var9.totalMemory() - var9.freeMemory()) / var10,
         var9.maxMemory() / var10
      ));
      if (var3 > var2) {
         int var8 = var3 - var2;
         this.machines.purgeEach(var2x -> this.getLogger().warning(Lang.text("service.plugin.audit.orphans-cleared", var8, var2x)));
      }

      if (this.machines.rebuildTotal() - this.lastRebuild > 0L) {
         this.getLogger().warning(Lang.text("service.plugin.audit.rebuilds", this.machines.rebuildTotal() - this.lastRebuild));
      }

      this.lastRebuild = this.machines.rebuildTotal();
   }

   public int betOf(Player var1) {
      Integer var2 = this.bets.get(var1.getUniqueId());
      return var2 != null && this.config.tiers.contains(var2) ? var2 : this.config.defaultBet;
   }

   public void setBet(Player var1, int var2) {
      Integer var3 = this.bets.put(var1.getUniqueId(), var2);
      if (var3 == null || var3 != var2) {
         this.requestSaveBets();
      }
   }

   public boolean isSpinning(Player var1) {
      for (GameTask var3 : this.running) {
         if (var3.playerId() != null && var3.playerId().equals(var1.getUniqueId())) {
            return true;
         }

         if (var3 instanceof PokerRound var4 && var4.has(var1.getUniqueId())) {
            return true;
         }
      }

      return false;
   }

   public int laneOf(Player var1) {
      Integer var2 = this.lanes.get(var1.getUniqueId());
      return var2 == null ? 0 : Math.floorMod(var2, 4);
   }

   public void setLane(Player var1, int var2) {
      int var3 = Math.floorMod(var2, 4);
      Integer var4 = this.lanes.put(var1.getUniqueId(), var3);
      if (var4 == null || var4 != var3) {
         this.requestSaveBets();
      }
   }

   public int colorOf(Player var1) {
      Integer var2 = this.colors.get(var1.getUniqueId());
      return var2 == null ? 0 : Math.floorMod(var2, 3);
   }

   public void setColor(Player var1, int var2) {
      int var3 = Math.floorMod(var2, 3);
      Integer var4 = this.colors.put(var1.getUniqueId(), var3);
      if (var4 == null || var4 != var3) {
         this.requestSaveBets();
      }
   }

   public boolean startSpin(Player player, Machine machine) {
      return switch (machine.kind) {
         case WHEEL -> this.startWheel(player, machine);
         case DERBY -> this.startRace(player, machine);
         case PLINKO -> this.startPlinko(player, machine);
         case ROULETTE -> this.startRoulette(player, machine);
         case BLACKJACK -> this.startBlackjack(player, machine);
         case POKER -> this.startPoker(player, machine);
         case SLOT -> this.startSlot(player, machine);
      };
   }

   private boolean nearMachine(Player player, Machine machine) {
      World world = Bukkit.getWorld(machine.worldName);
      return world != null && player.getWorld().equals(world)
         && player.getLocation().distanceSquared(machine.center(world)) <= 64.0;
   }

   private boolean safePayout(Machine machine, int bet) {
      if (bet <= 0 || machine.kind == Machine.Kind.BLACKJACK && bet > Integer.MAX_VALUE / 2
         || machine.kind == Machine.Kind.POKER && bet > Integer.MAX_VALUE / 3) return false;
      double maximum = switch (machine.kind) {
         case SLOT -> this.config.symbols.stream().mapToDouble(symbol -> Math.max(symbol.pair(), symbol.triple())).max().orElse(0);
         case WHEEL -> 5.0;
         case DERBY -> Math.max(this.config.derbyChampion, this.config.derbySecond) / 100.0;
         case PLINKO -> 7.0;
         case ROULETTE -> 27.75;
         case BLACKJACK -> 4.0;
         case POKER -> 55.0;
      };
      try {
         if (!Double.isFinite(maximum) || maximum < 0) return false;
         var amount = java.math.BigDecimal.valueOf(bet).multiply(java.math.BigDecimal.valueOf(maximum));
         com.minevegascasino.plugin.machine.Payouts.scale(amount, machine.payoutFactor());
         return amount.compareTo(java.math.BigDecimal.valueOf(Long.MAX_VALUE)) < 0;
      } catch (ArithmeticException | IllegalArgumentException ex) {
         return false;
      }
   }

   private boolean charge(Player var1, Machine var2, int var3) {
      if (!this.config.ready()) {
         this.msg.send(var1, Lang.text("service.plugin.play.invalid-config"));
         return false;
      } else if (!var1.hasPermission("minevegascasino.use")) {
         this.msg.send(var1, Lang.text("service.plugin.play.no-permission"));
         return false;
      } else if (var2.busy) {
         this.msg.send(var1, this.config.msgSpinning);
         return false;
      } else if (this.isSpinning(var1)) {
         this.msg.send(var1, this.config.msgBusy);
         return false;
      } else if (!this.safePayout(var2, var3)) {
         this.msg.send(var1, Lang.text("admin.factor.overflow"));
         return false;
      } else if (!this.eco.has(var1, var3)) {
         this.msg.send(var1, Msg.fill(this.config.msgNoMoney, "bet", String.valueOf(var3)));
         return false;
      } else if (!this.machines.ensure(var2)) {
         this.msg.send(var1, Lang.text("service.plugin.play.unloaded-world"));
         return false;
      } else if (!this.nearMachine(var1, var2)) {
         this.msg.send(var1, Lang.text("service.plugin.play.too-far"));
         return false;
      } else if (!this.eco.take(var1, var3)) {
         this.msg.send(var1, Lang.text("service.plugin.play.charge-failed"));
         this.getLogger().warning(Lang.text("service.plugin.play.charge-warning", var1.getName(), var3, var2.name));
         return false;
      } else {
         return true;
      }
   }

   private boolean play(Player var1, Machine var2, int var3, Runnable var4) {
      if (!this.charge(var1, var2, var3)) {
         return false;
      }

      try {
         var2.busy = true;
         var4.run();
         return true;
      } catch (Throwable var7) {
         var2.busy = false;
         this.getLogger().log(Level.SEVERE, Lang.text("service.plugin.play.start-failed", var1.getName(), var2.name, var3), var7);
         boolean var6 = this.eco.give(var1, var3);
         this.msg.send(var1, var6 ? Lang.text("service.plugin.play.refunded", var3) : Lang.text("service.plugin.play.refund-failed"));
         return false;
      }
   }

   private boolean startSlot(Player var1, Machine var2) {
      int var3 = this.betOf(var1);
      return this.play(var1, var2, var3, () -> {
         Debug.Entry var4 = this.debug.take(var1.getUniqueId(), var2);
         int[] var5 = var4 == null ? this.config.odds.spin(this.random) : Debug.slotResult(this.config, var4);
         double var6 = this.config.odds.multiplier(var5[0], var5[1], var5[2]);
         long var8 = Math.round(var3 * var6);
         new SpinTask(this, var2, var1, var3, var5, var6, var8).begin();
      });
   }

   private boolean startWheel(Player var1, Machine var2) {
      int var3 = this.betOf(var1);
      return this.play(var1, var2, var3, () -> {
         Debug.Entry var4 = this.debug.take(var1.getUniqueId(), var2);
         int var5 = Debug.wheelSegment(var4);
         int var6 = var5 >= 0 ? var5 : WheelTable.roll(this.random);
         long var7 = WheelTable.payout(var3, var6, this.config.wheelDivisor);
         new WheelTask(this, var2, var1, var3, var6, var7).begin();
      });
   }

   private boolean startRace(Player var1, Machine var2) {
      int var3 = this.betOf(var1);
      int var4 = this.laneOf(var1);
      return this.play(var1, var2, var3, () -> {
         Debug.Entry var5 = this.debug.take(var1.getUniqueId(), var2);
         int var6 = Debug.derbyWinner(var5, var4);
         int var7 = var6 >= 0 ? var6 : this.random.nextInt(4);
         RacePlan.Plan var8 = RacePlan.plan(var7, this.random.nextLong());
         new DerbyTask(this, var2, var1, var3, var4, var8).begin();
      });
   }

   private boolean startPlinko(Player var1, Machine var2) {
      int var3 = this.betOf(var1);
      return this.play(var1, var2, var3, () -> {
         Debug.Entry var4 = this.debug.take(var1.getUniqueId(), var2);
         new PlinkoTask(this, var2, var1, var3, this.random.nextLong(), Debug.plinkoPocket(var4)).begin();
      });
   }

   private boolean startRoulette(Player var1, Machine var2) {
      int var3 = this.betOf(var1);
      int var4 = this.colorOf(var1);
      return this.play(var1, var2, var3, () -> {
         Debug.Entry var5 = this.debug.take(var1.getUniqueId(), var2);
         int var6 = Debug.roulettePocket(var5, var4);
         int var7 = var6 >= 0 ? var6 : this.random.nextInt(37);
         new RouletteTask(this, var2, var1, var3, var4, var7).begin();
      });
   }

   private boolean startBlackjack(Player var1, Machine var2) {
      int var3 = this.betOf(var1);
      return this.play(var1, var2, var3, () -> {
         Debug.Entry var4 = this.debug.take(var1.getUniqueId(), var2);
         new BlackjackTask(this, var2, var1, var3, this.random.nextLong(), Debug.blackjackNatural(var4)).begin();
      });
   }

   public BlackjackTask blackjackTask(Machine var1) {
      for (GameTask var3 : this.running) {
         if (var3 instanceof BlackjackTask var4 && var4.machine() == var1) {
            return var4;
         }
      }

      return null;
   }

   private boolean startPoker(Player var1, Machine var2) {
      int var3 = this.betOf(var1);
      boolean var4 = this.play(var1, var2, var3, () -> new PokerTask(this, var2, var1, var3, this.random.nextLong()).begin());
      if (var4) {
         this.lobby(var2).clear();
      }

      return var4;
   }

   public PokerTask pokerTask(Machine var1) {
      for (GameTask var3 : this.running) {
         if (var3 instanceof PokerTask var4 && var4.machine() == var1) {
            return var4;
         }
      }

      return null;
   }

   public PokerRound roundTask(Machine var1) {
      for (GameTask var3 : this.running) {
         if (var3 instanceof PokerRound var4 && var4.machine() == var1) {
            return var4;
         }
      }

      return null;
   }

   public PokerLobby lobby(Machine machine) {
      return this.lobbies.computeIfAbsent(machine, key -> new PokerLobby(key, this.config.defaultBet));
   }

   public void dropLobby(Machine var1) {
      if (var1 != null) {
         this.lobbies.remove(var1);
      }
   }

   public void leavePokerLobbies(UUID player) {
      for (PokerLobby lobby : this.lobbies.values()) {
         if (lobby.leave(player)) PokerLobby.refresh(this, lobby.machine());
      }
   }

   public void track(GameTask var1) {
      this.running.add(var1);
   }

   public void untrack(GameTask var1) {
      this.running.remove(var1);
   }

   public Set<GameTask> running() {
      return this.running;
   }

   public long book(Machine var1, UUID var2, String var3, long var4, long var6, String var8) {
      if (var1 != null && var2 != null && var4 > 0L) {
         long var9 = this.points == null ? 0L : this.points.earn(var2, var3, var4);
         if (this.ledger != null) {
            this.ledger.bet(var2, var3, var1, var4, var6, var9, var8);
         }

         return var9;
      } else {
         return 0L;
      }
   }

   public void requestSaveBets() {
      if (this.betsSaveTask == null) {
         this.betsSaveTask = Sched.later(this, () -> {
            this.betsSaveTask = null;
            this.saveBets();
         }, 40L);
      }
   }

   public void requestSave() {
      if (this.saveTask == null) {
         this.saveTask = Sched.later(this, () -> {
            this.saveTask = null;
            if (this.machines != null) {
               this.machines.save();
            }
         }, 100L);
      }
   }

   private void loadBets() {
      this.bets.clear();
      if (this.betsFile.isFile()) {
         YamlConfiguration config = YamlConfiguration.loadConfiguration(this.betsFile);
         this.loadPlayerChoices(config.getConfigurationSection("bets"), this.bets);
         this.loadPlayerChoices(config.getConfigurationSection("colors"), this.colors);
         this.loadPlayerChoices(config.getConfigurationSection("lanes"), this.lanes);
      }
   }

   private void loadPlayerChoices(org.bukkit.configuration.ConfigurationSection section, Map<UUID, Integer> choices) {
      if (section == null) {
         return;
      }
      for (String id : section.getKeys(false)) {
         try {
            choices.put(UUID.fromString(id), section.getInt(id));
         } catch (IllegalArgumentException invalidId) {
            this.getLogger().warning(Lang.text("service.plugin.players.invalid-uuid", id));
         }
      }
   }

   private void saveBets() {
      if (this.betsFile != null) {
         int var1 = this.bets.size() + this.lanes.size() + this.colors.size();
         if (var1 > 20000) {
            this.getLogger().warning(Lang.text("service.plugin.players.large-table", var1));
         }

         YamlConfiguration var2 = new YamlConfiguration();

         for (Entry<UUID, Integer> var4 : this.bets.entrySet()) {
            var2.set("bets." + var4.getKey(), var4.getValue());
         }

         for (Entry<UUID, Integer> var8 : this.lanes.entrySet()) {
            var2.set("lanes." + var8.getKey(), var8.getValue());
         }

         for (Entry<UUID, Integer> var9 : this.colors.entrySet()) {
            var2.set("colors." + var9.getKey(), var9.getValue());
         }

         try {
            if (!this.getDataFolder().isDirectory() && !this.getDataFolder().mkdirs()) {
               return;
            }

            var2.save(this.betsFile);
         } catch (IOException var5) {
            this.getLogger().warning(Lang.text("service.plugin.players.save-failed", var5.getMessage()));
         }
      }
   }

   private void applyPending(String... var1) {
      for (String var5 : var1) {
         File var6 = new File(this.getDataFolder(), var5 + ".pending");
         if (var6.isFile()) {
            File var7 = new File(this.getDataFolder(), var5);

            try {
               if (var7.isFile()) {
                  File var8 = new File(this.getDataFolder(), var5 + ".bak_pending_" + System.currentTimeMillis());
                  Files.copy(var7.toPath(), var8.toPath(), StandardCopyOption.REPLACE_EXISTING);
               }

               Files.copy(var6.toPath(), var7.toPath(), StandardCopyOption.REPLACE_EXISTING);
               Files.deleteIfExists(var6.toPath());
               this.getLogger().info(Lang.text("service.plugin.pending.applied", var5, var7.length()));
            } catch (IOException var9) {
               this.getLogger().severe(Lang.text("service.plugin.pending.failed", var5, var9));
            }
         }
      }
   }

   public void reloadEverything() {
      com.minevegascasino.plugin.command.AdminPanel.invalidate();
      com.minevegascasino.plugin.shop.ShopEdit.invalidateAll();
      this.lobbies.clear();
      for (GameTask var3 : new ArrayList<>(this.running)) {
         var3.abort();
      }

      this.running.clear();
      this.reloadConfig();
      Lang.load(this);
      this.config = new SlotConfig();
      this.config.load(this.getConfig(), this.getLogger());
      this.reportWarnings();
      this.msg = new Msg(this.config.prefix);
      this.reloadShop();
      if (this.ledger != null) {
         this.ledger.applyConfig(this.config);
      }

      if (this.machines != null) {
         this.machines.despawnAll();
         if (this.config.ready()) {
            this.machines.spawnAll();
         }
      }

      this.logSummary();
   }

   public void reloadShop() {
      Shop var1 = new Shop();
      var1.load(this, this.getLogger());
      this.shop = var1;

      for (String var3 : this.shop.warnings()) {
         this.getLogger().warning(Lang.text("service.plugin.shop.warning", var3));
      }
   }

   private void reportWarnings() {
      for (String var2 : this.config.warnings) {
         this.getLogger().warning(Lang.text("service.plugin.config-warning", var2));
      }
   }

   private void logSummary() {
      if (this.config.ready()) {
         Odds var1 = this.config.odds;
         double var2 = var1.rtpByEnumeration();
         this.getLogger().info(Lang.text(
            "service.plugin.summary.symbols",
            this.config.symbols.size(),
            String.format("%.2f", var1.rtp() * 100.0),
            String.format("%.2f", var1.hitRate() * 100.0),
            String.format("%.2f", var1.tripleRate() * 100.0),
            String.format("%.2f", var1.rtp() / Math.max(1.0E-9, var1.hitRate()))
         ));
         if (Math.abs(var2 - var1.rtp()) > 1.0E-9) {
            this.getLogger().severe(Lang.text(
               "service.plugin.summary.odds-mismatch", String.format("%.10f", var1.rtp()), String.format("%.10f", var2)
            ));
         }

         this.getLogger().info(Lang.text(
            "service.plugin.summary.wheel",
            String.format("%.2f", WheelTable.rtp(this.config.wheelDivisor) * 100.0),
            String.format("%.0f", (1.0 - WheelTable.hitRate()) * 100.0),
            String.format("%.0f", WheelTable.hitRate() * 100.0),
            String.format("%.0f", WheelTable.profitRate(this.config.wheelDivisor) * 100.0),
            this.config.wheelDivisor
         ));
         this.getLogger().info(Lang.text(
            "service.plugin.summary.derby",
            String.format("%.2f", (this.config.derbyChampion + this.config.derbySecond) / 4.0),
            this.config.derbyChampion,
            this.config.derbySecond
         ));
         this.getLogger().info(Lang.text(
            "service.plugin.summary.machines", this.machines.all().size(), this.config.tiers, this.config.defaultBet
         ));
         if (this.rank != null) {
            int var4 = 0;
            int var5 = 0;

            for (Machine var7 : this.machines.all()) {
               int var8 = this.rank.size(var7);
               if (var8 > 0) {
                  var4++;
               }

               var5 += var8;
            }

            this.getLogger().info(this.config.rankEnabled
               ? Lang.text("service.plugin.summary.ranking-enabled", this.config.rankSize, var4, var5)
               : Lang.text("service.plugin.summary.ranking-disabled", var4, var5));
         }

         if (this.points != null) {
            int shopItemCount = this.shop == null ? 0 : Math.min(this.shop.items().size(), 21);
            this.getLogger().info(this.config.pointsEnabled
               ? Lang.text("service.plugin.summary.points-enabled", this.config.pointsPer, this.points.size(), this.points.total(), shopItemCount)
               : Lang.text("service.plugin.summary.points-disabled", this.points.size(), this.points.total(), shopItemCount));
         }

         this.logBuildStamp();
      }
   }

   private void logBuildStamp() {
      try {
         File var1 = new File(this.getClass().getProtectionDomain().getCodeSource().getLocation().toURI());
         byte[] var2 = Files.readAllBytes(var1.toPath());
         byte[] var3 = MessageDigest.getInstance("SHA-256").digest(var2);
         StringBuilder var4 = new StringBuilder();

         for (int var5 = 0; var5 < 8; var5++) {
            var4.append(String.format("%02x", var3[var5]));
         }

         this.getLogger().info(Lang.text("service.plugin.build-stamp", var1.getName(), var2.length, var4));
      } catch (Throwable var6) {
         this.getLogger().fine(Lang.text("service.plugin.build-stamp-failed", var6));
      }
   }

   public Set<UUID> runningPlayers() {
      HashSet<UUID> var1 = new HashSet<>();

      for (GameTask var3 : this.running) {
         if (var3 instanceof PokerRound var4) {
            for (PokerRound.Seat var6 : var4.seats()) {
               var1.add(var6.id());
            }
         } else if (var3.playerId() != null) {
            var1.add(var3.playerId());
         }
      }

      return var1;
   }
}
