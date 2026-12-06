package com.minevegascasino.plugin.config;

import com.minevegascasino.plugin.games.slot.Odds;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.machine.Machine;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.logging.Logger;
import com.minevegascasino.plugin.i18n.Msg;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

public final class SlotConfig {
   /** Immutable presentation settings; never used to identify or debit actual currency. */
   public record CurrencyIcon(Material material, String modelId) {
      public static final CurrencyIcon VANILLA = new CurrencyIcon(Material.GOLD_NUGGET, "");
   }

   public CurrencyIcon currencyIcon = CurrencyIcon.VANILLA;
   public Map<Integer, CurrencyIcon> betIcons = Map.of();
   public CurrencyIcon dealIcon = CurrencyIcon.VANILLA;
   public List<CurrencyIcon> sicboIcons = List.of(
      new CurrencyIcon(Material.YELLOW_DYE, ""),
      new CurrencyIcon(Material.LIGHT_BLUE_DYE, ""),
      new CurrencyIcon(Material.LIME_DYE, ""));

   public CurrencyIcon betIcon(int amount) {
      return this.betIcons.getOrDefault(amount, this.currencyIcon);
   }

   public String label;
   public String labelWheel;
   public String labelDerby;
   public String labelPlinko;
   public String labelRoulette;
   public String labelBlackjack;
   public String labelPoker;
   public int wheelDivisor = 4;
   public int derbyChampion = 270;
   public int derbySecond = 30;
   public List<Integer> tiers = new ArrayList<>(List.of(10, 50, 100, 500, 1000));
   public int defaultBet = 50;
   public double broadcastMin = 5.0;
   public long broadcastMinPay = 0L;
   public String prefix;
   public String msgNoMoney;
   public String msgSpinning;
   public String msgBusy;
   public String msgWin;
   public String msgLose;
   public String msgTriple;
   public String msgPair;
   public final List<SymbolDef> symbols = new ArrayList<>();
   public Odds odds;
   public final List<String> warnings = new ArrayList<>();
   public boolean rankEnabled = true;
   public int rankSize = 10;
   public String rankNoData;
   public boolean ledgerEnabled = true;
   public int ledgerKeepDays = 60;
   public float renderViewRange = 1.0F;
   public boolean renderKeepLoaded = true;
   public boolean statsPublic = false;
   public boolean pointsEnabled = true;
   public int pointsPer = 10;
   public int pokerTurnSeconds = 45;

