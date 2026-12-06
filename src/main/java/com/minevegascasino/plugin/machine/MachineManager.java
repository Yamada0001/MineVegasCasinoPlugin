package com.minevegascasino.plugin.machine;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.games.blackjack.BlackjackLayout;
import com.minevegascasino.plugin.games.derby.RacePlan;
import com.minevegascasino.plugin.games.plinko.PlinkoPlan;
import com.minevegascasino.plugin.games.poker.PokerLayout;
import com.minevegascasino.plugin.games.wheel.WheelPlan;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.util.Anim;
import com.minevegascasino.plugin.util.Sched;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Display.Billboard;
import org.bukkit.entity.Display.Brightness;
import org.bukkit.entity.ItemDisplay.ItemDisplayTransform;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class MachineManager {
   public static final String TAG_PREFIX = "mvcasino:";
   private final MineVegasCasinoPlugin plugin;
   private final Map<String, Machine> machines = new ConcurrentHashMap<>();
   private final Map<UUID, Machine> byEntity = new ConcurrentHashMap<>();
   private final AtomicLong spawnedTotal = new AtomicLong();
   private final AtomicLong despawnedTotal = new AtomicLong();
   private final AtomicLong rebuildTotal = new AtomicLong();
   private final File file;
   private ArcadeModelCatalog arcadeModels;

   private synchronized ArcadeModelCatalog arcadeModels() {
      if (this.arcadeModels == null) {
         try (java.io.InputStream input = this.plugin.getResource("arcade-models.json")) {
            this.arcadeModels = ArcadeModelCatalog.read(input);
         } catch (Exception ex) {
            this.plugin.getLogger().log(Level.WARNING, "Arcade model catalog unavailable; using safe material fallback", ex);
            this.arcadeModels = ArcadeModelCatalog.empty();
         }
      }
      return this.arcadeModels;
   }

   /** Called only by a current region-owned round; callbacks never enter this repair path. */
   public void syncArcade(MachineRef ref, UUID roundId,
                          com.minevegascasino.plugin.games.arcade.core.ArcadeGame.Snapshot snapshot, boolean funding) {
      if (!ref.isCurrent(this) || !ref.machine().kind.arcade()) return;
      Machine machine = ref.machine();
      if (!this.ensure(machine) || !ref.isCurrent(this)) return;
      if (machine.parts.size() != 4 || machine.extras.size() != ArcadeModelCatalog.extraCount(machine.kind.key())) return;
      if (machine.arcadeRig == null || !machine.arcadeRig.usable()) {
         if (machine.arcadeRig != null) machine.arcadeRig.cancel();
         machine.arcadeRig = new ArcadeRig(this.plugin, this, machine, this.arcadeModels());
      }
      machine.arcadeRig.sync(roundId, snapshot, funding);
   }

   public void finishArcade(MachineRef ref, UUID roundId, boolean cancelled) {
      if (!ref.isCurrent(this)) return;
      ArcadeRig rig = ref.machine().arcadeRig;
      if (rig != null) rig.finish(roundId, cancelled);
   }
   private Sched.Handle spawnJob;
   private final AtomicLong spawnGen = new AtomicLong();
   private final Map<String, Long> rebuildLogAt = new ConcurrentHashMap<>();
   private final Map<String, Long> lastRebuildAt = new ConcurrentHashMap<>();
   static final int BJ_CARDS = 16;
   static final int BJ_PLAYER = 0;
   static final int BJ_DEALER = 8;
   static final int BJ_PER_SIDE = 8;
   static final int PK_CARDS = 13;
   static final int PK_SEAT = 0;
   static final int PK_DEALER = 6;
   static final int PK_BOARD = 8;
   static final double REACH_MARGIN = 1.6;
   static final int WHEEL_PLATE = 0;
   static final int WHEEL_PENNANT = 1;
   static final int WHEEL_BULBS = 2;
   static final int PLINKO_BALL = 0;
   static final int PLINKO_RIM = 1;
   static final int ROULETTE_ROTOR = 0;
   static final int ROULETTE_BALL = 1;
   static final int DERBY_DUCK = 0;
   static final int DERBY_GATE = 4;
   static final int DERBY_SIGN = 8;

   public long spawnedTotal() {
      return this.spawnedTotal.get();
   }

   public long despawnedTotal() {
      return this.despawnedTotal.get();
   }

   public long rebuildTotal() {
      return this.rebuildTotal.get();
   }

   public MachineManager(MineVegasCasinoPlugin var1) {
      this.plugin = var1;
      this.file = new File(var1.getDataFolder(), "machines.yml");
   }

   public void load() {
      this.spawnGen.incrementAndGet();
      Sched.cancel(this.spawnJob);
      this.spawnJob = null;
      for (Machine previous : new ArrayList<>(this.machines.values())) this.retire(previous);
      if (!this.file.isFile()) {
         this.plugin.getLogger().info(Lang.text("service.machines.missing-file"));
      } else {
         YamlConfiguration var1 = YamlConfiguration.loadConfiguration(this.file);
         ConfigurationSection var2 = var1.getConfigurationSection("machines");
         if (var2 != null) {
            for (String var4 : var2.getKeys(false)) {
               ConfigurationSection var5 = var2.getConfigurationSection(var4);
               if (var5 != null) {
                  String var6 = var5.getString("world");
                  if (var6 != null && !var6.isBlank()) {
                     Machine var7 = new Machine(
                        Machine.Kind.of(var5.getString("kind", "slot")),
                        var4,
                        var6,
                        var5.getInt("x"),
                        var5.getInt("y"),
                        var5.getInt("z"),
                        (float)var5.getDouble("yaw", 0.0)
                     );
                     var7.spins = var5.getLong("spins", 0L);
                     var7.moneyIn = var5.getDouble("money-in", 0.0);
                     var7.moneyOut = var5.getDouble("money-out", 0.0);
                     var7.wheelStop = var5.getInt("wheel-stop", 0);
                     try { var7.payoutFactor(var5.getDouble("payout-factor", 1.0)); }
                     catch (IllegalArgumentException invalidFactor) { this.plugin.getLogger().warning(Lang.text("admin.factor.load-invalid", var4)); }
                     this.machines.put(var4.toLowerCase(Locale.ROOT), var7);
                  } else {
                     this.plugin.getLogger().warning(Lang.text("service.machines.missing-world", var4));
                  }
               }
            }

            this.plugin.getLogger().info(Lang.text("service.machines.loaded", this.machines.size()));
         }
      }
   }

   public void save() {
      YamlConfiguration var1 = new YamlConfiguration();

      for (Machine var3 : this.machines.values()) {
         String var4 = "machines." + var3.name + ".";
         var1.set(var4 + "kind", var3.kind.key());
         var1.set(var4 + "world", var3.worldName);
         var1.set(var4 + "x", var3.bx);
         var1.set(var4 + "y", var3.by);
         var1.set(var4 + "z", var3.bz);
         var1.set(var4 + "yaw", var3.yaw);
         var1.set(var4 + "wheel-stop", var3.wheelStop);
         var1.set(var4 + "payout-factor", var3.payoutFactor());
         var1.set(var4 + "spins", var3.spins);
         var1.set(var4 + "money-in", var3.moneyIn);
         var1.set(var4 + "money-out", var3.moneyOut);
      }

      try {
         if (!this.plugin.getDataFolder().isDirectory() && !this.plugin.getDataFolder().mkdirs()) {
            this.plugin.getLogger().warning(Lang.text("service.machines.data-dir-failed", this.plugin.getDataFolder()));
            return;
         }

         var1.save(this.file);
      } catch (IOException var5) {
         this.plugin.getLogger().warning(Lang.text("service.machines.save-failed", var5.getMessage()));
      }
   }

   public Collection<Machine> all() {
      return this.machines.values();
   }

   public Machine get(String var1) {
      return var1 == null ? null : this.machines.get(var1.toLowerCase(Locale.ROOT));
   }

   public boolean isCurrent(Machine machine) {
      return machine != null && !machine.retired() && this.get(machine.name) == machine;
   }

   public Machine machineOf(Entity var1) {
      Machine machine = var1 == null ? null : this.byEntity.get(var1.getUniqueId());
      return this.isCurrent(machine) ? machine : null;
   }

   /** Call on the loaded entity's owner; no name-based delayed removal. */
   public void removeOrphan(Entity entity) {
      if (!this.isOurEntity(entity)) return;
      Machine machine = this.machineOf(entity);
      if (machine != null && entity.getScoreboardTags().contains(machine.instanceTag())) return;
      UUID id = entity.getUniqueId();
      Sched.player(this.plugin, entity, () -> {
         Machine current = this.machineOf(entity);
         if (current == null || !entity.getScoreboardTags().contains(current.instanceTag())) {
            this.byEntity.remove(id);
            entity.remove();
            this.despawnedTotal.incrementAndGet();
         }
      });
   }

   public boolean isOurEntity(Entity var1) {
      if (var1 == null) {
         return false;
      }

      if (!(var1 instanceof Display) && !(var1 instanceof Interaction)) {
         return false;
      }

      if (this.byEntity.containsKey(var1.getUniqueId())) {
         return true;
      }

      for (String var3 : var1.getScoreboardTags()) {
         if (var3.startsWith("mvcasino:")) {
            return true;
         }
      }

      return false;
   }

   public Machine create(Machine.Kind var1, String var2, Location var3, float var4) {
      String var5 = var2.toLowerCase(Locale.ROOT);
      Machine var6 = this.at(var3);
      if (var6 != null) {
         return null;
      }

      Machine var7 = new Machine(var1, var2, var3.getWorld().getName(), var3.getBlockX(), var3.getBlockY(), var3.getBlockZ(), var4);
      if (this.machines.putIfAbsent(var5, var7) != null) return null;

      try {
         this.spawnAt(var7);
      } catch (Throwable var9) {
         this.plugin.getLogger().log(Level.SEVERE, Lang.text("service.machines.create-failed", var2), var9);
         var7.retire();
         this.machines.remove(var5, var7);
         this.despawn(var7);
         this.save();
         return null;
      }

      this.save();
      return var7;
   }

   public Machine at(Location var1) {
      if (var1 != null && var1.getWorld() != null) {
         for (Machine var3 : this.machines.values()) {
            if (var3.bx == var1.getBlockX() && var3.by == var1.getBlockY() && var3.bz == var1.getBlockZ() && var3.worldName.equals(var1.getWorld().getName())) {
               return var3;
            }
         }

         return null;
      } else {
         return null;
      }
   }

   public Machine create(String var1, Location var2, float var3) {
      return this.create(Machine.Kind.SLOT, var1, var2, var3);
   }

   public boolean remove(String var1) {
      Machine var2 = this.get(var1);
      if (var2 == null) {
         return false;
      }

      if (!this.retire(var2)) return false;
      this.save();
      return true;
   }

   /** Rename re-publishes the machine under a new key, refreshing its tag and label entities. */
   public boolean rename(String oldName, String newName) {
      Machine machine = this.get(oldName);
      if (machine == null || this.get(newName) != null) return false;
      String key = newName.toLowerCase(Locale.ROOT);
      if (key.isBlank() || this.machines.containsKey(key)) return false;
      if (!machine.withLifecycleLock(() -> this.isCurrent(machine) && this.machines.remove(oldName.toLowerCase(Locale.ROOT), machine))) {
         return false;
      }
      synchronized (machine) {
         this.machines.put(key, machine);
      }
      // The stored name drives entity tags, the yml section key and GUI titles.
      machine.name = newName;
      machine.renewToken();
      this.plugin.invalidateMachineViews(machine);
      World world = Bukkit.getWorld(machine.worldName);
      if (world != null) {
         Runnable refresh = () -> {
            this.despawn(machine);
            this.spawn(machine, world);
            this.setLabel(machine, this.plugin.cfg().labelFor(machine.kind));
         };
         Location at = machine.at();
         if (Sched.folia() && at != null && !Bukkit.isOwnedByCurrentRegion(at)) Sched.runAt(this.plugin, at, refresh);
         else refresh.run();
      }
      this.save();
      return true;
   }

   private boolean retire(Machine machine) {
      // Retire and unpublish before abort/GUI callbacks can attempt to ensure it.
      synchronized (machine) {
         if (!this.isCurrent(machine) || !machine.retire()) return false;
         this.machines.remove(machine.name.toLowerCase(Locale.ROOT), machine);
      }
      this.plugin.invalidateMachineViews(machine);
      this.plugin.abortMachine(machine);
      Runnable cleanup = () -> {
         this.despawn(machine);
         World world = Bukkit.getWorld(machine.worldName);
         if (world != null) {
            for (int[] chunk : occupiedChunks(machine)) {
               Location at = new Location(world, (chunk[0] << 4) + 8, machine.by, (chunk[1] << 4) + 8);
               Sched.runAt(this.plugin, at, () -> {
                  if (!this.anyOtherMachineAt(machine, world, chunk[0], chunk[1]))
                     world.removePluginChunkTicket(chunk[0], chunk[1], this.plugin);
               });
            }
         }
      };
      if (Sched.folia() && machine.at() != null) Sched.runAt(this.plugin, machine.at(), cleanup);
      else cleanup.run();
      return true;
   }

   public void spawnAll() {
      if (this.spawnJob != null) {
         Sched.cancel(this.spawnJob);
         this.spawnJob = null;
      }

      List<MachineRef> var1 = this.machines.values().stream().map(MachineRef::capture).toList();
      if (!var1.isEmpty()) {
         long var2 = this.spawnGen.incrementAndGet();
         Sched.run(this.plugin, () -> {
            if (var2 == this.spawnGen.get()) {
               this.spawnPending(var1, var2);
            }
         });
      }
   }

   private void spawnPending(final List<MachineRef> var1, final long generation) {
      if (generation != this.spawnGen.get()) return;
      this.restartKeepLoaded();
      if (var1.size() > 4) {
         int var4 = (var1.size() + 1) / 2;
         this.plugin.getLogger().info(Lang.text("service.machines.spawn-batches", var4, var1.size()));
         this.spawnJob = Sched.timerGlobal(this.plugin, new Runnable() {
            private int next;

            @Override
            public void run() {
               if (generation != MachineManager.this.spawnGen.get()) return;
               for (int var1x = 0; this.next < var1.size() && var1x < 2; var1x++) {
                  MachineManager.this.spawnAt(var1.get(this.next++));
               }

               if (this.next >= var1.size()) {
                  MachineManager.this.plugin.getLogger().info(Lang.text("service.machines.spawn-complete", var1.size(), MachineManager.this.entityCount()));
                  Sched.cancel(MachineManager.this.spawnJob);
                  MachineManager.this.spawnJob = null;
               }
            }
         }, 1L, 1L);
      } else {
         for (MachineRef var3 : var1) {
            this.spawnAt(var3);
         }
      }
   }

   private void spawnAt(Machine machine) { this.spawnAt(MachineRef.capture(machine)); }

   private void spawnAt(MachineRef ref) {
      if (!ref.isCurrent(this)) return;
      Machine var1 = ref.machine();
      if (!Sched.folia()) {
         this.ensureOrWarn(var1);
      } else {
         Location var2 = var1.at();
         if (var2 == null) {
            this.ensureOrWarn(var1);
         } else {
            Sched.runAt(this.plugin, var2, () -> { if (ref.isCurrent(this)) this.ensureOrWarn(var1); });
         }
      }
   }

   private void ensureOrWarn(Machine var1) {
      if (!this.isCurrent(var1)) return;
      World var2 = Bukkit.getWorld(var1.worldName);
      if (var2 == null) {
         this.plugin.getLogger().warning(Lang.text("service.machines.unloaded-world", var1.name, var1.worldName));
      } else {
         for (int[] var4 : occupiedChunks(var1)) {
            if (!var2.isChunkLoaded(var4[0], var4[1])) {
               Location chunkAt = new Location(var2, (var4[0] << 4) + 8, var1.by, (var4[1] << 4) + 8);
               if (Sched.folia() && !Bukkit.isOwnedByCurrentRegion(chunkAt)) {
                  MachineRef ref = MachineRef.capture(var1);
                  Sched.runAt(this.plugin, chunkAt, () -> {
                     if (ref.isCurrent(this)) { var2.getChunkAt(var4[0], var4[1]); this.spawnAt(ref); }
                  });
               } else var2.getChunkAt(var4[0], var4[1]);
            }
         }

         if (!this.ensure(var1)) {
            this.plugin.getLogger().warning(Lang.text("service.machines.unloaded-world", var1.name, var1.worldName));
         }
      }
   }

   public int entityCount() {
      int var1 = 0;

      for (Machine var3 : this.machines.values()) {
         var1 += expectedEntities(var3);
      }

      return var1;
   }

   public static int chunkSpan(Machine var0) {
      return occupiedChunks(var0).size();
   }

   public static List<int[]> occupiedChunks(Machine var0) {
      int var1 = var0.kind.columns();
      int var2 = var0.kind.rows();
      int var3 = 0;
      int var4 = 0;
      int var5 = 0;
      int var6 = 0;
      switch (Rig.turns(var0.yaw)) {
         case 0:
            var4 = var1 - 1;
            var6 = var2 - 1;
            break;
         case 1:
            var3 = -(var2 - 1);
            var6 = var1 - 1;
            break;
         case 2:
            var3 = -(var1 - 1);
            var5 = -(var2 - 1);
            break;
         default:
            var4 = var2 - 1;
            var5 = -(var1 - 1);
      }

      int var7 = var0.bx + var3 >> 4;
      int var8 = var0.bx + var4 >> 4;
      int var9 = var0.bz + var5 >> 4;
      int var10 = var0.bz + var6 >> 4;
      ArrayList<int[]> var11 = new ArrayList<>(4);

      for (int var12 = var7; var12 <= var8; var12++) {
         for (int var13 = var9; var13 <= var10; var13++) {
            var11.add(new int[]{var12, var13});
         }
      }

      return var11;
   }

   public void keepLoaded(Machine machine, boolean load) {
      if (!this.isCurrent(machine)) return;
      MachineRef ref = MachineRef.capture(machine);
      World world = Bukkit.getWorld(machine.worldName);
      if (world == null) return;
      for (int[] chunk : occupiedChunks(machine)) {
         Location at = new Location(world, (chunk[0] << 4) + 8, machine.by, (chunk[1] << 4) + 8);
         Runnable update = () -> {
            if (!ref.isCurrent(this)) return;
            if (load && this.plugin.cfg().renderKeepLoaded) world.addPluginChunkTicket(chunk[0], chunk[1], this.plugin);
            else if (!this.anyOtherMachineAt(machine, world, chunk[0], chunk[1])) world.removePluginChunkTicket(chunk[0], chunk[1], this.plugin);
         };
         if (Sched.folia() && !Bukkit.isOwnedByCurrentRegion(at)) Sched.runAt(this.plugin, at, update);
         else update.run();
      }
   }

   private boolean anyOtherMachineAt(Machine var1, World var2, int var3, int var4) {
      for (Machine var6 : this.machines.values()) {
         if (var6 != var1 && var2.getName().equals(var6.worldName)) {
            for (int[] var8 : occupiedChunks(var6)) {
               if (var8[0] == var3 && var8[1] == var4) {
                  return true;
               }
            }
         }
      }

      return false;
   }

   public void restartKeepLoaded() {
      for (Machine machine : this.machines.values()) {
         this.keepLoaded(machine, this.plugin.cfg().renderKeepLoaded);
         MachineRef ref = MachineRef.capture(machine);
         World world = Bukkit.getWorld(machine.worldName);
         if (world == null) continue;
         for (int[] chunk : occupiedChunks(machine)) {
            Location at = new Location(world, (chunk[0] << 4) + 8, machine.by, (chunk[1] << 4) + 8);
            Runnable update = () -> {
               if (ref.isCurrent(this) && forceLoaded(world, chunk[0], chunk[1])) {
                  world.setChunkForceLoaded(chunk[0], chunk[1], false);
                  this.plugin.getLogger().info(Lang.text("service.machines.cleared-chunk-flag", chunk[0], chunk[1]));
               }
            };
            if (Sched.folia() && !Bukkit.isOwnedByCurrentRegion(at)) Sched.runAt(this.plugin, at, update);
            else update.run();
         }
      }
   }

   private static boolean forceLoaded(World var0, int var1, int var2) {
      try {
         return var0.isChunkForceLoaded(var1, var2);
      } catch (Throwable var4) {
         return false;
      }
   }

   public static int expectedEntities(Machine var0) {
      int var1 = var0.kind.partCount() + 2;

      return var1 + switch (var0.kind) {
         case SLOT -> 5;
         case WHEEL -> 3;
         case PLINKO, ROULETTE -> 2;
         case DERBY -> 9;
         case BLACKJACK -> 16;
         case POKER -> 13;
         case SICBO, MINES, SCRATCH, PRESSDICE, MEMORY, VOYAGE -> ArcadeModelCatalog.extraCount(var0.kind.key());
      };
   }

   private List<UUID> registeredIds(Machine var1) {
      ArrayList<UUID> var2 = new ArrayList<>(32);
      var2.add(var1.labelId);
      var2.add(var1.hitId);
      var2.add(var1.leverId);
      var2.add(var1.lightsId);
      var2.addAll(var1.parts);
      var2.addAll(var1.extras);

      var2.addAll(Arrays.asList(var1.reelIds));

      return var2;
   }

   private List<Entity> nearbyTagged(Machine var1, World var2) {
      double var3 = Math.max(var1.kind.columns(), var1.kind.rows()) / 2.0 + 2.0;
      Location var5 = new Location(var2, var1.bx + 0.5, var1.by + 2.0, var1.bz + 0.5);
      ArrayList<Entity> var6 = new ArrayList<>(8);

      for (Entity var8 : var2.getNearbyEntities(var5, var3, 4.5, var3)) {
         if ((var8 instanceof Display || var8 instanceof Interaction) && var8.getScoreboardTags().contains(var1.tag())) {
            var6.add(var8);
         }
      }

      return var6;
   }

   public int purgeStrays(Machine var1, World var2) {
      if (!this.isCurrent(var1)) return 0;
      HashSet<UUID> var3 = new HashSet<>(this.registeredIds(var1));
      String var4 = var1.tag();
      if (Sched.folia()) {
         // Entity-load events remove unregistered parts on each entity's scheduler.
         return 0;
      }

      int var5 = 0;

      for (Display var7 : var2.getEntitiesByClass(Display.class)) {
         if (!var3.contains(var7.getUniqueId()) && var7.getScoreboardTags().contains(var4)) {
            this.removeCapturedStray(var1, var7);
            var5++;
         }
      }

      for (Interaction var9 : var2.getEntitiesByClass(Interaction.class)) {
         if (!var3.contains(var9.getUniqueId()) && var9.getScoreboardTags().contains(var4)) {
            this.removeCapturedStray(var1, var9);
            var5++;
         }
      }

      return var5;
   }

   private void removeCapturedStray(Machine machine, Entity entity) {
      UUID id = entity.getUniqueId();
      MachineRef ref = MachineRef.capture(machine);
      Sched.player(this.plugin, entity, () -> {
         synchronized (machine) {
            if (ref.isCurrent(this) && !this.registeredIds(machine).contains(id)) {
               this.byEntity.remove(id, machine);
               entity.remove();
            }
         }
      });
   }

   private int purgeNearbyStrays(Machine var1, World var2, Set<UUID> var3, String var4) {
      double var5 = Math.max(var1.kind.columns(), var1.kind.rows()) / 2.0 + 2.0;
      Location var7 = new Location(var2, var1.bx + 0.5, var1.by + 2.0, var1.bz + 0.5);
      int var8 = 0;

      try {
         for (Entity var10 : var2.getNearbyEntities(var7, var5, 4.5, var5)) {
            if ((var10 instanceof Display || var10 instanceof Interaction) && !var3.contains(var10.getUniqueId()) && var10.getScoreboardTags().contains(var4)) {
               this.removeCapturedStray(var1, var10);
               var8++;
            }
         }
      } catch (RuntimeException var11) {
         this.plugin.getLogger().fine(Lang.text("service.machines.folia-cleanup-skipped", var1.name, var11));
      }

      return var8;
   }

   public void purgeEach(Consumer<Integer> var1) {
      ArrayList<Machine> var2 = new ArrayList<>(this.machines.values());
      if (!Sched.folia()) {
         int var11 = 0;

         for (Machine var13 : var2) {
            World var14 = Bukkit.getWorld(var13.worldName);
            if (var14 != null) {
               var11 += this.purgeStrays(var13, var14);
            }
         }

         var1.accept(var11);
      } else if (var2.isEmpty()) {
         var1.accept(0);
      } else {
         AtomicInteger var3 = new AtomicInteger();
         AtomicInteger var4 = new AtomicInteger(var2.size());
         AtomicBoolean var5 = new AtomicBoolean();
         Runnable var6 = () -> {
            if (var5.compareAndSet(false, true)) {
               var1.accept(var3.get());
            }
         };

         for (Machine var8 : var2) {
            Runnable var9 = () -> {
               try {
                  World var5x = Bukkit.getWorld(var8.worldName);
                  if (var5x != null) {
                     var3.addAndGet(this.purgeStrays(var8, var5x));
                  }
               } catch (Throwable var9x) {
                  this.plugin.getLogger().log(Level.FINE, Lang.text("service.machines.purge-failed", var8.name), var9x);
               } finally {
                  if (var4.decrementAndGet() == 0) {
                     var6.run();
                  }
               }
            };
            Location var10 = var8.at();
            if (var10 == null) {
               var9.run();
            } else {
               Sched.runAt(this.plugin, var10, var9);
            }
         }

         Sched.later(this.plugin, var6, 100L);
      }
   }

   public void audit(Consumer<List<MachineManager.Health>> var1) {
      ArrayList<Machine> var2 = new ArrayList<>(this.machines.values());
      if (Sched.folia()) {
         if (var2.isEmpty()) {
            var1.accept(new ArrayList<>());
         } else {
            MachineManager.Health[] var12 = new MachineManager.Health[var2.size()];
            AtomicInteger var13 = new AtomicInteger(var2.size());
            Runnable var6 = this.auditCompletion(var2, var12, var1);

            for (int var7 = 0; var7 < var2.size(); var7++) {
               int var8 = var7;
               Machine var9 = var2.get(var7);
               Runnable var10 = () -> {
                  try {
                     var12[var8] = this.probe(var9);
                  } catch (Throwable var10x) {
                     var12[var8] = null;
                     this.plugin.getLogger().log(Level.FINE, Lang.text("service.machines.audit-failed", var9.name), var10x);
                  } finally {
                     if (var13.decrementAndGet() == 0) {
                        var6.run();
                     }
                  }
               };
               Location var11 = var9.at();
               if (var11 == null) {
                  var10.run();
               } else {
                  Sched.runAt(this.plugin, var11, var10);
               }
            }

            Sched.later(this.plugin, var6, 40L);
         }
      } else {
         ArrayList<MachineManager.Health> var3 = new ArrayList<>(var2.size());

         for (Machine var5 : var2) {
            var3.add(this.probe(var5));
         }

         var1.accept(var3);
      }
   }

   private Runnable auditCompletion(List<Machine> machines, MachineManager.Health[] probes, Consumer<List<MachineManager.Health>> callback) {
      AtomicBoolean completed = new AtomicBoolean();
      return () -> {
         if (completed.compareAndSet(false, true)) {
            callback.accept(this.collectAuditResults(machines, probes));
         }
      };
   }

   private List<MachineManager.Health> collectAuditResults(List<Machine> machines, MachineManager.Health[] probes) {
      ArrayList<MachineManager.Health> results = new ArrayList<>(machines.size());
      for (int index = 0; index < probes.length; index++) {
         Machine machine = machines.get(index);
         results.add(probes[index] != null ? probes[index] : new MachineManager.Health(machine.name, expectedEntities(machine), -1));
      }
      return results;
   }

   private MachineManager.Health probe(Machine var1) {
      World var2 = Bukkit.getWorld(var1.worldName);
      int var3 = -1;
      if (var2 != null && this.chunksLoaded(var1, var2)) {
         try {
            var3 = this.nearbyTagged(var1, var2).size();
         } catch (RuntimeException var5) {
            this.plugin.getLogger().log(Level.FINE, Lang.text("service.machines.audit-failed", var1.name), var5);
         }
      }

      return new MachineManager.Health(var1.name, expectedEntities(var1), var3);
   }

   private boolean chunksLoaded(Machine var1, World var2) {
      for (int[] var4 : occupiedChunks(var1)) {
         if (!var2.isChunkLoaded(var4[0], var4[1])) {
            return false;
         }
      }

      return true;
   }

   public void ensureAll(Consumer<Integer> var1) {
      long var2 = this.rebuildTotal.get();
      ArrayList<Machine> var4 = new ArrayList<>(this.machines.values());
      if (Sched.folia()) {
         if (var4.isEmpty()) {
            var1.accept(0);
         } else {
            AtomicInteger var13 = new AtomicInteger(var4.size());
            AtomicBoolean var14 = new AtomicBoolean();
            Runnable var7 = () -> {
               if (var14.compareAndSet(false, true)) {
                  var1.accept((int)(this.rebuildTotal.get() - var2));
               }
            };

            for (Machine var9 : var4) {
               MachineRef ref = MachineRef.capture(var9);
               Runnable var10 = () -> {
                  try {
                     if (ref.isCurrent(this)) this.ensureOrWarn(var9);
                  } catch (Throwable var8) {
                     this.plugin.getLogger().log(Level.WARNING, Lang.text("service.machines.repair-failed", var9.name), var8);
                  } finally {
                     if (var13.decrementAndGet() == 0) {
                        var7.run();
                     }
                  }
               };
               Location var11 = var9.at();
               if (var11 == null) {
                  var10.run();
               } else {
                  Sched.runAt(this.plugin, var11, var10);
               }
            }

            Sched.later(this.plugin, var7, 100L);
         }
      } else {
         for (Machine var6 : var4) {
            try {
               this.ensure(var6);
            } catch (Throwable var12) {
               this.plugin.getLogger().log(Level.WARNING, Lang.text("service.machines.repair-failed", var6.name), var12);
            }
         }

         var1.accept((int)(this.rebuildTotal.get() - var2));
      }
   }

   public int purgeAll() {
      int var1 = 0;

      for (Machine var3 : this.machines.values()) {
         World var4 = Bukkit.getWorld(var3.worldName);
         if (var4 != null) {
            var1 += this.purgeStrays(var3, var4);
         }
      }

      return var1;
   }

   public int purgeOrphans() {
      if (Sched.folia()) {
         return 0;
      }

      HashSet<UUID> var1 = new HashSet<>(1024);

      for (Machine var3 : this.machines.values()) {
         for (UUID var5 : this.registeredIds(var3)) {
            if (var5 != null) {
               var1.add(var5);
            }
         }
      }

      int var7 = 0;

      for (World var9 : Bukkit.getWorlds()) {
         for (Display var6 : var9.getEntitiesByClass(Display.class)) {
            if (!var1.contains(var6.getUniqueId()) && this.isOurEntity(var6)) {
               this.byEntity.remove(var6.getUniqueId());
               var6.remove();
               var7++;
            }
         }

         for (Interaction var12 : var9.getEntitiesByClass(Interaction.class)) {
            if (!var1.contains(var12.getUniqueId()) && this.isOurEntity(var12)) {
               this.byEntity.remove(var12.getUniqueId());
               var12.remove();
               var7++;
            }
         }
      }

      if (var7 > 0) {
         this.despawnedTotal.addAndGet(var7);
      }

      return var7;
   }

   public Map<String, Integer> tagCounts() {
      TreeMap<String, Integer> counts = new TreeMap<>();
      if (Sched.folia()) {
         for (Machine machine : this.machines.values()) {
            World world = Bukkit.getWorld(machine.worldName);
            if (world != null && this.chunksLoaded(machine, world)) {
               try {
                  counts.put(machine.name, this.nearbyTagged(machine, world).size());
               } catch (RuntimeException exception) {
                  this.plugin.getLogger().log(Level.FINE, Lang.text("service.machines.tag-count-failed", machine.name), exception);
               }
            }
         }
      } else {
         for (World world : Bukkit.getWorlds()) {
            for (Display display : world.getEntitiesByClass(Display.class)) {
               this.count(counts, display);
            }

            for (Interaction interaction : world.getEntitiesByClass(Interaction.class)) {
               this.count(counts, interaction);
            }
         }
      }

      return counts;
   }

   private void count(Map<String, Integer> var1, Entity var2) {
      for (String var4 : var2.getScoreboardTags()) {
         if (var4.startsWith("mvcasino:")) {
            var1.merge(var4.substring("mvcasino:".length()), 1, Integer::sum);
            return;
         }
      }
   }

   private void noteRebuild(Machine var1, int var2) {
      long var3 = System.currentTimeMillis();
      Long var5 = this.rebuildLogAt.get(var1.name);
      if (var5 == null || var3 - var5 >= 600000L) {
         this.rebuildLogAt.put(var1.name, var3);
         this.plugin.getLogger().info(Lang.text("service.machines.rebuild", var1.name, var2, this.missingDetail(var1)));
      }
   }

   private String missingDetail(Machine var1) {
      ArrayList<String> var2 = new ArrayList<>(6);
      if (var1.hitId != null && !this.alive(var1.hitId)) {
         var2.add(Lang.text("service.machines.parts.hitbox"));
      }

      if (var1.labelId != null && !this.alive(var1.labelId)) {
         var2.add(Lang.text("service.machines.parts.title"));
      }

      if (var1.leverId != null && !this.alive(var1.leverId)) {
         var2.add(Lang.text("service.machines.parts.lever"));
      }

      if (var1.lightsId != null && !this.alive(var1.lightsId)) {
         var2.add(Lang.text("service.machines.parts.lights"));
      }

      for (int var3 = 0; var3 < var1.reelIds.length; var3++) {
         if (var1.reelIds[var3] != null && !this.alive(var1.reelIds[var3])) {
            var2.add(Lang.text("service.machines.parts.reel", var3));
         }
      }

      int var7 = 0;

      for (UUID var5 : var1.parts) {
         if (!this.alive(var5)) {
            var7++;
         }
      }

      if (var7 > 0) {
         var2.add(Lang.text("service.machines.parts.body", var7, var1.parts.size()));
      }

      int var8 = 0;

      for (UUID var6 : var1.extras) {
         if (!this.alive(var6)) {
            var8++;
         }
      }

      if (var8 > 0) {
         var2.add(Lang.text("service.machines.parts.moving", var8, var1.extras.size()));
      }

      return var2.isEmpty() ? Lang.text("service.machines.parts.empty") : String.join(Lang.text("service.machines.parts.separator"), var2);
   }

   private int missingCount(Machine var1) {
      int var2 = 0;

      for (UUID var4 : this.registeredIds(var1)) {
         if (!this.alive(var4)) {
            var2++;
         }
      }

      return var2;
   }

   public boolean ensure(Machine var1) {
      if (!this.isCurrent(var1)) return false;
      if (Sched.folia()) {
         Location location = var1.at();
         if (location != null && !Bukkit.isOwnedByCurrentRegion(location)) {
            this.spawnAt(var1);
            return false;
         }
      }
      return var1.withLifecycleLock(() -> this.isCurrent(var1) && this.ensureCurrent(var1));
   }

   private boolean ensureCurrent(Machine var1) {
      World var2 = Bukkit.getWorld(var1.worldName);
      if (var2 == null) {
         return false;
      }

      for (int[] var4 : occupiedChunks(var1)) {
         if (!var2.isChunkLoaded(var4[0], var4[1])) {
            return true;
         }
      }

      if (var1.parts.isEmpty()) {
         boolean arcadeBusy = var1.kind.arcade() && var1.busy;
         this.despawn(var1);
         this.spawn(var1, var2);
         if (arcadeBusy) var1.busy = true;
         return true;
      }

      boolean completeArcade = !var1.kind.arcade() || (var1.parts.size() == 4
         && var1.extras.size() == ArcadeModelCatalog.extraCount(var1.kind.key()));
      if (completeArcade && this.allAlive(var1.parts) && this.allAlive(var1.extras) && this.alive(var1.labelId) && this.alive(var1.hitId)) {
         if (var1.kind != Machine.Kind.SLOT) {
            return true;
         }

         if (this.alive(var1.leverId) && this.alive(var1.lightsId) && this.alive(var1.reelIds[0]) && this.alive(var1.reelIds[1]) && this.alive(var1.reelIds[2])
            )
          {
            return true;
         }
      }

      long var6 = System.currentTimeMillis();
      Long var5 = this.lastRebuildAt.get(var1.name);
      if (var5 != null && var6 - var5 < 5000L) {
         return true;
      }

      this.lastRebuildAt.put(var1.name, var6);
      this.rebuildTotal.incrementAndGet();
      this.noteRebuild(var1, this.missingCount(var1));
      boolean arcadeBusy = var1.kind.arcade() && var1.busy;
      this.despawn(var1);
      this.spawn(var1, var2);
      if (arcadeBusy) var1.busy = true;
      return true;
   }

   public int ensureAtChunk(World var1, int var2, int var3) {
      if (this.machines.isEmpty()) {
         return 0;
      }

      int var4 = 0;

      for (Machine var6 : this.machines.values()) {
         if (this.nearChunk(var6, var1, var2, var3) && this.ensure(var6)) {
            var4++;
         }
      }

      return var4;
   }

   public boolean hasMachineAtChunk(World var1, int var2, int var3) {
      for (Machine var5 : this.machines.values()) {
         if (this.nearChunk(var5, var1, var2, var3)) {
            return true;
         }
      }

      return false;
   }

   private boolean nearChunk(Machine var1, World var2, int var3, int var4) {
      return var2.getName().equals(var1.worldName) && Math.abs((var1.bx >> 4) - var3) <= 1 && Math.abs((var1.bz >> 4) - var4) <= 1;
   }

   private boolean allAlive(Collection<UUID> var1) {
      if (var1.isEmpty()) {
         return true;
      }

      for (UUID var3 : var1) {
         if (!this.alive(var3)) {
            return false;
         }
      }

      return true;
   }

   private boolean alive(UUID var1) {
      if (var1 == null) {
         return false;
      }

      Entity var2 = Bukkit.getEntity(var1);
      return var2 != null && var2.isValid();
   }

   private void spawn(Machine var1, World var2) {
      if (!this.isCurrent(var1)) return;
      int var3 = this.purgeStrays(var1, var2);
      if (var3 > 0) {
         this.plugin.getLogger().warning(Lang.text("service.machines.nearby-entities-cleared", var1.name, var3));
      }

      try {
         switch (var1.kind) {
            case WHEEL:
               this.spawnWheel(var1, var2);
               break;
            case PLINKO:
               this.spawnPlinko(var1, var2);
               break;
            case ROULETTE:
               this.spawnRoulette(var1, var2);
               break;
            case DERBY:
               this.spawnDerby(var1, var2);
               break;
            case BLACKJACK:
               this.spawnBlackjack(var1, var2);
               break;
            case POKER:
               this.spawnPoker(var1, var2);
               break;
            case SICBO, MINES, SCRATCH, PRESSDICE, MEMORY, VOYAGE:
               this.spawnArcade(var1, var2);
               break;
            default:
               this.spawnSlot(var1, var2);
         }

         this.spawnSign(var1, var2);
         this.placeFootprint(var1, var2);
      } catch (Throwable var6) {
         this.plugin.getLogger().log(Level.SEVERE, Lang.text("service.machines.spawn-rolled-back", var1.name), var6);
         this.despawn(var1);
         int var5 = this.purgeStrays(var1, var2);
         if (var5 > 0) {
            this.plugin.getLogger().warning(Lang.text("service.machines.additional-entities-cleared", var5));
         }

         throw var6;
      }

      this.keepLoaded(var1, true);
   }

   private void spawnArcade(Machine machine, World world) {
      ArcadeModelCatalog catalog = this.arcadeModels();
      ArcadeModelCatalog.Game game = catalog.game(machine.kind.key());
      boolean models = ArcadeRig.settings(this.plugin).models() && game != null;
      org.bukkit.Material material = switch (machine.kind) {
         case SICBO -> org.bukkit.Material.RED_CONCRETE; case MINES -> org.bukkit.Material.GREEN_CONCRETE;
         case SCRATCH -> org.bukkit.Material.YELLOW_CONCRETE; case PRESSDICE -> org.bukkit.Material.BLUE_CONCRETE;
         case MEMORY -> org.bukkit.Material.PURPLE_CONCRETE; default -> org.bukkit.Material.CYAN_CONCRETE;
      };
      for (int index = 0; index < 4; index++) {
         Transformation transform = ArcadeRig.bodyTransform(machine.yaw, index);
         if (!models) transform = new Transformation(transform.getTranslation(), transform.getLeftRotation(),
            new Vector3f(0.98F, 0.5F, 0.98F), new Quaternionf());
         ItemDisplay display = this.item(machine, world, machine.base(world), models ? game.bodyIds().get(index) : null,
            transform, 4, 3, this.viewRange(), false);
         if (!models) display.setItemStack(new org.bukkit.inventory.ItemStack(material));
         machine.parts.add(display.getUniqueId());
      }
      ArcadeVisualFrame initial = ArcadeVisuals.project(catalog, machine.kind.key(), null, false);
      for (int index = 0; index < ArcadeModelCatalog.extraCount(machine.kind.key()); index++) {
         ArcadeVisualFrame.Pose pose = index < initial.slots().size() ? initial.slots().get(index)
            : new ArcadeVisualFrame.Pose(index, null, new ArcadeModelCatalog.Point(8, 12, 8), ArcadeVisuals.HIDDEN);
         ItemDisplay display = this.item(machine, world, machine.base(world), models ? pose.model() : null,
            ArcadeRig.poseTransform(machine.yaw, pose, models), 4, 3, this.viewRange(), false);
         machine.extras.add(display.getUniqueId());
      }
      machine.arcadeRig = new ArcadeRig(this.plugin, this, machine, catalog);
      machine.arcadeRig.initialize();
   }

   private float viewRange() {
      float var1 = this.plugin.cfg().renderViewRange;
      return var1 <= 0.0F ? 1.0F : var1;
   }

   private ItemDisplay item(Machine var1, World var2, Location var3, String var4, Transformation var5, float var6, float var7, float var8, boolean var9) {
      String var10 = var1.tag();
      ItemDisplay var11 = var2.spawn(var3, ItemDisplay.class, var7x -> {
         var7x.setItemStack(var4 == null ? new org.bukkit.inventory.ItemStack(org.bukkit.Material.PAPER) : Rig.model(var4));
         var7x.setItemDisplayTransform(ItemDisplayTransform.NONE);
         var7x.setBillboard(Billboard.FIXED);
         var7x.setTransformation(var5);
         var7x.setDisplayWidth(var6);
         var7x.setDisplayHeight(var7);
         var7x.setViewRange(var8);
         if (var9) {
            var7x.setBrightness(new Brightness(15, 15));
         }

         var7x.setPersistent(false);
         var7x.setInvulnerable(true);
         var7x.setGravity(false);
         var7x.addScoreboardTag(var10);
         var7x.addScoreboardTag(var1.instanceTag());
      });
      this.byEntity.put(var11.getUniqueId(), var1);
      this.spawnedTotal.incrementAndGet();
      return var11;
   }

   private void spawnSlot(Machine var1, World var2) {
      int var3 = Rig.turns(var1.yaw);
      Location var4 = var1.base(var2);

      for (int var5 = 0; var5 < 3; var5++) {
         ItemDisplay var7 = this.item(
            var1,
            var2,
            var4,
            Rig.bodyKey(var5),
            Rig.part(var3, Rig.point(8.0, 8 + 16 * var5, 8.0), new Quaternionf(), 1.0F),
            2.4F,
            3.6F,
            this.viewRange(),
            true
         );
         var1.parts.add(var7.getUniqueId());
      }

      for (int var10 = 0; var10 < 3; var10++) {
         int var14 = Math.max(var1.reelFace[var10], 0);
         int var8 = Math.max(var1.reelLevel[var10], 0);
         ItemDisplay var9 = this.item(
            var1,
            var2,
            var4,
            Rig.drumKey(var10, var8, var14),
            Rig.part(var3, Rig.point(Rig.drumCentreX(var10), 25.75, 4.497182503956605), new Quaternionf(), 1.0F),
            0.8F,
            0.8F,
            this.viewRange(),
            true
         );
         var1.reelIds[var10] = var9.getUniqueId();
         var1.reelFace[var10] = var14;
         var1.reelLevel[var10] = var8;
      }

      ItemDisplay var11 = this.item(
         var1,
         var2,
         var4,
         Rig.leverKey(),
         Rig.part(var3, Rig.point(Rig.LEVER_PIVOT[0], Rig.LEVER_PIVOT[1], Rig.LEVER_PIVOT[2]), new Quaternionf().rotationX((float)Math.toRadians(0.0)), 1.0F),
         0.8F,
         0.8F,
         this.viewRange(),
         false
      );
      var1.leverId = var11.getUniqueId();
      int var13 = Math.max(var1.lightsLevel, 0);
      ItemDisplay var15 = this.item(
         var1,
         var2,
         var4,
         Rig.lightsKey(var13),
         Rig.part(var3, Rig.point(Rig.LIGHTS_PIVOT[0], Rig.LIGHTS_PIVOT[1], Rig.LIGHTS_PIVOT[2])),
         1.6F,
         0.6F,
         this.viewRange(),
         true
      );
      var1.lightsId = var15.getUniqueId();
      var1.lightsLevel = var13;
   }

   private void spawnWheel(Machine var1, World var2) {
      int var3 = Rig.turns(var1.yaw);
      Location var4 = var1.base(var2);

      for (int var5 = 0; var5 < 9; var5++) {
         Vector3f var6 = Rig.wheelCell(var5);
         ItemDisplay var7 = this.item(
            var1,
            var2,
            var4,
            Rig.wheelBodyKey(var5),
            Rig.part(var3, Rig.point(8.0F + 16.0F * var6.x, 8.0F + 16.0F * var6.y, 8.0F + 16.0F * var6.z), new Quaternionf(), 1.0F),
            3.8F,
            3.8F,
            this.viewRange(),
            true
         );
         var1.parts.add(var7.getUniqueId());
      }

      int var11 = Math.max(0, var1.wheelFace);
      double var12 = Double.isNaN(var1.wheelTurn) ? WheelPlan.restTurn(var1.wheelStop) : var1.wheelTurn;
      ItemDisplay var8 = this.item(var1, var2, var4, Rig.wheelFaceKey(var11), plateTransform(var3, var12), 3.6F, 3.6F, this.viewRange(), true);
      var1.extras.add(var8.getUniqueId());
      var1.wheelFace = var11;
      var1.wheelTurn = var12;
      ItemDisplay var9 = this.item(var1, var2, var4, Rig.wheelPennantKey(), pennantTransform(var3, 0.0), 1.6F, 1.6F, this.viewRange(), false);
      var1.extras.add(var9.getUniqueId());
      ItemDisplay var10 = this.item(var1, var2, var4, Rig.wheelBulbsKey(4), Rig.part(var3, Rig.point(8.0, 8.0, 8.0)), 3.6F, 3.6F, this.viewRange(), true);
      var1.extras.add(var10.getUniqueId());
   }

   static Transformation plateTransform(int var0, double var1) {
      return Rig.part(var0, Rig.point(8.0, 11.0, 8.0), new Quaternionf().rotationZ((float)Math.toRadians(-var1 * 22.5)), 1.0F);
   }

   static Transformation pennantTransform(int var0, double var1) {
      return Rig.part(var0, Rig.point(8.0, 30.0, 0.0), new Quaternionf().rotationZ((float)Math.toRadians(var1)), 1.0F);
   }

   private void spawnRoulette(Machine var1, World var2) {
      int var3 = Rig.turns(var1.yaw);
      Location var4 = var1.base(var2);

      for (int var5 = 0; var5 < 4; var5++) {
         Vector3f var6 = Rig.rouletteCell(var5);
         ItemDisplay var7 = this.item(
            var1,
            var2,
            var4,
            Rig.rouletteBodyKey(var5),
            Rig.part(var3, Rig.point(8.0F + 16.0F * var6.x, 8.0, 8.0F + 16.0F * var6.z), new Quaternionf(), 1.0F),
            2.4F,
            1.8F,
            this.viewRange(),
            true
         );
         var1.parts.add(var7.getUniqueId());
      }

      ItemDisplay var8 = this.item(var1, var2, var4, Rig.rouletteRotorKey(), rotorTransform(var3, var1.rotorAngle), 2.4F, 2.0F, this.viewRange(), true);
      var1.extras.add(var8.getUniqueId());
      ItemDisplay var9 = this.item(
         var1, var2, var4, Rig.rouletteBallKey(), rouletteBallTransform(var3, 16.0, 12.85, 16.0, -Math.PI / 2), 0.8F, 0.8F, this.viewRange(), true
      );
      var1.extras.add(var9.getUniqueId());
   }

   private void spawnBlackjack(Machine var1, World var2) {
      int var3 = Rig.turns(var1.yaw);
      Location var4 = var1.base(var2);

      for (int var5 = 0; var5 < 8; var5++) {
         Vector3f var6 = Rig.blackjackCell(var5);
         ItemDisplay var7 = this.item(
            var1,
            var2,
            var4,
            Rig.blackjackBodyKey(var5),
            Rig.part(var3, Rig.point(8.0F + 16.0F * var6.x, 8.0, 8.0F + 16.0F * var6.z), new Quaternionf(), 1.0F),
            5.0F,
            2.2F,
            this.viewRange(),
            true
         );
         var1.parts.add(var7.getUniqueId());
      }

      double[] var8 = BlackjackLayout.shoe();

      for (int var9 = 0; var9 < 16; var9++) {
         ItemDisplay var10 = this.item(
            var1, var2, var4, Rig.blackjackCardKey(-1), Rig.card(var3, Rig.bjPoint(var8[0], var8[1], var8[2]), 1.0E-4F), 0.6F, 0.7F, this.viewRange(), true
         );
         var1.extras.add(var10.getUniqueId());
         var1.bjCard[var9] = -1;
      }
   }

   public void setBlackjackCard(Machine var1, int var2, int var3, double var4, double var6, double var8, float var10) {
      if (!this.isCurrent(var1)) return;
      if (var2 >= 0 && var2 < var1.bjCard.length) {
         ItemDisplay var11 = this.extra(var1, var2);
         if (var11 != null) {
            int var12 = var3 < 0 ? -1 : Math.floorMod(var3, 52);
            if (var1.bjCard[var2] != var12) {
               var11.setItemStack(Rig.model(Rig.blackjackCardKey(var12)));
               var1.bjCard[var2] = var12;
            }

            var11.setInterpolationDelay(0);
            var11.setInterpolationDuration(1);
            var11.setTransformation(Rig.card(Rig.turns(var1.yaw), Rig.bjPoint(var4, var6, var8), var10));
         }
      }
   }

   public void clearBlackjack(Machine var1) {
      if (!this.isCurrent(var1)) return;
      double[] var2 = BlackjackLayout.shoe();

      for (int var3 = 0; var3 < var1.bjCard.length; var3++) {
         this.setBlackjackCard(var1, var3, -1, var2[0], var2[1], var2[2], 1.0E-4F);
      }
   }

   private void spawnPoker(Machine var1, World var2) {
      int var3 = Rig.turns(var1.yaw);
      Location var4 = var1.base(var2);

      for (int var5 = 0; var5 < 12; var5++) {
         Vector3f var6 = Rig.pokerCell(var5);
         ItemDisplay var7 = this.item(
            var1,
            var2,
            var4,
            Rig.pokerBodyKey(var5),
            Rig.part(var3, Rig.point(8.0F + 16.0F * var6.x, 8.0, 8.0F + 16.0F * var6.z), new Quaternionf(), 1.0F),
            5.0F,
            2.2F,
            this.viewRange(),
            true
         );
         var1.parts.add(var7.getUniqueId());
      }

      double[] var8 = PokerLayout.shoe();

      for (int var9 = 0; var9 < 13; var9++) {
         ItemDisplay var10 = this.item(
            var1,
            var2,
            var4,
            Rig.blackjackCardKey(-1),
            Rig.pokerCard(var3, Rig.pokerPoint(var8[0], var8[1], var8[2]), 1.0E-4F),
            0.6F,
            0.7F,
            this.viewRange(),
            true
         );
         var1.extras.add(var10.getUniqueId());
         var1.pkCard[var9] = -1;
      }
   }

   public void setPokerCard(Machine var1, int var2, int var3, double var4, double var6, double var8, float var10) {
      if (!this.isCurrent(var1)) return;
      if (var2 >= 0 && var2 < var1.pkCard.length) {
         ItemDisplay var11 = this.extra(var1, var2);
         if (var11 != null) {
            int var12 = var3 < 0 ? -1 : Math.floorMod(var3, 52);
            if (var1.pkCard[var2] != var12) {
               var11.setItemStack(Rig.model(Rig.blackjackCardKey(var12)));
               var1.pkCard[var2] = var12;
            }

            var11.setInterpolationDelay(0);
            var11.setInterpolationDuration(1);
            var11.setTransformation(Rig.pokerCard(Rig.turns(var1.yaw), Rig.pokerPoint(var4, var6, var8), var10));
         }
      }
   }

   public void clearPoker(Machine var1) {
      if (!this.isCurrent(var1)) return;
      double[] var2 = PokerLayout.shoe();

      for (int var3 = 0; var3 < var1.pkCard.length; var3++) {
         this.setPokerCard(var1, var3, -1, var2[0], var2[1], var2[2], 1.0E-4F);
      }
   }

   static Transformation rotorTransform(int var0, double var1) {
      return Rig.part(var0, Rig.point(16.0, 0.0, 16.0), new Quaternionf().rotationY((float)var1), 1.0F);
   }

   static Transformation rouletteBallTransform(int var0, double var1, double var3, double var5, double var7) {
      Quaternionf var9 = new Quaternionf().rotationXYZ((float)(3.0 * var7), 0.0F, (float)(2.0 * var7));
      return Rig.part(var0, Rig.point(var1, var3, var5), var9, 2.0F);
   }

   private void spawnPlinko(Machine var1, World var2) {
      int var3 = Rig.turns(var1.yaw);
      Location var4 = var1.base(var2);

      for (int var5 = 0; var5 < 9; var5++) {
         Vector3f var6 = Rig.plinkoCell(var5);
         ItemDisplay var7 = this.item(
            var1,
            var2,
            var4,
            Rig.plinkoBodyKey(var5),
            Rig.part(var3, Rig.point(8.0F + 16.0F * var6.x, 8.0F + 16.0F * var6.y, 8.0F + 16.0F * var6.z), new Quaternionf(), 1.0F),
            3.4F,
            3.4F,
            this.viewRange(),
            true
         );
         var1.parts.add(var7.getUniqueId());
      }

      ItemDisplay var8 = this.item(var1, var2, var4, Rig.plinkoBallKey(), ballTransform(var3, 24.0, 38.5, 0.0F), 0.8F, 0.8F, this.viewRange(), true);
      var1.extras.add(var8.getUniqueId());
      ItemDisplay var9 = this.item(var1, var2, var4, Rig.plinkoRimKey(false), rimTransform(var3, 4), 1.2F, 1.2F, this.viewRange(), true);
      var1.extras.add(var9.getUniqueId());
      var1.plinkoRim = -1;
   }

   static Transformation ballTransform(int var0, double var1, double var3, float var5) {
      float var6 = Math.max(0.0F, var5);
      return var6 <= 0.0F
         ? Rig.part(var0, Rig.plinkoPoint(24.0, 38.5, -40.0), new Quaternionf(), 1.0E-4F)
         : Rig.part(var0, Rig.plinkoPoint(var1, var3, 12.0), new Quaternionf(), 2.0F * var6);
   }

   static Transformation rimTransform(int var0, int var1) {
      return var1 < 0
         ? Rig.part(var0, Rig.plinkoPoint(24.0, 38.5, -40.0), new Quaternionf(), 1.0E-4F)
         : Rig.part(var0, Rig.plinkoPoint(PlinkoPlan.pocketX(var1), 13.0, 13.6), new Quaternionf(), 1.4F);
   }

   private void spawnDerby(Machine var1, World var2) {
      int var3 = Rig.turns(var1.yaw);
      Location var4 = var1.base(var2);

      for (int var5 = 0; var5 < 12; var5++) {
         Vector3f var6 = Rig.derbyCell(var5);
         ItemDisplay var7 = this.item(
            var1,
            var2,
            var4,
            Rig.derbyBodyKey(var5),
            Rig.part(var3, Rig.point(8.0F + 16.0F * var6.x, 8.0, 8.0F + 16.0F * var6.z), new Quaternionf(), 1.0F),
            4.8F,
            3.8F,
            this.viewRange(),
            false
         );
         var1.parts.add(var7.getUniqueId());
      }

      for (int var8 = 0; var8 < 4; var8++) {
         ItemDisplay var11 = this.item(var1, var2, var4, Rig.derbyDuckKey(var8), duckTransform(var3, var8, 56.5, 0.0, 0.0), 0.8F, 0.8F, this.viewRange(), false);
         var1.extras.add(var11.getUniqueId());
      }

      for (int var9 = 0; var9 < 4; var9++) {
         ItemDisplay var12 = this.item(var1, var2, var4, Rig.derbyGateKey(), gateTransform(var3, var9, 1.0), 1.0F, 0.5F, this.viewRange(), false);
         var1.extras.add(var12.getUniqueId());
      }

      ItemDisplay var10 = this.item(var1, var2, var4, Rig.derbySignKey(0), Rig.part(var3, Rig.dpoint(24.0, 8.0, 8.0)), 3.2F, 1.2F, this.viewRange(), true);
      var1.extras.add(var10.getUniqueId());
   }

   static Transformation duckTransform(int var0, int var1, double var2, double var4, double var6) {
      return Rig.part(var0, Rig.dpoint(RacePlan.LANE_X[var1], 13.0 + var6, var2), new Quaternionf().rotationX((float)var4), 1.0F);
   }

   static Transformation gateTransform(int var0, int var1, double var2) {
      return Rig.part(var0, Rig.dpoint(RacePlan.LANE_X[var1], 15.5 - 3.6 * var2, 51.5));
   }

   public Location hitCentre(Machine var1) {
      World var2 = Bukkit.getWorld(var1.worldName);
      return var2 == null ? null : this.centreAt(var1, var2, var1.hitOffsetY());
   }

   private Location centreAt(Machine var1, World var2, double var3) {
      Vector3f var5 = Rig.point(8.0F + 16.0F * var1.hitCentreX(), 0.0, 8.0F + 16.0F * var1.hitCentreZ());
      Vector3f var6 = Rig.facing(Rig.turns(var1.yaw)).transform(var5, new Vector3f());
      return var1.base(var2).add(var6.x, var3, var6.z);
   }

   static double gapToHitbox(double var0, double var2, double var4, double var6, double var8, double var10, float var12, float var13) {
      double var14 = var12 / 2.0;
      double var16 = var13 / 2.0;
      double var18 = Math.max(0.0, Math.abs(var0 - var6) - var14);
      double var20 = Math.max(0.0, Math.abs(var4 - var10) - var14);
      double var22 = Math.max(0.0, Math.abs(var2 - var8) - var16);
      return Math.sqrt(var18 * var18 + var22 * var22 + var20 * var20);
   }

   public boolean tooFarToUse(Player var1, Machine var2) {
      Location var3 = this.hitCentre(var2);
      return var3 != null
         && gapToHitbox(var1.getX(), var1.getEyeLocation().getY(), var1.getZ(), var3.getX(), var3.getY(), var3.getZ(), var2.hitWidth(), var2.hitHeight()) > 1.6;
   }

   private void spawnSign(Machine machine, World world) {
      MachineRef ref = MachineRef.capture(machine);
      double height = machine.kind == Machine.Kind.SLOT ? 3.35 : (machine.kind == Machine.Kind.WHEEL ? 2.9 : 2.3);
      Location labelAt = this.centreAt(machine, world, height);
      Runnable label = () -> {
         synchronized (machine) {
            if (!ref.isCurrent(this) || this.alive(machine.labelId)) return;
            TextDisplay display = world.spawn(labelAt, TextDisplay.class, part -> {
               part.text(LegacyComponentSerializer.legacyAmpersand().deserialize(this.plugin.cfg().labelFor(machine.kind)));
               part.setBillboard(Billboard.CENTER);
               part.setBrightness(new Brightness(15, 15));
               part.setSeeThrough(true);
               part.setShadowed(true);
               part.setPersistent(false);
               part.setInvulnerable(true);
               part.setGravity(false);
               part.setViewRange(this.viewRange());
               part.addScoreboardTag(machine.tag());
               part.addScoreboardTag(machine.instanceTag());
            });
            machine.labelId = display.getUniqueId();
            this.byEntity.put(machine.labelId, machine);
            this.spawnedTotal.incrementAndGet();
         }
      };
      if (Sched.folia() && !Bukkit.isOwnedByCurrentRegion(labelAt)) Sched.runAt(this.plugin, labelAt, label);
      else label.run();
      Location hitAt = this.hitCentre(machine);
      if (hitAt == null) return;
      if (machine.kind.arcade()) hitAt.subtract(0, machine.hitHeight() / 2.0, 0);
      Runnable hit = () -> {
         synchronized (machine) {
            if (!ref.isCurrent(this) || this.alive(machine.hitId)) return;
            Interaction interaction = world.spawn(hitAt, Interaction.class, part -> {
               part.setInteractionWidth(machine.hitWidth());
               part.setInteractionHeight(machine.hitHeight());
               part.setResponsive(true);
               part.setPersistent(false);
               part.setInvulnerable(true);
               part.setGravity(false);
               part.addScoreboardTag(machine.tag());
               part.addScoreboardTag(machine.instanceTag());
            });
            machine.hitId = interaction.getUniqueId();
            this.byEntity.put(machine.hitId, machine);
            this.spawnedTotal.incrementAndGet();
         }
      };
      if (Sched.folia() && !Bukkit.isOwnedByCurrentRegion(hitAt)) Sched.runAt(this.plugin, hitAt, hit);
      else hit.run();
   }

   public static String fmt(long var0) {
      if (var0 == Long.MIN_VALUE) {
         return "-9,223,372,036,854,775,808";
      }

      boolean var2 = var0 < 0L;
      long var3 = var2 ? -var0 : var0;
      char[] var5 = new char[25];
      int var6 = var5.length;
      int var7 = 0;

      do {
         if (var7 > 0 && var7 % 3 == 0) {
            var5[--var6] = ',';
         }

         var5[--var6] = (char)(48 + (int)(var3 % 10L));
         var3 /= 10L;
         var7++;
      } while (var3 > 0L);

      if (var2) {
         var5[--var6] = '-';
      }

      return new String(var5, var6, var5.length - var6);
   }

   public static String kindName(Machine.Kind var0) {
      return var0.displayName();
   }

   public void despawn(Machine var1) {
      if (var1.arcadeRig != null) { var1.arcadeRig.cancel(); var1.arcadeRig = null; }
      ArrayList<UUID> var2 = new ArrayList<>(24);
      var2.add(var1.labelId);
      var2.add(var1.hitId);
      var2.add(var1.leverId);
      var2.add(var1.lightsId);
      var2.addAll(var1.parts);
      var2.addAll(var1.extras);

      var2.addAll(Arrays.asList(var1.reelIds));

      for (UUID var9 : var2) {
         if (var9 != null) {
            this.byEntity.remove(var9, var1);
            Entity var10 = Bukkit.getEntity(var9);
            if (var10 != null && var10.isValid()) {
               Sched.player(this.plugin, var10, () -> {
                  if (var10.isValid()) {
                     var10.remove();
                     this.despawnedTotal.incrementAndGet();
                  }
               });
            }
         }
      }

      var1.labelId = null;
      var1.hitId = null;
      var1.leverId = null;
      var1.lightsId = null;
      var1.parts.clear();
      var1.extras.clear();

      for (int var8 = 0; var8 < 3; var8++) {
         var1.reelIds[var8] = null;
      }

      this.clearFootprint(var1);
      var1.busy = false;
   }

   /** Anchor blocks under the UI model keep players and projectiles from clipping through the visual. */
   private void placeFootprint(Machine machine, World world) {
      BlockData barrier = Material.BARRIER.createBlockData();
      for (int[] cell : footprint(machine)) {
         Block block = world.getBlockAt(machine.bx + cell[0], machine.by, machine.bz + cell[1]);
         if (block.getType() == Material.AIR || block.getType() == Material.CAVE_AIR
            || block.getType() == Material.VOID_AIR || block.isLiquid()) {
            block.setBlockData(barrier, false);
         }
      }
   }

   private void clearFootprint(Machine machine) {
      World world = Bukkit.getWorld(machine.worldName);
      if (world == null) return;
      for (int[] cell : footprint(machine)) {
         Block block = world.getBlockAt(machine.bx + cell[0], machine.by, machine.bz + cell[1]);
         if (block.getType() == Material.BARRIER) block.setType(Material.AIR, false);
      }
   }

   /** Blocks occupied by the visual model's base layer, in machine-relative grid cells. */
   public static List<int[]> footprint(Machine machine) {
      int columns = machine.kind.columns();
      int rows = machine.kind.rows();
      int baseX = machine.kind.anchorColumn();
      int baseZ = machine.kind.anchorRow();
      List<int[]> cells = new ArrayList<>(columns * rows);
      for (int x = 0; x < columns; x++) {
         for (int z = 0; z < rows; z++) {
            cells.add(new int[]{baseX + x, baseZ + z});
         }
      }
      return cells;
   }

   /** True when the block position belongs to a live machine's footprint (protects against griefing). */
   public Machine machineOwningBlock(World world, int x, int y, int z) {
      if (world == null) return null;
      for (Machine machine : this.machines.values()) {
         if (machine.worldName.equals(world.getName()) && machine.by == y) {
            int baseX = machine.kind.anchorColumn();
            int baseZ = machine.kind.anchorRow();
            int localX = x - machine.bx - baseX;
            int localZ = z - machine.bz - baseZ;
            if (localX >= 0 && localX < machine.kind.columns() && localZ >= 0 && localZ < machine.kind.rows()) {
               return machine;
            }
         }
      }
      return null;
   }

   public void despawnAll() {
      for (Machine var2 : this.machines.values()) {
         this.despawn(var2);
      }
   }

   public void shutdown() {
      this.spawnGen.incrementAndGet();
      for (Machine machine : this.machines.values()) machine.retire();
      if (this.spawnJob != null) {
         Sched.cancel(this.spawnJob);
         this.spawnJob = null;
      }

      try {
         this.despawnAll();
      } catch (RuntimeException var4) {
         this.plugin.getLogger().fine(Lang.text("service.machines.shutdown-cleanup-failed", var4));
      }

      this.byEntity.clear();
      int var1 = 0;

      try {
         var1 = this.purgeOrphans();
      } catch (RuntimeException var3) {
         this.plugin.getLogger().log(Level.FINE, Lang.text("service.machines.shutdown-orphans-purge-failed"), var3);
      }

      if (var1 > 0) {
         this.plugin.getLogger().info(Lang.text("service.machines.shutdown-orphans-cleared", var1));
      }
   }

   public int cleanStale() {
      if (Sched.folia()) {
         return 0;
      }

      int var1 = 0;

      for (World var3 : Bukkit.getWorlds()) {
         for (Display var5 : var3.getEntitiesByClass(Display.class)) {
            if (this.isOurEntity(var5)) {
               var5.remove();
               var1++;
            }
         }

         for (Interaction var7 : var3.getEntitiesByClass(Interaction.class)) {
            if (this.isOurEntity(var7)) {
               var7.remove();
               var1++;
            }
         }
      }

      this.byEntity.clear();
      return var1;
   }

   public void resetReels(Machine var1) {
      if (!this.isCurrent(var1)) return;
      for (int var2 = 0; var2 < 3; var2++) {
         var1.reelTurn[var2] = 0.0;
         var1.reelFace[var2] = -1;
         var1.reelLevel[var2] = -1;
         this.setDrum(var1, var2, 0, 0, 0.0, 0);
      }

      this.setLever(var1, 0.0, 0);
   }

   public ItemDisplay part(Machine var1, int var2) {
      if (!this.isCurrent(var1)) return null;
      if (var2 >= 0 && var2 < var1.parts.size()) {
         return Bukkit.getEntity(var1.parts.get(var2)) instanceof ItemDisplay var4 ? var4 : null;
      } else {
         return null;
      }
   }

   public ItemDisplay extra(Machine var1, int var2) {
      if (!this.isCurrent(var1)) return null;
      if (var2 >= 0 && var2 < var1.extras.size()) {
         return Bukkit.getEntity(var1.extras.get(var2)) instanceof ItemDisplay var4 ? var4 : null;
      } else {
         return null;
      }
   }

   public ItemDisplay drum(Machine var1, int var2) {
      if (!this.isCurrent(var1)) return null;
      if (var2 >= 0 && var2 <= 2 && var1.reelIds[var2] != null) {
         return Bukkit.getEntity(var1.reelIds[var2]) instanceof ItemDisplay var4 ? var4 : null;
      } else {
         return null;
      }
   }

   public void setDrum(Machine var1, int var2, int var3, int var4, double var5, int var7) {
      if (!this.isCurrent(var1)) return;
      ItemDisplay var8 = this.drum(var1, var2);
      if (var8 != null) {
         int var9 = Math.floorMod(var3, 8);
         if (var1.reelFace[var2] != var9 || var1.reelLevel[var2] != var4) {
            var8.setItemStack(Rig.model(Rig.drumKey(var2, var4, var9)));
            var1.reelFace[var2] = var9;
            var1.reelLevel[var2] = var4;
            var7 = 0;
         }

         int var10 = Rig.turns(var1.yaw);
         Quaternionf var11 = new Quaternionf().rotationX((float)Math.toRadians(var5));
         var8.setInterpolationDelay(0);
         var8.setInterpolationDuration(Math.max(0, var7));
         var8.setTransformation(Rig.part(var10, Rig.point(Rig.drumCentreX(var2), 25.75, 4.497182503956605), var11, 1.0F));
      }
   }

   public void setLever(Machine var1, double var2, int var4) {
      if (!this.isCurrent(var1)) return;
      if (var1.leverId != null) {
         if (Bukkit.getEntity(var1.leverId) instanceof ItemDisplay var6) {
            int var7 = Rig.turns(var1.yaw);
            Quaternionf var8 = new Quaternionf().rotationX((float)Math.toRadians(var2));
            var6.setInterpolationDelay(0);
            var6.setInterpolationDuration(Math.max(0, var4));
            var6.setTransformation(Rig.part(var7, Rig.point(Rig.LEVER_PIVOT[0], Rig.LEVER_PIVOT[1], Rig.LEVER_PIVOT[2]), var8, 1.0F));
         }
      }
   }

   public void setLights(Machine var1, int var2) {
      if (!this.isCurrent(var1)) return;
      if (var1.lightsId != null) {
         int var3 = Math.floorMod(var2, 3);
         if (var1.lightsLevel != var3) {
            if (Bukkit.getEntity(var1.lightsId) instanceof ItemDisplay var5) {
               var5.setItemStack(Rig.model(Rig.lightsKey(var3)));
               var1.lightsLevel = var3;
            }
         }
      }
   }

   public void setLabel(Machine var1, String var2) {
      if (!this.isCurrent(var1)) return;
      MachineRef ref = MachineRef.capture(var1);
      UUID id = var1.labelId;
      Entity label = id == null ? null : Bukkit.getEntity(id);
      if (label != null) Sched.player(this.plugin, label, () -> {
         if (ref.isCurrent(this) && id.equals(var1.labelId)) this.writeLabel(id, var2);
      });
   }

   private void writeLabel(UUID var1, String var2) {
      if (Bukkit.getEntity(var1) instanceof TextDisplay var4) {
         try {
            var4.text(LegacyComponentSerializer.legacyAmpersand().deserialize(var2));
         } catch (RuntimeException var6) {
            this.plugin.getLogger().log(Level.FINE, Lang.text("service.machines.label-update-failed", var1), var6);
         }
      }
   }

   public void setWheelPlate(Machine var1, double var2, int var4, int var5) {
      if (!this.isCurrent(var1)) return;
      ItemDisplay var6 = this.extra(var1, 0);
      if (var6 != null) {
         int var7 = Math.floorMod(var4, 3);
         if (var1.wheelFace != var7) {
            var6.setItemStack(Rig.model(Rig.wheelFaceKey(var7)));
            var1.wheelFace = var7;
            var5 = 0;
         }

         if (Anim.moved(var2, var1.wheelTurn, 1.0E-4) || var5 == 0) {
            var1.wheelTurn = var2;
            var6.setInterpolationDelay(0);
            var6.setInterpolationDuration(Math.max(0, var5));
            var6.setTransformation(plateTransform(Rig.turns(var1.yaw), var2));
         }
      }
   }

   public void setWheelBulbs(Machine var1, int var2) {
      if (!this.isCurrent(var1)) return;
      ItemDisplay var3 = this.extra(var1, 2);
      if (var3 != null) {
         var3.setItemStack(Rig.model(Rig.wheelBulbsKey(var2)));
      }
   }

   public void setPennant(Machine var1, double var2, int var4) {
      if (!this.isCurrent(var1)) return;
      ItemDisplay var5 = this.extra(var1, 1);
      if (var5 != null) {
         double var6 = Math.clamp(var2, -36.0, 36.0);
         var5.setInterpolationDelay(0);
         var5.setInterpolationDuration(Math.max(0, var4));
         var5.setTransformation(pennantTransform(Rig.turns(var1.yaw), var6));
      }
   }

   public void setDuck(Machine var1, int var2, double var3, double var5, double var7, int var9) {
      if (!this.isCurrent(var1)) return;
      ItemDisplay var10 = this.extra(var1, var2);
      if (var10 != null) {
         var10.setInterpolationDelay(0);
         var10.setInterpolationDuration(Math.max(0, var9));
         var10.setTransformation(duckTransform(Rig.turns(var1.yaw), var2, var3, var5, var7));
      }
   }

   public void setGate(Machine var1, int var2, double var3, int var5) {
      if (!this.isCurrent(var1)) return;
      ItemDisplay var6 = this.extra(var1, 4 + var2);
      if (var6 != null) {
         var6.setInterpolationDelay(0);
         var6.setInterpolationDuration(Math.max(0, var5));
         var6.setTransformation(gateTransform(Rig.turns(var1.yaw), var2, var3));
      }
   }

   public void setRotor(Machine var1, double var2) {
      if (!this.isCurrent(var1)) return;
      ItemDisplay var4 = this.extra(var1, 0);
      if (var4 != null) {
         var4.setInterpolationDelay(0);
         var4.setInterpolationDuration(1);
         var4.setTransformation(rotorTransform(Rig.turns(var1.yaw), var2));
      }
   }

   public void setRouletteBall(Machine var1, double var2, double var4, double var6, double var8) {
      if (!this.isCurrent(var1)) return;
      ItemDisplay var10 = this.extra(var1, 1);
      if (var10 != null) {
         var10.setInterpolationDelay(0);
         var10.setInterpolationDuration(1);
         var10.setTransformation(rouletteBallTransform(Rig.turns(var1.yaw), var2, var4, var6, var8));
      }
   }

   public void setPlinkoBall(Machine var1, double var2, double var4, float var6) {
      if (!this.isCurrent(var1)) return;
      ItemDisplay var7 = this.extra(var1, 0);
      if (var7 != null) {
         var7.setInterpolationDelay(0);
         var7.setInterpolationDuration(0);
         var7.setTransformation(ballTransform(Rig.turns(var1.yaw), var2, var4, var6));
      }
   }

   public void setPlinkoRim(Machine var1, int var2, boolean var3) {
      if (!this.isCurrent(var1)) return;
      ItemDisplay var4 = this.extra(var1, 1);
      if (var4 != null) {
         int var5 = var2 < 0 ? -1 : Math.floorMod(var2, 9);
         if (var5 != var1.plinkoRim) {
            var4.setItemStack(Rig.model(Rig.plinkoRimKey(var3 && var5 >= 0)));
            var1.plinkoRim = var5;
         } else if (var5 >= 0) {
            var4.setItemStack(Rig.model(Rig.plinkoRimKey(var3)));
         }

         var4.setTransformation(rimTransform(Rig.turns(var1.yaw), var5));
      }
   }

   public void setDerbySign(Machine var1, int var2) {
      if (!this.isCurrent(var1)) return;
      ItemDisplay var3 = this.extra(var1, 8);
      if (var3 != null) {
         var3.setItemStack(Rig.model(Rig.derbySignKey(var2)));
      }
   }

   public record Health(String name, int expected, int actual) {
      public int extra() {
         return this.actual < 0 ? 0 : Math.max(0, this.actual - this.expected);
      }
   }
}
