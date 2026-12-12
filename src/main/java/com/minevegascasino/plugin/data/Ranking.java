package com.minevegascasino.plugin.data;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.util.Sched;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;

public final class Ranking {
   public static final int MAX_SIZE = 20;
   private static final long SAVE_GAP_MS = 60000L;
   private final MineVegasCasinoPlugin plugin;
   private final File file;
   private final Map<String, Map<UUID, Long>> board = new ConcurrentHashMap<>();
   private final Map<UUID, String> names = new ConcurrentHashMap<>();
   // One immutable Top 20 per viewed machine. Writers serialize only on that machine's scores.
   private volatile Map<String, List<Row>> leaders = new ConcurrentHashMap<>();
   private volatile boolean fileDirty;
   private long lastSave;

   public Ranking(MineVegasCasinoPlugin var1) {
      this.plugin = var1;
      this.file = new File(var1.getDataFolder(), "ranking.yml");
   }

   public long add(Machine machine, UUID id, String name, long amount) {
      if (machine == null || id == null || amount <= 0) return 0L;
      String key = machine.name;
      Map<UUID, Long> scores = board.computeIfAbsent(key, ignored -> new ConcurrentHashMap<>());
      synchronized (scores) {
         long total = scores.merge(id, amount, Long::sum);
         if (name == null || name.isEmpty()) {
            names.putIfAbsent(id, "");
         } else {
            String previous = names.put(id, name);
            // Names break ties on every machine. Discard even in-flight snapshots on rename.
            if (previous != null && !previous.equals(name)) leaders = new ConcurrentHashMap<>();
         }
         Map<String, List<Row>> cache = leaders;
         List<Row> current = cache.get(key);
         if (current != null) {
            if (total <= 0) cache.remove(key); // Overflow can promote a player outside the cached set.
            else if (current.size() < MAX_SIZE || total >= current.getLast().in) {
               String label = names.get(id);
               Row candidate = new Row(id, label.isEmpty() ? shortId(id) : label, total, 0);
               ArrayList<Row> next = new ArrayList<>(current);
               next.removeIf(row -> row.id.equals(id));
               insert(next, candidate, MAX_SIZE);
               cache.put(key, ranked(next));
            }
         }
         fileDirty = true;
         return total;
      }
   }

   public List<Row> top(Machine machine, int limit) {
      if (machine == null || limit <= 0) return List.of();
      String key = machine.name;
      List<Row> rows = leaders.get(key);
      if (rows == null) {
         Map<UUID, Long> scores = board.get(key);
         if (scores == null) return List.of();
         synchronized (scores) {
            rows = leaders.computeIfAbsent(key, ignored -> topOf(scores, names, MAX_SIZE));
         }
      }
      return limit >= rows.size() ? rows : rows.subList(0, limit);
   }

   public int size(Machine var1) {
      Map<UUID, Long> var2 = this.board.get(var1.name);
      return var2 == null ? 0 : var2.size();
   }

   public int machines() {
      return this.board.size();
   }

   static List<Row> topOf(Map<UUID, Long> scores, Map<UUID, String> names, int limit) {
      if (scores == null || scores.isEmpty() || limit <= 0) return List.of();
      int count = Math.min(limit, MAX_SIZE);
      ArrayList<Row> rows = new ArrayList<>(count);
      for (Entry<UUID, Long> entry : scores.entrySet()) {
         Long value = entry.getValue();
         if (value == null || value <= 0 || (rows.size() == count && value < rows.getLast().in)) continue;
         UUID id = entry.getKey();
         String label = names == null ? null : names.get(id);
         insert(rows, new Row(id, label == null || label.isEmpty() ? shortId(id) : label, value, 0), count);
      }
      return ranked(rows);
   }

   private static void insert(List<Row> rows, Row candidate, int limit) {
      int pos = rows.size();
      while (pos > 0 && better(candidate, rows.get(pos - 1))) pos--;
      if (pos == limit) return;
      if (rows.size() == limit) rows.removeLast();
      rows.add(pos, candidate);
   }

   private static List<Row> ranked(List<Row> rows) {
      for (int i = 0; i < rows.size(); i++) {
         Row row = rows.get(i);
         if (row.rank != i + 1) rows.set(i, new Row(row.id, row.name, row.in, i + 1));
      }
      return List.copyOf(rows);
   }

   private static boolean better(Ranking.Row var0, Ranking.Row var1) {
      if (var0.in != var1.in) {
         return var0.in > var1.in;
      }

      int var2 = var0.name.compareToIgnoreCase(var1.name);
      return var2 != 0 ? var2 < 0 : var0.id.toString().compareTo(var1.id.toString()) < 0;
   }

   private static String shortId(UUID var0) {
      String var1 = var0.toString();
      return var1.substring(0, 8);
   }

