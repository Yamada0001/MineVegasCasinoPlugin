package com.minevegascasino.plugin.data;

import com.minevegascasino.plugin.MineVegasCasinoPlugin;
import com.minevegascasino.plugin.config.SlotConfig;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.util.Sched;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Ledger {
   static final String HEADER = "时间,类型,玩家,UUID,机器,投入,派出,积分,备注";
   private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
   private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
   private static final Pattern DAY_FILE = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})\\.csv$");
   private final MineVegasCasinoPlugin plugin;
   private final File dir;
   private String openDay;
   private Writer out;
   private boolean broken;
   private final Queue<String> queue = new ConcurrentLinkedQueue<>();
   private final Object io = new Object();
   private Sched.Handle flusher;
   private static final int DRAIN_MAX = 2000;
   private volatile boolean enabled = true;

   public Ledger(MineVegasCasinoPlugin var1) {
      this.plugin = var1;
      this.dir = new File(var1.getDataFolder(), "ledger");
   }

   Ledger(File var1) {
      this.plugin = null;
      this.dir = var1;
   }

   public void start() {
      SlotConfig var1 = this.plugin.cfg();
      this.enabled = var1.ledgerEnabled;
      if (!var1.ledgerEnabled) {
         this.plugin.getLogger().info(Lang.text("service.ledger.disabled"));
      } else if (!this.dir.isDirectory() && !this.dir.mkdirs()) {
         this.broken = true;
         this.plugin.getLogger().warning(Lang.text("service.ledger.console-only", this.dir.getAbsolutePath()));
      } else {
         int var2 = this.purgeOld(var1.ledgerKeepDays);
         this.ensureFlusher();
         this.plugin
            .getLogger()
            .info(var2 > 0
               ? Lang.text("service.ledger.writing-purged", this.dir.getAbsolutePath(), var1.ledgerKeepDays, var2)
               : Lang.text("service.ledger.writing", this.dir.getAbsolutePath(), var1.ledgerKeepDays));
      }
   }

   private void ensureFlusher() {
      if (this.flusher == null && this.plugin != null) {
         try {
            this.flusher = Sched.async(this.plugin, this::drain, 10L, 10L);
         } catch (RuntimeException var2) {
            this.flusher = null;
         }
      }
   }

   public void applyConfig(SlotConfig var1) {
      if (var1 != null) {
         this.enabled = var1.ledgerEnabled;
         if (this.enabled) {
            this.ensureFlusher();
         }
      }
   }

   public void close() {
      if (this.flusher != null) {
         Sched.cancel(this.flusher);
         this.flusher = null;
      }

      this.drain();
      synchronized (this.io) {
         this.closeStream();
      }
   }

   void setEnabled(boolean var1) {
      this.enabled = var1;
   }

   private void warn(String var1) {
      if (this.plugin != null) {
         this.plugin.getLogger().warning(var1);
      } else {
         System.err.println(Lang.text("service.ledger.console-warning", var1));
      }
   }

   int purgeOld(int var1) {
      if (var1 <= 0) {
         return 0;
      }

      File[] var2 = this.dir.listFiles();
      if (var2 != null && var2.length != 0) {
         LocalDate var3 = LocalDate.now().minusDays(var1);
         int var4 = 0;
         Arrays.sort(var2, Comparator.comparing(File::getName));

         for (File var8 : var2) {
            if (var8.isFile()) {
               Matcher var9 = DAY_FILE.matcher(var8.getName());
               if (var9.matches()) {
                  LocalDate var10;
                  try {
                     var10 = LocalDate.parse(var9.group(1));
                  } catch (RuntimeException var12) {
                     continue;
                  }

                  if (var10.isBefore(var3) && var8.delete()) {
                     var4++;
                  }
               }
            }
         }

         return var4;
      } else {
         return 0;
      }
   }

   public void bet(UUID var1, String var2, Machine var3, long var4, long var6, long var8, String var10) {
      if (var3 != null) {
         this.enqueue(row(LocalDateTime.now(), "BET", var2, var1, var3.name, var4, var6, var8, var10));
      }
   }

   public void point(UUID var1, String var2, long var3, String var5) {
      this.enqueue(row(LocalDateTime.now(), "POINT", var2, var1, "", 0L, 0L, var3, var5));
   }

   public void event(UUID var1, String var2, String var3, String var4) {
      this.enqueue(row(LocalDateTime.now(), "EVENT", var2, var1, var3, 0L, 0L, 0L, var4));
   }

   void enqueue(String var1) {
      if (!this.broken && var1 != null && this.enabled) {
         this.queue.offer(var1);
      }
   }

   void drain() {
      synchronized (this.io) {
         int var2;
         String var3;
         for (var2 = 0; var2 < 2000 && (var3 = this.queue.poll()) != null; var2++) {
            this.writeLine(var3);
         }

         if (var2 > 0) {
            this.flushStream();
         }
      }
   }

   private void writeLine(String var1) {
      String var2 = var1.length() >= 10 ? var1.substring(0, 10) : LocalDate.now().format(DAY);
      if (!var2.equals(this.openDay)) {
         this.closeStream();
         this.open(var2);
         if (this.out == null) {
            return;
         }
      }

      try {
         this.out.write(var1);
         this.out.write(10);
      } catch (IOException var4) {
         this.warn(Lang.text("service.ledger.write-failed", var4.getMessage(), var1));
         this.broken = true;
         this.closeStream();
      }
   }

   private void flushStream() {
      if (this.out != null) {
         try {
            this.out.flush();
         } catch (IOException var2) {
            this.warn(Lang.text("service.ledger.flush-failed", var2.getMessage()));
            this.broken = true;
            this.closeStream();
         }
      }
   }

   private void closeStream() {
      if (this.out != null) {
         try {
            this.out.flush();
            this.out.close();
         } catch (IOException var5) {
            this.warn(Lang.text("service.ledger.close-failed", var5.getMessage()));
         } finally {
            this.out = null;
            this.openDay = null;
         }
      }
   }

   private void open(String var1) {
      File var2 = new File(this.dir, var1 + ".csv");
      boolean var3 = !var2.isFile() || var2.length() == 0L;

      try {
         if (!this.dir.isDirectory() && !this.dir.mkdirs()) {
            throw new IOException(Lang.text("service.ledger.create-dir-failed", this.dir.getAbsolutePath()));
         }

         this.out = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(var2, true), StandardCharsets.UTF_8), 16384);
         if (var3) {
            this.out.write("时间,类型,玩家,UUID,机器,投入,派出,积分,备注");
            this.out.write(10);
            this.out.flush();
         }

         this.openDay = var1;
      } catch (IOException var5) {
         this.warn(Lang.text("service.ledger.open-failed", var2.getName(), var5.getMessage()));
         this.out = null;
         this.openDay = null;
      }
   }

   static String row(LocalDateTime var0, String var1, String var2, UUID var3, String var4, long var5, long var7, long var9, String var11) {
      return String.join(
         ",",
         var0.format(STAMP),
         var1 == null ? "" : var1,
         csv(var2),
         String.valueOf(var3),
         csv(var4),
         String.valueOf(var5),
         String.valueOf(var7),
         var9 > 0L ? "+" + var9 : String.valueOf(var9),
         csv(var11)
      );
   }

   static String csv(String var0) {
      if (var0 != null && !var0.isEmpty()) {
         boolean var1 = false;

         for (int var2 = 0; var2 < var0.length(); var2++) {
            char var3 = var0.charAt(var2);
            if (var3 == ',' || var3 == '"' || var3 == '\n' || var3 == '\r') {
               var1 = true;
               break;
            }
         }

         return !var1 ? var0 : "\"" + var0.replace("\"", "\"\"") + "\"";
      } else {
         return "";
      }
   }
}
