package com.minevegascasino.plugin.economy;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.util.Sched;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

public final class Points {
   public static final long MAX = 100000000L;
   private final MineVegasCasinoPlugin plugin;
   private final File file;
   private final Map<UUID, Long> points = new ConcurrentHashMap<>();
   private final Map<UUID, String> names = new ConcurrentHashMap<>();
   private final Map<UUID, Long> spent = new ConcurrentHashMap<>();
   private final Map<UUID, Long> redeemed = new ConcurrentHashMap<>();
   private boolean dirty;
   private Sched.Handle saveTask;
   private long saveGeneration;

   public Points(MineVegasCasinoPlugin var1) {
      this.plugin = var1;
      this.file = new File(var1.getDataFolder(), "points.yml");
   }

   public void load() {
      this.points.clear();
      this.names.clear();
      this.spent.clear();
      this.redeemed.clear();
      if (this.file.isFile()) {
         YamlConfiguration var1 = YamlConfiguration.loadConfiguration(this.file);
         ConfigurationSection section = var1.getConfigurationSection("points");
         if (section != null) {
            int var2 = 0;

            for (String var4 : section.getKeys(false)) {
               UUID var5;
               try {
                  var5 = UUID.fromString(var4);
               } catch (IllegalArgumentException var7) {
                  var2++;
                  continue;
               }

               Points.Entry var6 = parse(var1.getString("points." + var4));
               if (var6 == null) {
                  var2++;
               } else {
                  this.points.put(var5, var6.points);
                  this.spent.put(var5, var6.spent);
                  this.redeemed.put(var5, var6.redeemed);
                  if (!var6.name.isEmpty()) {
                     this.names.put(var5, var6.name);
                  }
               }
            }

            if (var2 > 0) {
               this.plugin.getLogger().warning(Lang.text("hardening.points.bad_records", var2));
            }
         }
      }
   }

   public synchronized void tick() {
      if (!this.dirty || this.saveTask != null) {
         return;
      }
      long generation = ++this.saveGeneration;
      try {
         this.saveTask = Sched.async(this.plugin, () -> this.saveScheduled(generation), 0L, 0L);
         if (this.saveTask == Sched.NONE) {
            this.saveTask = null;
         }
      } catch (RuntimeException ex) {
         this.saveTask = null;
      }
   }

   private synchronized void saveScheduled(long generation) {
      if (generation == this.saveGeneration) {
         this.saveTask = null;
         this.saveIfNeeded();
      }
   }

   public synchronized void saveNow() {
      ++this.saveGeneration;
      if (this.saveTask != null) {
         Sched.cancel(this.saveTask);
         this.saveTask = null;
      }
      this.saveIfNeeded();
   }

   private void saveIfNeeded() {
      if (this.dirty || !this.file.isFile()) {
         this.dirty = !this.write(encode(this.points, this.names, this.spent, this.redeemed));
      }
   }