   public void load() {
      this.leaders = new ConcurrentHashMap<>();
      this.board.clear();
      this.names.clear();
      if (this.file.isFile()) {
         try {
            byte[] var1 = Files.readAllBytes(this.file.toPath());
            decodeInto(new String(var1, StandardCharsets.UTF_8), this.board, this.names);
            int var2 = 0;

            for (Map<UUID, Long> var4 : this.board.values()) {
               var2 += var4.size();
               for (UUID id : var4.keySet()) this.names.putIfAbsent(id, "");
            }

            if (var2 > 0) {
               this.plugin.getLogger().info(Lang.text("service.ranking.loaded", this.board.size(), var2));
            }
         } catch (IOException var5) {
            this.plugin.getLogger().warning(Lang.text("service.ranking.read-failed", var5.getMessage()));
         } catch (RuntimeException var6) {
            this.plugin.getLogger().warning(Lang.text("service.ranking.invalid-file", var6));
         }

         this.normalizeAll();
      }
   }

   private void normalizeAll() {
      if (!this.board.isEmpty()) {
         Map<String, UUID> var1 = onlineMap(this.names);
         int var2 = 0;

         for (Map<UUID, Long> var4 : this.board.values()) {
            var2 += normalize(var4, this.names, var1);
         }

         if (var2 > 0) {
            this.fileDirty = true;
            this.plugin.getLogger().info(Lang.text("service.ranking.uuid-migrated", var2));
         }
      }
   }

   static Map<String, UUID> onlineMap(Map<UUID, String> var0) {
      HashMap<String, UUID> var1 = new HashMap<>();
      if (var0 == null) {
         return var1;
      }

      for (Entry<UUID, String> var3 : var0.entrySet()) {
         UUID var4 = var3.getKey();
         String var5 = var3.getValue();
         if (var4.version() == 4 && var5 != null && !var5.isEmpty()) {
            String var6 = var5.toLowerCase(Locale.ROOT);
            UUID var7 = var1.get(var6);
            if (var7 == null || var4.toString().compareTo(var7.toString()) < 0) {
               var1.put(var6, var4);
            }
         }
      }

      return var1;
   }

   static int normalize(Map<UUID, Long> var0, Map<UUID, String> var1, Map<String, UUID> var2) {
      if (var0 != null && !var0.isEmpty() && var1 != null) {
         HashMap<String, List<UUID>> var3 = new HashMap<>();

         for (UUID var5 : var0.keySet()) {
            String var6 = var1.get(var5);
            if (var6 != null && !var6.isEmpty()) {
               var3.computeIfAbsent(var6.toLowerCase(Locale.ROOT), var0x -> new ArrayList<>(2)).add(var5);
            }
         }

         int var14 = 0;
         Iterator<Entry<String, List<UUID>>> var15 = var3.entrySet().iterator();

         while (true) {
            List<UUID> var7;
            UUID var8;
            while (true) {
               if (!var15.hasNext()) {
                  return var14;
               }

               Entry<String, List<UUID>> var16 = var15.next();
               var7 = var16.getValue();
               var8 = var2 == null ? null : var2.get(var16.getKey());
               if (var8 == null) {
                  if (var7.size() >= 2) {
                     var8 = pick(var7, var0);
                     break;
                  }
               } else if (var7.size() != 1 || !var7.getFirst().equals(var8)) {
                  break;
               }
            }

            long var9 = 0L;

            for (UUID var12 : var7) {
               Long var13 = var0.remove(var12);
               var9 += var13 == null ? 0L : var13;
            }

            Long var17 = var0.remove(var8);
            if (var17 != null) {
               var9 += var17;
            }

            var0.put(var8, var9);
            var14++;
         }
      } else {
         return 0;
      }
   }

   private static UUID pick(List<UUID> var0, Map<UUID, Long> var1) {
      UUID var2 = null;

      for (UUID var4 : var0) {
         if (var2 == null) {
            var2 = var4;
         } else {
            boolean var5 = var4.version() == 4;
            boolean var6 = var2.version() == 4;
            if (var5 != var6) {
               if (var5) {
                  var2 = var4;
               }
            } else {
               long var7 = var1.getOrDefault(var4, 0L);
               long var9 = var1.getOrDefault(var2, 0L);
               if (var7 != var9) {
                  if (var7 > var9) {
                     var2 = var4;
                  }
               } else if (var4.toString().compareTo(var2.toString()) < 0) {
                  var2 = var4;
               }
            }
         }
      }

      return var2;
   }

   public void tick() {
      if (this.fileDirty) {
         long var1 = System.currentTimeMillis();
         if (this.lastSave == 0L || var1 - this.lastSave >= 60000L) {
            this.lastSave = var1;
            this.fileDirty = false;
            this.writeAsync(encode(this.board, this.names));
         }
      }
   }

