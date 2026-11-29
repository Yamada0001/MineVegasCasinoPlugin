package com.minevegascasino.plugin;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.logging.Logger;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

public final class SlotConfig {
   public String label = "&6&lMineVegas &7&o右键开始";
   public String labelWheel = "&6&l命运之轮 &7&o右键开始";
   public String labelDerby = "&6&l鸭子赛跑 &7&o右键押注";
   public String labelPlinko = "&6&l弹珠台 &7&o右键放球";
   public String labelRoulette = "&6&l轮盘赌桌 &7&o右键押注";
   public String labelBlackjack = "&6&l二十一点 &7&o右键坐下";
   public String labelPoker = "&6&l德州扑克 &7&o右键入座";
   public int wheelDivisor = 4;
   public int derbyChampion = 270;
   public int derbySecond = 30;
   public List<Integer> tiers = new ArrayList<>(List.of(10, 50, 100, 500, 1000));
   public int defaultBet = 50;
   public double broadcastMin = 5.0;
   public long broadcastMinPay = 0L;
   public String prefix = "&8[&6&lMineVegas Casino&8] &r";
   public String msgNoMoney = "&c金币不够，这一摇要 &e{bet} &c金币。";
   public String msgSpinning = "&e这台机器正在转动，稍等这一摇结束。";
   public String msgBusy = "&e你手上还有一摇没结算完。";
   public String msgWin = "&a{line} &f{pay} &a金币";
   public String msgLose = "&7空转，这次没有回奖。";
   public String msgTriple = "&6&l三轴同花 · {name}";
   public String msgPair = "&e双星 · {name}";
   public final List<SymbolDef> symbols = new ArrayList<>();
   public Odds odds;
   public final List<String> warnings = new ArrayList<>();
   public boolean rankEnabled = true;
   public int rankSize = 10;
   public String rankNoData = "&8还没有人在这里下过注";
   public boolean ledgerEnabled = true;
   public int ledgerKeepDays = 60;
   public float renderViewRange = 1.0F;
   public boolean renderKeepLoaded = true;
   public boolean statsPublic = false;
   public boolean pointsEnabled = true;
   public int pointsPer = 10;

