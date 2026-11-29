package com.minevegascasino.plugin;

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
import org.bukkit.configuration.file.YamlConfiguration;

public final class Points {
   static final long MAX = 100000000L;
   private final MineVegasCasinoPlugin plugin;
   private final File file;
   private final Map<UUID, Long> points = new ConcurrentHashMap<>();
   private final Map<UUID, String> names = new ConcurrentHashMap<>();
   private final Map<UUID, Long> spent = new ConcurrentHashMap<>();
   private final Map<UUID, Long> redeemed = new ConcurrentHashMap<>();
   private volatile boolean dirty;
   private Sched.Handle saveTask;

   Points(MineVegasCasinoPlugin var1) {
      this.plugin = var1;
      this.file = new File(var1.getDataFolder(), "points.yml");
   }

   void load() {
      this.points.clear();
      this.names.clear();
      this.spent.clear();
      this.redeemed.clear();
      if (this.file.isFile()) {
         YamlConfiguration var1 = YamlConfiguration.loadConfiguration(this.file);
         if (var1.getConfigurationSection("points") != null) {
            int var2 = 0;

            for (String var4 : var1.getConfigurationSection("points").getKeys(false)) {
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
               this.plugin.getLogger().warning("points.yml 里有 " + var2 + " 条无法解析的记录，已跳过");
            }
         }
      }
   }

   void tick() {
      if (this.dirty && this.saveTask == null) {
         this.dirty = false;
         String var1 = encode(this.points, this.names, this.spent, this.redeemed);

         try {
            this.saveTask = Sched.async(this.plugin, () -> {
               this.saveTask = null;
               this.write(var1);
            }, 0L, 0L);
         } catch (RuntimeException var3) {
            this.saveTask = null;
            this.write(var1);
         }
      }
   }

   void saveNow() {
      if (this.saveTask != null) {
         Sched.cancel(this.saveTask);
         this.saveTask = null;
      }

      if (this.dirty || !this.file.isFile()) {
         this.dirty = false;
         this.write(encode(this.points, this.names, this.spent, this.redeemed));
      }
   }

   private void write(String var1) {
      try {
         File var2 = this.plugin.getDataFolder();
         if (!var2.isDirectory() && !var2.mkdirs()) {
            return;
         }

         Path var3 = new File(var2, "points.yml.tmp").toPath();
         Files.write(var3, var1.getBytes(StandardCharsets.UTF_8));

         try {
            Files.move(var3, this.file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
         } catch (IOException var5) {
            Files.move(var3, this.file.toPath(), StandardCopyOption.REPLACE_EXISTING);
         }
      } catch (IOException var6) {
         this.plugin.getLogger().warning("保存 points.yml 失败：" + var6.getMessage());
      }
   }

   public long get(UUID var1) {
      Long var2 = this.points.get(var1);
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

   public UUID findByName(String var1) {
      if (var1 != null && !var1.isEmpty()) {
         for (Map.Entry var3 : this.names.entrySet()) {
            if (var1.equalsIgnoreCase((String)var3.getValue())) {
               return (UUID)var3.getKey();
            }
         }

         return null;
      } else {
         return null;
      }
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
         long var7 = var5 + var3;
         this.spent.put(var1, var7);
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
         this.redeemed.put(var1, clampAdd(this.redeemedOf(var1), var2));
         this.dirty = true;
         this.plugin.ledger().point(var1, this.names.get(var1), -var2, var4);
         return true;
      } else {
         return false;
      }
   }

   public synchronized void refund(UUID var1, String var2, long var3, String var5) {
      if (var1 != null && var3 > 0L) {
         this.points.put(var1, clampAdd(this.get(var1), var3));
         this.dirty = true;
         this.plugin.ledger().point(var1, var2, var3, var5);
      }
   }

   public synchronized long give(UUID var1, String var2, long var3) {
      if (var1 != null && var3 > 0L) {
         if (var2 != null && !var2.isEmpty()) {
            this.names.put(var1, var2);
         }

         long var5 = clampAdd(this.get(var1), var3);
         this.points.put(var1, var5);
         this.dirty = true;
         this.plugin.ledger().point(var1, var2, var3, "管理员发放");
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
         this.plugin.ledger().point(var1, this.names.get(var1), -var6, "管理员扣除");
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
      this.points.put(var1, Math.max(0L, Math.min(100000000L, var3)));
      this.dirty = true;
      this.plugin.ledger().point(var1, var2, this.get(var1) - var5, "管理员设置");
      return var5;
   }

   private static long clampAdd(long var0, long var2) {
      long var4 = var0 + var2;
      return var4 < 0L ? 0L : Math.min(100000000L, var4);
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
            return new Points.Entry(Math.max(0L, Math.min(100000000L, var2)), Math.max(0L, var5), Math.max(0L, var7), var4);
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
      var4.append("# MineVegas Casino · 玩家积分（插件自动维护，别手改）\n");
      var4.append("# 格式：`积分|名字|累计消费金币|累计兑换积分`\n");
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

   static String fmt(long var0) {
      return String.format(Locale.ROOT, "%,d", var0);
   }

   static final class Entry {
      final long points;
      final long spent;
      final long redeemed;
      final String name;

      Entry(long var1, long var3, long var5, String var7) {
         this.points = var1;
         this.spent = var3;
         this.redeemed = var5;
         this.name = var7 == null ? "" : var7;
      }
   }
}