   public void saveNow() {
      if (this.fileDirty) {
         this.fileDirty = false;
         this.write(encode(this.board, this.names));
      }
   }

   private void writeAsync(String var1) {
      try {
         Sched.async(this.plugin, () -> this.write(var1), 0L, 0L);
      } catch (RuntimeException var3) {
         this.write(var1);
      }
   }

   private void write(String var1) {
      try {
         File var2 = this.plugin.getDataFolder();
         if (!var2.isDirectory() && !var2.mkdirs()) {
            return;
         }

         Path var3 = new File(var2, "ranking.yml.tmp").toPath();
         Files.writeString(var3, var1, StandardCharsets.UTF_8);

         try {
            Files.move(var3, this.file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
         } catch (IOException var5) {
            Files.move(var3, this.file.toPath(), StandardCopyOption.REPLACE_EXISTING);
         }
      } catch (IOException var6) {
         this.plugin.getLogger().warning(Lang.text("service.ranking.save-failed", var6.getMessage()));
         this.fileDirty = true;
      }
   }

   static String encode(Map<String, Map<UUID, Long>> var0, Map<UUID, String> var1) {
      StringBuilder var2 = new StringBuilder(4096);
      Lang.text("service.ranking.file-header").lines().forEach(line -> var2.append("# ").append(line).append('\n'));
      var2.append("board:\n");
      ArrayList<String> var3 = new ArrayList<>(var0.keySet());
      Collections.sort(var3);

      for (String var5 : var3) {
         Map<UUID, Long> var6 = var0.get(var5);
         if (var6 != null && !var6.isEmpty()) {
            var2.append("  ").append(escape(var5)).append(":\n");
            ArrayList<Entry<UUID, Long>> var7 = new ArrayList<>(var6.entrySet());
            var7.sort(
               (var0x, var1x) -> Long.compare(var1x.getValue() == null ? 0L : var1x.getValue(), var0x.getValue() == null ? 0L : var0x.getValue())
            );

            for (Entry<UUID, Long> var9 : var7) {
               String var10 = var1 == null ? null : var1.get(var9.getKey());
               if (var10 == null) {
                  var10 = "";
               }

               var2.append("    ")
                  .append(var9.getKey())
                  .append(": ")
                  .append(var9.getValue() == null ? 0L : var9.getValue())
                  .append('|')
                  .append(escape(var10))
                  .append('\n');
            }
         }
      }

      return var2.toString();
   }

   static void decodeInto(String var0, Map<String, Map<UUID, Long>> var1, Map<UUID, String> var2) {
      if (var0 != null && !var0.isEmpty()) {
         Map<UUID, Long> var3 = null;

         for (String var7 : var0.split("\r?\n")) {
            if (!var7.isEmpty() && var7.charAt(0) != '#') {
               if (var7.startsWith("    ")) {
                  if (var3 != null) {
                     String var19 = var7.substring(4).trim();
                     int var9 = var19.indexOf(58);
                     if (var9 > 0) {
                        UUID var10;
                        try {
                           var10 = UUID.fromString(var19.substring(0, var9).trim());
                        } catch (IllegalArgumentException var18) {
                           continue;
                        }

                        String var11 = var19.substring(var9 + 1).trim();
                        int var12 = var11.indexOf(124);
                        String var15 = "";

                        long var13;
                        try {
                           var13 = Long.parseLong(var12 < 0 ? var11 : var11.substring(0, var12).trim());
                        } catch (NumberFormatException var17) {
                           continue;
                        }

                        if (var12 >= 0) {
                           var15 = unescape(var11.substring(var12 + 1));
                        }

                        if (var13 > 0L) {
                           var3.merge(var10, var13, Long::sum);
                        }

                        if (!var15.isEmpty()) {
                           var2.put(var10, var15);
                        }
                     }
                  }
               } else if (var7.startsWith("  ") && var7.endsWith(":")) {
                  String var8 = unescape(var7.substring(2, var7.length() - 1));
                  var3 = var1.computeIfAbsent(var8, var0x -> new ConcurrentHashMap<>());
               }
            }
         }
      }
   }

   private static String escape(String var0) {
      return var0 == null ? "" : var0.replace("%", "%25").replace(":", "%3A");
   }

   private static String unescape(String var0) {
      return var0 == null ? "" : var0.replace("%3A", ":").replace("%25", "%");
   }

   public static final class Row {
      public final UUID id;
      public final String name;
      public final long in;
      public final int rank;

      Row(UUID id, String name, long in, int rank) {
         this.id = id;
         this.name = name;
         this.in = in;
         this.rank = rank;
      }
   }
}
