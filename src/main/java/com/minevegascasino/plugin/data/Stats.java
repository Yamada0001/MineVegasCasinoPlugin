package com.minevegascasino.plugin.data;

import com.minevegascasino.plugin.i18n.Lang;

import com.minevegascasino.plugin.machine.Machine;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Stats {
   private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
   private static final Pattern DAY_FILE = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})\\.csv$");

   private Stats() {
   }

   public static Stats.Totals machines(Iterable<Machine> var0) {
      Stats.Totals var1 = new Stats.Totals();
      if (var0 == null) {
         return var1;
      }

      for (Machine var3 : var0) {
         if (var3 != null) {
            Machine.Totals totals = var3.totals();
            long var4 = Math.round(totals.moneyIn());
            long var6 = Math.round(totals.moneyOut());
            var1.bet += var4;
            var1.pay += var6;
            var1.rounds = var1.rounds + totals.spins();
         }
      }

      return var1;
   }

   public static Stats.Totals machines(Iterable<Machine> var0, Machine.Kind var1) {
      Stats.Totals var2 = new Stats.Totals();
      if (var0 == null) {
         return var2;
      }

      for (Machine var4 : var0) {
         if (var4 != null && var4.kind == var1) {
            Machine.Totals totals = var4.totals();
            var2.bet = var2.bet + Math.round(totals.moneyIn());
            var2.pay = var2.pay + Math.round(totals.moneyOut());
            var2.rounds = var2.rounds + totals.spins();
         }
      }

      return var2;
   }

   public static Stats.Totals scan(File var0, LocalDate var1, LocalDate var2, UUID var3, String var4) {
      Stats.Totals var5 = new Stats.Totals();

      for (File var7 : files(var0, var1, var2)) {
         var5.merge(scanFile(var7, var3, var4));
      }

      return var5;
   }

   static Stats.Totals scanFile(File var0, UUID var1, String var2) {
      Stats.Totals var3 = new Stats.Totals();
      if (var0 != null && var0.isFile()) {
         try (BufferedReader var4 = Files.newBufferedReader(var0.toPath(), StandardCharsets.UTF_8)) {
            boolean var6 = true;

            String var5;
            while ((var5 = var4.readLine()) != null) {
               if (var6) {
                  var6 = false;
               } else {
                  long[] var7 = bet(var5, var1, var2);
                  if (var7 != null) {
                     var3.add(var7[0], var7[1], var7[2] != 0L);
                  }
               }
            }

            return var3;
         } catch (IOException var10) {
            return var3;
         }
      } else {
         return var3;
      }
   }

   public static Map<Machine.Kind, Stats.Totals> byKind(File var0) {
      EnumMap<Machine.Kind, Stats.Totals> var1 = new EnumMap<>(Machine.Kind.class);

      for (File var3 : files(var0, null, null)) {
         if (var3 != null && var3.isFile()) {
            try (BufferedReader var4 = Files.newBufferedReader(var3.toPath(), StandardCharsets.UTF_8)) {
               boolean var6 = true;

               String var5;
               while ((var5 = var4.readLine()) != null) {
                  if (var6) {
                     var6 = false;
                  } else {
                     long[] var7 = bet(var5, null, null);
                     if (var7 != null) {
                        List<String> var8 = split(var5);
                        Machine.Kind var9 = kindOf(var8.get(4));
                        if (var9 != null) {
                           var1.computeIfAbsent(var9, var0x -> new Stats.Totals()).add(var7[0], var7[1], var7[2] != 0L);
                        }
                     }
                  }
               }
            } catch (IOException var12) {
               java.util.logging.Logger.getLogger(Stats.class.getName()).log(java.util.logging.Level.FINE, Lang.text("diagnostics.ledger-read-failed", var3), var12);
            }
         }
      }

      return var1;
   }

   static Machine.Kind kindOf(String var0) {
      if (var0 == null || var0.isEmpty()) {
         return null;
      } else if (var0.contains("财富轮盘") || var0.contains("转盘")) {
         return Machine.Kind.WHEEL;
      } else if (var0.contains("扑克") || var0.contains("德州")) {
         return Machine.Kind.POKER;
      } else if (var0.contains("轮盘")) {
         return Machine.Kind.ROULETTE;
      } else if (var0.contains("老虎") || var0.contains("一号机")) {
         return Machine.Kind.SLOT;
      } else if (var0.contains("弹珠")) {
         return Machine.Kind.PLINKO;
      } else if (var0.contains("鸭")) {
         return Machine.Kind.DERBY;
      } else {
         return !var0.contains("点") && !var0.contains("21") ? null : Machine.Kind.BLACKJACK;
      }
   }

   static List<File> files(File var0, LocalDate var1, LocalDate var2) {
      ArrayList<File> var3 = new ArrayList<>();
      File[] var4 = var0 == null ? null : var0.listFiles();
      if (var4 == null) {
         return var3;
      }

      for (File var8 : var4) {
         if (var8.isFile()) {
            Matcher var9 = DAY_FILE.matcher(var8.getName());
            if (var9.matches()) {
               LocalDate var10;
               try {
                  var10 = LocalDate.parse(var9.group(1));
               } catch (RuntimeException var12) {
                  continue;
               }

               if ((var1 == null || !var10.isBefore(var1)) && (var2 == null || !var10.isAfter(var2))) {
                  var3.add(var8);
               }
            }
         }
      }

      var3.sort(Comparator.comparing(File::getName));
      return var3;
   }

   public static LocalDate firstDay(File var0) {
      List<File> var1 = files(var0, null, null);
      if (var1.isEmpty()) {
         return null;
      }

      Matcher var2 = DAY_FILE.matcher(var1.getFirst().getName());
      return var2.matches() ? LocalDate.parse(var2.group(1)) : null;
   }

   public static int days(File var0) {
      return files(var0, null, null).size();
   }

   static long[] bet(String var0, UUID var1, String var2) {
      if (var0 != null && !var0.isEmpty()) {
         List<String> var3 = split(var0);
         if (var3.size() < 7 || !"BET".equals(var3.get(1))) {
            return null;
         }

         if (!matches(var3, var1, var2)) {
            return null;
         }

         try {
            long var4 = Long.parseLong(var3.get(5).trim());
            long var6 = Long.parseLong(var3.get(6).trim());
            if (var4 >= 0L && var6 >= 0L) {
               boolean var8 = var3.size() > 8 && var3.get(8).contains("派发未记录");
               return new long[]{var4, var6, var8 ? 1L : 0L};
            } else {
               return null;
            }
         } catch (NumberFormatException var9) {
            return null;
         }
      } else {
         return null;
      }
   }

   private static boolean matches(List<String> var0, UUID var1, String var2) {
      if (var1 != null || var2 != null && !var2.isEmpty()) {
         String var3 = var0.get(3).trim();
         if (var1 != null && var1.toString().equalsIgnoreCase(var3)) {
            return true;
         }

         String var4 = var0.get(2).trim();
         return var2 != null && !var2.isEmpty() && var2.equalsIgnoreCase(var4);
      } else {
         return true;
      }
   }

   static List<String> split(String var0) {
      ArrayList<String> var1 = new ArrayList<>(9);
      StringBuilder var2 = new StringBuilder();
      boolean var3 = false;

      for (int var4 = 0; var4 < var0.length(); var4++) {
         char var5 = var0.charAt(var4);
         if (var3) {
            if (var5 == '"') {
               if (var4 + 1 < var0.length() && var0.charAt(var4 + 1) == '"') {
                  var2.append('"');
                  var4++;
               } else {
                  var3 = false;
               }
            } else {
               var2.append(var5);
            }
         } else if (var5 == '"') {
            var3 = true;
         } else if (var5 == ',') {
            var1.add(var2.toString());
            var2.setLength(0);
         } else {
            var2.append(var5);
         }
      }

      var1.add(var2.toString());
      return var1;
   }

   static String fileName(LocalDate var0) {
      return var0.format(DAY) + ".csv";
   }

   public static final class Totals {
      public long bet;
      public long pay;
      public long rounds;
      public long bestGain;
      public long worstLoss;
      public long missingRounds;

      void add(long var1, long var3) {
         this.add(var1, var3, false);
      }

      void add(long var1, long var3, boolean var5) {
         this.bet += var1;
         this.pay += var3;
         this.rounds++;
         if (var5) {
            this.missingRounds++;
         } else {
            long var6 = var3 - var1;
            if (var6 > this.bestGain) {
               this.bestGain = var6;
            }

            if (-var6 > this.worstLoss) {
               this.worstLoss = -var6;
            }
         }
      }

      void merge(Stats.Totals var1) {
         this.bet = this.bet + var1.bet;
         this.pay = this.pay + var1.pay;
         this.rounds = this.rounds + var1.rounds;
         this.missingRounds = this.missingRounds + var1.missingRounds;
         this.bestGain = Math.max(this.bestGain, var1.bestGain);
         this.worstLoss = Math.max(this.worstLoss, var1.worstLoss);
      }

      public long net() {
         return this.pay - this.bet;
      }

      public double rtp() {
         return this.bet <= 0L ? 0.0 : (double)this.pay / this.bet;
      }

      public boolean empty() {
         return this.rounds == 0L && this.bet == 0L && this.pay == 0L;
      }
   }
}