   private boolean write(String var1) {
      try {
         File var2 = this.plugin.getDataFolder();
         if (!var2.isDirectory() && !var2.mkdirs() && !var2.isDirectory()) {
            this.plugin.getLogger().warning(Lang.text("hardening.points.mkdir_failed", var2));
            return false;
         }

         Path var3 = new File(var2, "points.yml.tmp").toPath();
         Files.writeString(var3, var1, StandardCharsets.UTF_8);

         try {
            Files.move(var3, this.file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
         } catch (IOException var5) {
            Files.move(var3, this.file.toPath(), StandardCopyOption.REPLACE_EXISTING);
         }
         return true;
      } catch (IOException var6) {
         this.plugin.getLogger().warning(Lang.text("hardening.points.save_failed", var6.getMessage()));
         return false;
      }
   }

   public long get(UUID var1) {
      Long var2 = var1 == null ? null : this.points.get(var1);
      return var2 == null ? 0L : var2;
   }

   public String nameOf(UUID var1) {
      String var2 = this.names.get(var1);
      return var2 == null ? "" : var2;
   }

   public long spentOf(UUID var1) {
      Long var2 = this.spent.get(var1);
      return var2 == null ? 0L : var2;
   }

   public long redeemedOf(UUID var1) {
      Long var2 = this.redeemed.get(var1);
      return var2 == null ? 0L : var2;
   }

   public int size() {
      return this.points.size();
   }

   /** All known players with their last known name, for admin lookups and completion. */
   public java.util.Map<UUID, String> knownPlayers() {
      return java.util.Map.copyOf(this.names);
   }

   public UUID findByName(String var1) {
      if (var1 != null && !var1.isEmpty()) {
         for (Map.Entry<UUID, String> var3 : this.names.entrySet()) {
            if (var1.equalsIgnoreCase(var3.getValue())) {
               return var3.getKey();
            }
         }
      }
      return null;
   }

   public long total() {
      long var1 = 0L;

      for (long var4 : this.points.values()) {
         var1 += var4;
      }

      return var1;
   }

   public synchronized long earn(UUID var1, String var2, long var3) {
      if (var1 != null && var3 > 0L) {
         if (var2 != null && !var2.isEmpty()) {
            this.names.put(var1, var2);
         }

         long var5 = this.spentOf(var1);
         long var7 = saturatedAdd(var5, var3);
         this.spent.put(var1, var7);
         this.points.putIfAbsent(var1, 0L);
         if (!this.plugin.cfg().pointsEnabled) {
            this.dirty = true;
            return 0L;
         } else {
            int var9 = Math.max(1, this.plugin.cfg().pointsPer);
            long var10 = gain(var5, var7, var9);
            if (var10 <= 0L) {
               this.dirty = true;
               return 0L;
            } else {
               long var12 = this.get(var1);
               long var14 = clampAdd(var12, var10);
               this.points.put(var1, var14);
               this.dirty = true;
               return var14 - var12;
            }
         }
      } else {
         return 0L;
      }
   }

   public synchronized boolean redeem(UUID var1, long var2, String var4) {
      if (var1 != null && var2 > 0L) {
         long var5 = this.get(var1);
         if (var5 < var2) {
            return false;
         }

         long var7 = var5 - var2;
         this.points.put(var1, var7);
         this.redeemed.put(var1, saturatedAdd(this.redeemedOf(var1), var2));
         this.dirty = true;
         this.plugin.ledger().point(var1, this.names.get(var1), -var2, var4);
         return true;
      } else {
         return false;
      }
   }

   public synchronized long refund(UUID var1, String var2, long var3, String var5) {
      if (var1 == null || var3 <= 0L) {
         return 0L;
      }
      long before = this.get(var1);
      long after = clampAdd(before, var3);
      long restored = after - before;
      this.points.put(var1, after);
      this.redeemed.put(var1, Math.max(0L, this.redeemedOf(var1) - var3));
      this.dirty = true;
      if (restored > 0L) {
         this.plugin.ledger().point(var1, var2, restored, var5);
      }
      return restored;
   }

   public synchronized long give(UUID var1, String var2, long var3) {
      if (var1 != null && var3 > 0L) {
         if (var2 != null && !var2.isEmpty()) {
            this.names.put(var1, var2);
         }

         long before = this.get(var1);
         long var5 = clampAdd(before, var3);
         this.points.put(var1, var5);
         this.dirty = true;
         if (var5 > before) {
            this.plugin.ledger().point(var1, var2, var5 - before, Lang.text("hardening.points.ledger_give"));
         }
         return var5;
      } else {
         return this.get(var1);
      }
   }

   public synchronized long take(UUID var1, long var2) {
      if (var1 != null && var2 > 0L) {
         long var4 = this.get(var1);
         long var6 = Math.min(var4, var2);
         if (var6 <= 0L) {
            return 0L;
         }

         this.points.put(var1, var4 - var6);
         this.dirty = true;
         this.plugin.ledger().point(var1, this.names.get(var1), -var6, Lang.text("hardening.points.ledger_take"));
         return var6;
      } else {
         return 0L;
      }
   }

   public synchronized long set(UUID var1, String var2, long var3) {
      if (var1 == null) {
         return 0L;
      }

      if (var2 != null && !var2.isEmpty()) {
         this.names.put(var1, var2);
      }

      long var5 = this.get(var1);
      this.points.put(var1, Math.clamp(var3, 0L, MAX));
      this.dirty = true;
      this.plugin.ledger().point(var1, var2, this.get(var1) - var5, Lang.text("hardening.points.ledger_set"));
      return var5;
   }

   private static long clampAdd(long balance, long amount) {
      return Math.min(MAX, saturatedAdd(balance, amount));
   }

   static long saturatedAdd(long current, long amount) {
      return amount > Long.MAX_VALUE - current ? Long.MAX_VALUE : current + amount;
   }

   static long gain(long var0, long var2, int var4) {
      int var5 = Math.max(1, var4);
      return Math.max(0L, var2 / var5 - var0 / var5);
   }

   static Points.Entry parse(String var0) {
      if (var0 != null && !var0.isEmpty()) {
         String[] var1 = var0.split("\\|", 4);

         try {
            long var2 = parseLong(var1[0], 0L);
            String var4 = var1.length > 1 ? var1[1] : "";
            long var5 = var1.length > 2 ? parseLong(var1[2], 0L) : 0L;
            long var7 = var1.length > 3 ? parseLong(var1[3], 0L) : 0L;
            return new Points.Entry(Math.clamp(var2, 0L, MAX), Math.max(0L, var5), Math.max(0L, var7), var4);
         } catch (RuntimeException var9) {
            return null;
         }
      } else {
         return null;
      }
   }

   private static long parseLong(String var0, long var1) {
      try {
         return Long.parseLong(var0.trim());
      } catch (RuntimeException var4) {
         return var1;
      }
   }

   static String encode(Map<UUID, Long> var0, Map<UUID, String> var1, Map<UUID, Long> var2, Map<UUID, Long> var3) {
      StringBuilder var4 = new StringBuilder(2048);
      var4.append("# ").append(Lang.text("hardening.points.file_header")).append('\n');
      var4.append("# ").append(Lang.text("hardening.points.file_format")).append('\n');
      var4.append("points:\n");
      ArrayList<UUID> var5 = new ArrayList<>(var0.keySet());
      Collections.sort(var5);

      for (UUID var7 : var5) {
         long var8 = var0.getOrDefault(var7, 0L);
         String var10 = var1.getOrDefault(var7, "");
         long var11 = var2.getOrDefault(var7, 0L);
         long var13 = var3.getOrDefault(var7, 0L);
         if (var10.indexOf(124) >= 0) {
            var10 = var10.replace('|', '_');
         }

         var4.append("  ")
            .append(var7)
            .append(": \"")
            .append(var8)
            .append('|')
            .append(var10)
            .append('|')
            .append(var11)
            .append('|')
            .append(var13)
            .append("\"\n");
      }

      return var4.toString();
   }

   public static String fmt(long var0) {
      return String.format(Locale.ROOT, "%,d", var0);
   }

   record Entry(long points, long spent, long redeemed, String name) {
      Entry {
         name = name == null ? "" : name;
      }
   }
}