   public void load(FileConfiguration var1, Logger var2) {
      this.odds = null;
      this.warnings.clear();
      this.symbols.clear();
      this.label = Lang.legacy("machine.label", var1.getString("machine.label"), "");
      this.labelWheel = Lang.legacy("machine.label-wheel", var1.getString("machine.label-wheel"), "");
      this.labelDerby = Lang.legacy("machine.label-derby", var1.getString("machine.label-derby"), "");
      this.labelPlinko = Lang.legacy("machine.label-plinko", var1.getString("machine.label-plinko"), "");
      this.labelRoulette = Lang.legacy("machine.label-roulette", var1.getString("machine.label-roulette"), "");
      this.labelBlackjack = Lang.legacy("machine.label-blackjack", var1.getString("machine.label-blackjack"), "");
      this.labelPoker = Lang.legacy("machine.label-poker", var1.getString("machine.label-poker"), "");
      this.wheelDivisor = var1.getInt("wheel.divisor", this.wheelDivisor);
      if (this.wheelDivisor < 1) {
         this.warnings.add(Lang.text("config.warning.wheel-divisor-invalid", this.wheelDivisor));
         this.wheelDivisor = 4;
      } else if (this.wheelDivisor != 4) {
         this.warnings.add(Lang.text("config.warning.wheel-divisor-mismatch", this.wheelDivisor, String.format(java.util.Locale.ROOT, "%.2f", 20.0 / this.wheelDivisor)));
      }

      this.derbyChampion = Math.max(0, var1.getInt("derby.champion-percent", this.derbyChampion));
      this.derbySecond = Math.max(0, var1.getInt("derby.second-percent", this.derbySecond));
      LinkedHashSet<Integer> var3 = new LinkedHashSet<>();

      for (int var5 : var1.getIntegerList("bet.tiers")) {
         if (var5 > 0) {
            var3.add(var5);
         } else {
            this.warnings.add(Lang.text("config.warning.tier-not-positive", var5));
         }
      }

      if (var3.isEmpty()) {
         this.warnings.add(Lang.text("config.warning.tiers-empty"));
         var3.addAll(List.of(10, 50, 100, 500, 1000));
      }

      this.tiers = new ArrayList<>(var3);
      if (this.tiers.size() > 8) {
         this.warnings.add(Lang.text("config.warning.tiers-gui-limit", this.tiers.size()));
      }

      this.defaultBet = var1.getInt("bet.default", this.defaultBet);
      if (!this.tiers.contains(this.defaultBet)) {
         this.warnings.add(Lang.text("config.warning.default-tier", this.defaultBet, this.tiers.getFirst()));
         this.defaultBet = this.tiers.getFirst();
      }

      this.loadGuiIcons(var1, Material::isItem);
      this.broadcastMin = Math.max(0.0, var1.getDouble("broadcast.min-multiplier", this.broadcastMin));
      this.broadcastMinPay = Math.max(0L, var1.getLong("broadcast.min-payout", this.broadcastMinPay));
      this.rankEnabled = var1.getBoolean("rank.enabled", this.rankEnabled);
      this.rankSize = Math.clamp(var1.getInt("rank.size", this.rankSize), 1, 20);
      this.rankNoData = Lang.legacy("rank.no-data", var1.getString("rank.no-data"), "");
      this.ledgerEnabled = var1.getBoolean("ledger.enabled", this.ledgerEnabled);
      this.ledgerKeepDays = Math.max(0, var1.getInt("ledger.keep-days", this.ledgerKeepDays));
      this.statsPublic = var1.getBoolean("stats.public", this.statsPublic);
      this.renderViewRange = (float)var1.getDouble("render.view-range", this.renderViewRange);
      this.renderKeepLoaded = var1.getBoolean("render.keep-loaded", this.renderKeepLoaded);
      this.pointsEnabled = var1.getBoolean("points.enabled", this.pointsEnabled);
      this.pokerTurnSeconds = Math.clamp(var1.getInt("poker.turn-seconds", this.pokerTurnSeconds), 15, 300);
      int var17 = var1.getInt("points.per", this.pointsPer);
      if (var17 < 1) {
         this.warnings.add(Lang.text("config.warning.points-rate", var17));
         var17 = 10;
      }

      this.pointsPer = var17;
      this.prefix = Lang.text("messages.prefix");
      this.msgNoMoney = Lang.legacy("messages.no-money", var1.getString("msg.no-money"), "");
      this.msgSpinning = Lang.legacy("messages.spinning", var1.getString("msg.spinning"), "");
      this.msgBusy = Lang.legacy("messages.busy", var1.getString("msg.busy"), "");
      this.msgWin = Lang.legacy("messages.win", var1.getString("msg.win"), "");
      this.msgLose = Lang.legacy("messages.lose", var1.getString("msg.lose"), "");
      this.msgTriple = Lang.legacy("messages.triple", var1.getString("msg.triple"), "");
      this.msgPair = Lang.legacy("messages.pair", var1.getString("msg.pair"), "");
      ConfigurationSection var18 = var1.getConfigurationSection("symbols");
      if (var18 == null) {
         this.warnings.add(Lang.text("config.warning.missing-symbols"));
      } else {
         for (String var7 : var18.getKeys(false)) {
            ConfigurationSection var8 = var18.getConfigurationSection(var7);
            if (var8 == null) {
               this.warnings.add(Lang.text("config.warning.symbol-section", var7));
            } else {
               Material var9 = this.material(var8.getString("material"), null, "symbols." + var7 + ".material", var2);
               if (var9 == null) {
                  this.warnings.add(Lang.text("config.warning.symbol-material", var7));
               } else {
                  int var10 = var8.getInt("weight", 0);
                  if (var10 <= 0) {
                     this.warnings.add(Lang.text("config.warning.symbol-weight", var7));
                  } else {
                     double var11 = var8.getDouble("pair", 0.0);
                     double var13 = var8.getDouble("triple", 0.0);
                     if (!Double.isFinite(var11) || var11 < 0.0 || !Double.isFinite(var13) || var13 < 0.0) {
                        this.warnings.add(Lang.text("config.warning.symbol-payout", var7));
                        var11 = Double.isFinite(var11) ? Math.max(0.0, var11) : 0.0;
                        var13 = Double.isFinite(var13) ? Math.max(0.0, var13) : 0.0;
                     }

                     String var15 = Lang.legacy("symbols." + var7, var8.getString("name"), var7);
                     int var16 = var8.getInt("face", defaultFace(var7, this.symbols.size()));
                     if (var16 < 0 || var16 >= 8) {
                        this.warnings.add(Lang.text("config.warning.symbol-face", var7, var16, Math.floorMod(var16, 8)));
                        var16 = Math.floorMod(var16, 8);
                     }

                     this.symbols.add(new SymbolDef(var7, var9, var15, var10, var11, var13, var16));
                  }
               }
            }
         }

         if (this.symbols.size() < 2) {
            this.warnings.add(Lang.text("config.warning.too-few-symbols", this.symbols.size()));
         } else {
            long totalWeight = this.symbols.stream().mapToLong(SymbolDef::weight).sum();
            if (totalWeight > Integer.MAX_VALUE) {
               this.warnings.add(Lang.text("config.warning.symbol-total-weight", Integer.MAX_VALUE));
               return;
            }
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

   private CurrencyIcon loadCurrencyIcon(FileConfiguration config) {
      return this.loadCurrencyIcon(config, Material::isItem);
   }

   // Paper resolves item capabilities through its live registry; keep parsing independently testable.
   private CurrencyIcon loadCurrencyIcon(FileConfiguration config, java.util.function.Predicate<Material> isItem) {
      return this.loadGuiIcon(config, "gui.currency-item", CurrencyIcon.VANILLA, isItem);
   }

   private void loadGuiIcons(FileConfiguration config, java.util.function.Predicate<Material> isItem) {
      this.currencyIcon = this.loadCurrencyIcon(config, isItem);
      Map<Integer, CurrencyIcon> bets = new LinkedHashMap<>();
      // JavaPlugin attaches bundled defaults on reload: absent user keys must not opt into new examples.
      ConfigurationSection section = config.contains("gui.bet-items", true) ? config.getConfigurationSection("gui.bet-items") : null;
      if (section != null) {
         for (String key : section.getKeys(false)) {
            if (!config.contains("gui.bet-items." + key, true)) continue;
            int amount;
            try {
               if (!key.matches("[1-9][0-9]*")) throw new NumberFormatException();
               amount = Integer.parseInt(key);
            } catch (NumberFormatException invalidAmount) {
               this.warnings.add(Lang.text("config.warning.bet-icon-amount-invalid", key));
               continue;
            }
            bets.put(amount, this.loadGuiIcon(config, "gui.bet-items." + key, this.currencyIcon, isItem));
         }
      } else if (config.contains("gui.bet-items", true)) {
         this.warnings.add(Lang.text("config.warning.gui-icon-section-invalid", "gui.bet-items"));
      }
      this.betIcons = Map.copyOf(bets);
      this.dealIcon = this.loadGuiIcon(config, "gui.deal-item", this.currencyIcon, isItem);
      this.sicboIcons = List.of(
         this.loadGuiIcon(config, "gui.sicbo-items.small", new CurrencyIcon(Material.YELLOW_DYE, ""), isItem),
         this.loadGuiIcon(config, "gui.sicbo-items.big", new CurrencyIcon(Material.LIGHT_BLUE_DYE, ""), isItem),
         this.loadGuiIcon(config, "gui.sicbo-items.triple", new CurrencyIcon(Material.LIME_DYE, ""), isItem));
   }

   private CurrencyIcon loadGuiIcon(FileConfiguration config, String path, CurrencyIcon fallback,
                                    java.util.function.Predicate<Material> isItem) {
      if (!config.contains(path, true)) return fallback;
      if (!config.isConfigurationSection(path)) {
         this.warnings.add(Lang.text("config.warning.gui-icon-section-invalid", path));
         return fallback;
      }
      String materialName = config.contains(path + ".material", true)
         ? config.getString(path + ".material", fallback.material().name()) : fallback.material().name();
      Material material = Material.matchMaterial(materialName.trim());
      if (material == null || material.isLegacy() || material == Material.AIR || material == Material.CAVE_AIR
            || material == Material.VOID_AIR || !isItem.test(material)) {
         this.warnings.add(path.equals("gui.currency-item")
            ? Lang.text("config.warning.currency-material-invalid", materialName)
            : Lang.text("config.warning.gui-icon-material-invalid", path, materialName, fallback.material().name()));
         material = fallback.material();
      }
      // An explicitly configured icon never inherits the global model, even when material falls back.
      String modelId = config.contains(path + ".item-model", true)
         ? config.getString(path + ".item-model", "").trim() : "";
      if (!modelId.isEmpty() && !modelId.matches("[a-z0-9_.-]+:[a-z0-9/._-]+")) {
         this.warnings.add(path.equals("gui.currency-item")
            ? Lang.text("config.warning.currency-model-invalid", modelId)
            : Lang.text("config.warning.gui-icon-model-invalid", path, modelId));
         modelId = "";
      }
      return new CurrencyIcon(material, modelId);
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
      return Double.isNaN(var0) ? var2 : Math.clamp(var0, var2, var4);
   }

   private Material material(String name, Material fallback, String path, Logger logger) {
      if (name != null && !name.isBlank()) {
         Material material = Material.matchMaterial(name.trim().toUpperCase(java.util.Locale.ROOT));
         if (material != null && (material.isItem() || material.isBlock())) {
            return material;
         }
         this.warnings.add(Lang.text("config.warning.invalid-material", path, name));
      }
      return fallback;
   }

   public String coloredLabel() {
      return Msg.c(this.label);
   }

   public String labelFor(Machine.Kind var1) {
      String var2 = switch (var1) {
         case WHEEL -> this.labelWheel;
         case DERBY -> this.labelDerby;
         case PLINKO -> this.labelPlinko;
         case ROULETTE -> this.labelRoulette;
         case BLACKJACK -> this.labelBlackjack;
         case POKER -> this.labelPoker;
         case SICBO, MINES, SCRATCH, PRESSDICE, MEMORY, VOYAGE -> Lang.text("machine.label-" + var1.key());
         default -> this.label;
      };
      return Msg.c(var2);
   }

   public boolean ready() {
      return this.odds != null && !this.symbols.isEmpty();
   }
}
