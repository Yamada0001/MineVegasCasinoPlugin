package com.minevegascasino.plugin;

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
   private SlotConfig config = new SlotConfig();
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
      this.config = new SlotConfig();
      this.config.load(this.getConfig(), this.getLogger());
      this.reportWarnings();
      if (!this.config.ready()) {
         this.getLogger().severe("符号表不可用（有效图案不足 2 个），插件停用。检查 config.yml 的 symbols 段。");
         this.getServer().getPluginManager().disablePlugin(this);
      } else {
         this.eco = Eco.hook();
         if (this.eco == null) {
            this.getLogger().severe("没有找到 Vault 经济服务（本插件是 EssentialsX），插件停用。");
            this.getServer().getPluginManager().disablePlugin(this);
         } else {
            this.getLogger().info("经济接入：" + this.eco.providerName());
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
                  this.getLogger().warning("[商店] " + var2);
               }
            }

            if (Shop.selfTest()) {
               this.getLogger().info("[商店] 物品序列化自检通过，自定义物品可以正常存取");
            } else {
               this.getLogger().severe("[商店] 物品序列化自检失败：上架的自定义物品可能存不住，先别上架");
            }

            this.rank = new Ranking(this);
            this.rank.load();
            this.machines = new MachineManager(this);
            this.betsFile = new File(this.getDataFolder(), "players.yml");
            this.loadBets();
            this.machines.load();
            int var4 = this.machines.cleanStale();
            if (var4 > 0) {
               this.getLogger().info("清掉 " + var4 + " 个上次遗留的展示实体");
            }

            try {
               Sched.later(this, () -> {
                  if (this.machines != null) {
                     this.machines.spawnAll();
                  }
               }, 20L);
            } catch (Throwable var3) {
               this.getLogger().warning("机器启动排期失败，改由区块加载时自愈：" + var3);
            }

            CmdSlot var5 = new CmdSlot(this);
            if (this.getCommand("slot") != null) {
               this.getCommand("slot").setExecutor(var5);
               this.getCommand("slot").setTabCompleter(var5);
            }

            this.getServer().getPluginManager().registerEvents(new Listeners(this), this);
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
            this.getLogger().warning("[巡检] 补齐了 " + var1 + " 台机器的展示实体");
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
      this.getLogger()
         .info(
            String.format(
               "[巡检] 机器 %d 台（%d 台在加载区）· 实体 实际 %d / 应有 %d · 累计 建%d 拆%d 重建%d · 对局中 %d · 在线 %d · 堆 %d/%d MB",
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
            )
         );
      if (var3 > var2) {
         int var8 = var3 - var2;
         this.machines.purgeEach(var2x -> this.getLogger().warning("[巡检] 实体比应有多了 " + var8 + " 个，已自动清掉 " + var2x + " 个孤儿"));
      }

      if (this.machines.rebuildTotal() - this.lastRebuild > 0L) {
         this.getLogger().warning("[巡检] 本周期内有 " + (this.machines.rebuildTotal() - this.lastRebuild) + " 次整机重建，留意是不是区块反复加载/卸载");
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

   public boolean startSpin(Player var1, Machine var2) {
      switch (var2.kind) {
         case WHEEL:
            return this.startWheel(var1, var2);
         case DERBY:
            return this.startRace(var1, var2);
         case PLINKO:
            return this.startPlinko(var1, var2);
         case ROULETTE:
            return this.startRoulette(var1, var2);
         case BLACKJACK:
            return this.startBlackjack(var1, var2);
         case POKER:
            return this.startPoker(var1, var2);
         default:
            return this.startSlot(var1, var2);
      }
   }

   private boolean nearMachine(Player var1, Machine var2) {
      World var3 = Bukkit.getWorld(var2.worldName);
      return var3 != null && var1.getWorld().equals(var3) ? var1.getLocation().distanceSquared(var2.center(var3)) <= 64.0 : false;
   }

   private boolean charge(Player var1, Machine var2, int var3) {
      if (!this.config.ready()) {
         this.msg.send(var1, "&c机器配置有问题，暂时不能玩。");
         return false;
      } else if (!var1.hasPermission("minevegascasino.use")) {
         this.msg.send(var1, "&c你没有使用赌场机器的权限。");
         return false;
      } else if (var2.busy) {
         this.msg.send(var1, this.config.msgSpinning);
         return false;
      } else if (this.isSpinning(var1)) {
         this.msg.send(var1, this.config.msgBusy);
         return false;
      } else if (!this.eco.has(var1, var3)) {
         this.msg.send(var1, Msg.fill(this.config.msgNoMoney, "bet", String.valueOf(var3)));
         return false;
      } else if (!this.machines.ensure(var2)) {
         this.msg.send(var1, "&c这台机器所在的世界没加载，先用不了。");
         return false;
      } else if (!this.nearMachine(var1, var2)) {
         this.msg.send(var1, "&c离机器太远了，走到机器旁边再玩。");
         return false;
      } else if (!this.eco.take(var1, var3)) {
         this.msg.send(var1, "&c扣款失败，请稍后再试。");
         this.getLogger().warning("[扣款失败] " + var1.getName() + " 注额 " + var3 + " @ " + var2.name);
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
         this.getLogger().log(Level.SEVERE, "[开局失败] " + var1.getName() + " @" + var2.name + " 注额 " + var3 + " 已回滚", var7);
         boolean var6 = this.eco.give(var1, var3);
         this.msg.send(var1, var6 ? "&c开局出了点问题，注额 &f" + var3 + " &c金币已经退回。" : "&c开局出了点问题，注额退回失败，请联系管理员。");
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

   public PokerLobby lobby(Machine var1) {
      PokerLobby var2 = this.lobbies.get(var1);
      if (var2 == null) {
         var2 = new PokerLobby(var1, this.config.defaultBet);
         this.lobbies.put(var1, var2);
      }

      return var2;
   }

   public void dropLobby(Machine var1) {
      if (var1 != null) {
         this.lobbies.remove(var1);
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
         YamlConfiguration var1 = YamlConfiguration.loadConfiguration(this.betsFile);
         if (var1.getConfigurationSection("bets") != null) {
            for (String var3 : var1.getConfigurationSection("bets").getKeys(false)) {
               try {
                  this.bets.put(UUID.fromString(var3), var1.getInt("bets." + var3));
               } catch (IllegalArgumentException var7) {
                  this.getLogger().warning("players.yml 里有非法 UUID：" + var3);
               }
            }
         }

         if (var1.getConfigurationSection("colors") != null) {
            for (String var10 : var1.getConfigurationSection("colors").getKeys(false)) {
               try {
                  this.colors.put(UUID.fromString(var10), var1.getInt("colors." + var10));
               } catch (IllegalArgumentException var6) {
               }
            }
         }

         if (var1.getConfigurationSection("lanes") != null) {
            for (String var11 : var1.getConfigurationSection("lanes").getKeys(false)) {
               try {
                  this.lanes.put(UUID.fromString(var11), var1.getInt("lanes." + var11));
               } catch (IllegalArgumentException var5) {
               }
            }
         }
      }
   }

   private void saveBets() {
      if (this.betsFile != null) {
         int var1 = this.bets.size() + this.lanes.size() + this.colors.size();
         if (var1 > 20000) {
            this.getLogger().warning("玩家人数偏好表已有 " + var1 + " 条（bets/lanes/colors），建议清理 players.yml 里长期不上线的条目");
         }

         YamlConfiguration var2 = new YamlConfiguration();

         for (Entry var4 : this.bets.entrySet()) {
            var2.set("bets." + var4.getKey(), var4.getValue());
         }

         for (Entry var8 : this.lanes.entrySet()) {
            var2.set("lanes." + var8.getKey(), var8.getValue());
         }

         for (Entry var9 : this.colors.entrySet()) {
            var2.set("colors." + var9.getKey(), var9.getValue());
         }

         try {
            if (!this.getDataFolder().isDirectory() && !this.getDataFolder().mkdirs()) {
               return;
            }

            var2.save(this.betsFile);
         } catch (IOException var5) {
            this.getLogger().warning("保存 players.yml 失败：" + var5.getMessage());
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
               this.getLogger().info("[数据] 已应用待替换的 " + var5 + "（" + var7.length() + " 字节）");
            } catch (IOException var9) {
               this.getLogger().severe("[数据] 应用 " + var5 + " 失败，继续用原文件：" + var9);
            }
         }
      }
   }

   public void reloadEverything() {
      for (GameTask var3 : new ArrayList<>(this.running)) {
         var3.abort();
      }

      this.running.clear();
      this.reloadConfig();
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
         this.getLogger().warning("[商店] " + var3);
      }
   }

   private void reportWarnings() {
      for (String var2 : this.config.warnings) {
         this.getLogger().warning("[配置] " + var2);
      }
   }

   private void logSummary() {
      if (this.config.ready()) {
         Odds var1 = this.config.odds;
         double var2 = var1.rtpByEnumeration();
         this.getLogger()
            .info(
               String.format(
                  "符号表 %d 项 · 理论回收率 %.2f%% · 中奖率 %.2f%%（三连 %.2f%%）· 平均中奖 %.2fx",
                  this.config.symbols.size(),
                  var1.rtp() * 100.0,
                  var1.hitRate() * 100.0,
                  var1.tripleRate() * 100.0,
                  var1.rtp() / Math.max(1.0E-9, var1.hitRate())
               )
            );
         if (Math.abs(var2 - var1.rtp()) > 1.0E-9) {
            this.getLogger().severe(String.format("赔率自检不一致：解析式 %.10f vs 枚举 %.10f —— 判定逻辑有 bug，先别开放。", var1.rtp(), var2));
         }

         this.getLogger()
            .info(
               String.format(
                  "命运之轮 · 回收率 %.2f%% · 空转 %.0f%% · 有回报 %.0f%% · 赚到 %.0f%%（盘面倍率原样，除数 %d）",
                  WheelTable.rtp(this.config.wheelDivisor) * 100.0,
                  (1.0 - WheelTable.hitRate()) * 100.0,
                  WheelTable.hitRate() * 100.0,
                  WheelTable.profitRate(this.config.wheelDivisor) * 100.0,
                  this.config.wheelDivisor
               )
            );
         this.getLogger()
            .info(
               String.format(
                  "鸭子赛跑 · 回收率 %.2f%%（冠军 %d%% / 亚军 %d%%）",
                  (this.config.derbyChampion + this.config.derbySecond) / 4.0,
                  this.config.derbyChampion,
                  this.config.derbySecond
               )
            );
         this.getLogger().info("赌场机器就绪：" + this.machines.all().size() + " 台 · 注额档位 " + this.config.tiers + " · 默认 " + this.config.defaultBet);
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

            this.getLogger()
               .info("豪客榜 " + (this.config.rankEnabled ? "已开启（机器面板内，前 " + this.config.rankSize + " 名）" : "已关闭") + " · 有记录 " + var4 + " 台 / " + var5 + " 人");
         }

         if (this.points != null) {
            this.getLogger()
               .info(
                  "积分 "
                     + (this.config.pointsEnabled ? "已开启（消费 " + this.config.pointsPer + " 金币 = 1 积分）" : "已关闭")
                     + " · 已有 "
                     + this.points.size()
                     + " 人 / 共 "
                     + this.points.total()
                     + " 分 · 兑换商品 "
                     + (this.shop == null ? 0 : Math.min(this.shop.items().size(), 21))
                     + " 种);"
               );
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

         this.getLogger().info("载入的 jar：" + var1.getName() + " · " + var2.length + " B · sha256 " + var4 + "…（改过 jar 就必须重载插件，否则会出现找不到类）");
      } catch (Throwable var6) {
         this.getLogger().fine("读取自身 jar 指纹失败（不影响运行）：" + var6);
      }
   }

   public Set<UUID> runningPlayers() {
      HashSet var1 = new HashSet();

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