   public void load(FileConfiguration var1, Logger var2) {
      this.warnings.clear();
      this.symbols.clear();
      this.label = var1.getString("machine.label", this.label);
      this.labelWheel = var1.getString("machine.label-wheel", this.labelWheel);
      this.labelDerby = var1.getString("machine.label-derby", this.labelDerby);
      this.labelPlinko = var1.getString("machine.label-plinko", this.labelPlinko);
      this.labelRoulette = var1.getString("machine.label-roulette", this.labelRoulette);
      this.labelBlackjack = var1.getString("machine.label-blackjack", this.labelBlackjack);
      this.labelPoker = var1.getString("machine.label-poker", this.labelPoker);
      this.wheelDivisor = var1.getInt("wheel.divisor", this.wheelDivisor);
      if (this.wheelDivisor < 1) {
         this.warnings.add("wheel.divisor=" + this.wheelDivisor + " 非法，已改回 4（盘面数字原样派彩）");
         this.wheelDivisor = 4;
      } else if (this.wheelDivisor != 4) {
         this.warnings.add("wheel.divisor=" + this.wheelDivisor + " ≠ 4：盘面印的倍率会和实付对不上（盘面写 5 实际只给 " + String.format("%.2f", 20.0 / this.wheelDivisor) + "）");
      }

      this.derbyChampion = Math.max(0, var1.getInt("derby.champion-percent", this.derbyChampion));
      this.derbySecond = Math.max(0, var1.getInt("derby.second-percent", this.derbySecond));
      LinkedHashSet var3 = new LinkedHashSet();

      for (int var5 : var1.getIntegerList("bet.tiers")) {
         if (var5 > 0) {
            var3.add(var5);
         } else {
            this.warnings.add("bet.tiers 里有非正数 " + var5 + "，已忽略");
         }
      }

      if (var3.isEmpty()) {
         this.warnings.add("bet.tiers 为空，已回退默认 [10, 50, 100, 500, 1000]");
         var3.addAll(List.of(10, 50, 100, 500, 1000));
      }

      this.tiers = new ArrayList<>(var3);
      if (this.tiers.size() > 8) {
         this.warnings.add("bet.tiers 有 " + this.tiers.size() + " 档，控制台界面最多摆 8 档（多余的只能用 /slot bet 设）");
      }

      this.defaultBet = var1.getInt("bet.default", this.defaultBet);
      if (!this.tiers.contains(this.defaultBet)) {
         this.warnings.add("bet.default=" + this.defaultBet + " 不在 tiers 里，已改成 " + this.tiers.get(0));
         this.defaultBet = this.tiers.get(0);
      }

      this.broadcastMin = Math.max(0.0, var1.getDouble("broadcast.min-multiplier", this.broadcastMin));
      this.broadcastMinPay = Math.max(0L, var1.getLong("broadcast.min-payout", this.broadcastMinPay));
      this.rankEnabled = var1.getBoolean("rank.enabled", this.rankEnabled);
      this.rankSize = Math.max(1, Math.min(20, var1.getInt("rank.size", this.rankSize)));
      this.rankNoData = var1.getString("rank.no-data", this.rankNoData);
      this.ledgerEnabled = var1.getBoolean("ledger.enabled", this.ledgerEnabled);
      this.ledgerKeepDays = Math.max(0, var1.getInt("ledger.keep-days", this.ledgerKeepDays));
      this.statsPublic = var1.getBoolean("stats.public", this.statsPublic);
      this.renderViewRange = (float)var1.getDouble("render.view-range", this.renderViewRange);
      this.renderKeepLoaded = var1.getBoolean("render.keep-loaded", this.renderKeepLoaded);
      this.pointsEnabled = var1.getBoolean("points.enabled", this.pointsEnabled);
      int var17 = var1.getInt("points.per", this.pointsPer);
      if (var17 < 1) {
         this.warnings.add("points.per=" + var17 + " 非法，已改回 10（消费 10 金币得 1 积分）");
         var17 = 10;
      }

      this.pointsPer = var17;
      this.prefix = var1.getString("msg.prefix", this.prefix);
      this.msgNoMoney = var1.getString("msg.no-money", this.msgNoMoney);
      this.msgSpinning = var1.getString("msg.spinning", this.msgSpinning);
      this.msgBusy = var1.getString("msg.busy", this.msgBusy);
      this.msgWin = var1.getString("msg.win", this.msgWin);
      this.msgLose = var1.getString("msg.lose", this.msgLose);
      this.msgTriple = var1.getString("msg.triple", this.msgTriple);
      this.msgPair = var1.getString("msg.pair", this.msgPair);
      ConfigurationSection var18 = var1.getConfigurationSection("symbols");
      if (var18 == null) {
         this.warnings.add("config.yml 里找不到 symbols 段，插件无法工作");
      } else {
         for (String var7 : var18.getKeys(false)) {
            ConfigurationSection var8 = var18.getConfigurationSection(var7);
            if (var8 == null) {
               this.warnings.add("symbols." + var7 + " 不是一段配置，已跳过");
            } else {
               Material var9 = this.material(var8.getString("material"), null, "symbols." + var7 + ".material", var2);
               if (var9 == null) {
                  this.warnings.add("symbols." + var7 + " 的 material 无法识别，已跳过该图案");
               } else {
                  int var10 = var8.getInt("weight", 0);
                  if (var10 <= 0) {
                     this.warnings.add("symbols." + var7 + " 的 weight <= 0，已跳过该图案");
                  } else {
                     double var11 = var8.getDouble("pair", 0.0);
                     double var13 = var8.getDouble("triple", 0.0);
                     if (var11 < 0.0 || var13 < 0.0) {
                        this.warnings.add("symbols." + var7 + " 赔率为负，已按 0 处理");
                        var11 = Math.max(0.0, var11);
                        var13 = Math.max(0.0, var13);
                     }

                     String var15 = var8.getString("name", var7);
                     int var16 = var8.getInt("face", defaultFace(var7, this.symbols.size()));
                     if (var16 < 0 || var16 >= 8) {
                        this.warnings.add("symbols." + var7 + ".face=" + var16 + " 超出 0..7，已改成 " + Math.floorMod(var16, 8));
                        var16 = Math.floorMod(var16, 8);
                     }

                     this.symbols.add(new SymbolDef(var7, var9, var15, var10, var11, var13, var16));
                  }
               }
            }
         }

         if (this.symbols.size() < 2) {
            this.warnings.add("有效图案少于 2 个（当前 " + this.symbols.size() + " 个），插件无法工作");
         } else {
            int[] var19 = new int[this.symbols.size()];
            double[] var20 = new double[this.symbols.size()];
            double[] var21 = new double[this.symbols.size()];

            for (int var22 = 0; var22 < this.symbols.size(); var22++) {
               SymbolDef var23 = this.symbols.get(var22);
               var19[var22] = var23.weight();
               var20[var22] = var23.pair();
               var21[var22] = var23.triple();
            }

            this.odds = new Odds(var19, var20, var21);
         }
      }
   }

   private static int defaultFace(String var0, int var1) {
      return switch (var0) {
         case "amethyst" -> 4;
         case "emerald" -> 7;
         case "gold" -> 2;
         case "diamond" -> 6;
         case "star" -> 1;
         case "dew" -> 3;
         case "fate" -> 0;
         default -> var1 % 8;
      };
   }

   private static double clamp(double var0, double var2, double var4) {
      return Double.isNaN(var0) ? var2 : Math.max(var2, Math.min(var4, var0));
   }

   private Material material(String var1, Material var2, String var3, Logger var4) {
      if (var1 != null && !var1.isBlank()) {
         Material var5 = Material.matchMaterial(var1.trim().toUpperCase());
         if (var5 != null && (var5.isItem() || var5.isBlock())) {
            return var5;
         }

         this.warnings.add(var3 + "=" + var1 + " 不是有效的材质名");
         return var2;
      } else {
         return var2;
      }
   }

   public String coloredLabel() {
      return ChatColor.translateAlternateColorCodes('&', this.label);
   }

   public String labelFor(Machine.Kind var1) {
      String var2 = switch (var1) {
         case WHEEL -> this.labelWheel;
         case DERBY -> this.labelDerby;
         case PLINKO -> this.labelPlinko;
         case ROULETTE -> this.labelRoulette;
         case BLACKJACK -> this.labelBlackjack;
         case POKER -> this.labelPoker;
         default -> this.label;
      };
      return ChatColor.translateAlternateColorCodes('&', var2);
   }

   public boolean ready() {
      return this.odds != null && !this.symbols.isEmpty();
   }
}
