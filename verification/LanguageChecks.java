import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.minevegascasino.plugin.command.HelpLinks;
import com.minevegascasino.plugin.command.SlotCommands;
import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.machine.Machine;
import com.minevegascasino.plugin.i18n.Lang;
import com.minevegascasino.plugin.i18n.LanguageFiles;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.bukkit.configuration.file.YamlConfiguration;

public final class LanguageChecks {
   private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]+)\\}");

   public static void main(String[] args) throws Exception {
      var english = load("en");
      var chinese = load("zh_CN");
      var differences = new TreeSet<>(english.keySet());
      differences.addAll(chinese.keySet());
      differences.removeIf(key -> english.containsKey(key) && chinese.containsKey(key));
      require(differences.isEmpty(), "Missing translations: " + differences);
      for (String key : english.keySet()) {
         require(placeholders(english.get(key)).equals(placeholders(chinese.get(key))), "Placeholder mismatch: " + key);
      }
      helpLayout(english);
      helpLayout(chinese);
      statusLabels(english, "Failed", "Warning", "Success", "Info");
      statusLabels(chinese, "失败", "警告", "成功", "提示");
      stockMigration("en", english);
      stockMigration("zh_CN", chinese);
      stockCache();
      require(english.size() > 700, "Unexpectedly small catalog");
      require(Lang.text("machine.label-wheel").equals(chinese.get("machine.label-wheel")), "Default language is not zh_CN");
      require(Lang.text("command.stats.player", "A{0}\\$").equals("A{0}\\$ 的赌场账"), "Positional argument was re-expanded");
      require(Lang.isLegacyDefault("machine.label-wheel", chinese.get("machine.label-wheel")), "Old config default not recognized");
      require(Lang.legacy("machine.label-wheel", "Custom name", "").equals("Custom name"), "Custom config override lost");
      require(Msg.fill("{a} {b}", "a", "{b}", "b", "keep").equals("{b} keep"), "Named argument was re-expanded");
      String[] many = new String[260];
      for (int i = 0; i < 130; i++) {
         many[2 * i] = "p" + i;
         many[2 * i + 1] = "value" + i;
      }
      require(Msg.fill("{p0}/{p129}/{unknown}", many).equals("value0/value129/{unknown}"), "Large named parameter list failed");
      System.out.println("LanguageChecks: " + english.size() + " bilingual keys, help/status styles, and exact stock migration checks passed");
   }

   private static void helpLayout(Map<String, String> catalog) {
      var access = new SlotCommands.Access(true, true, true, true);
      var entries = new ArrayList<>(HelpLinks.playerEntries(access));
      entries.addAll(HelpLinks.adminEntries(access, true));
      entries.addAll(HelpLinks.pointsEntries(access));
      for (HelpLinks.Entry entry : entries) {
         String value = catalog.get(entry.key());
         require(value != null, "Missing help: " + entry.key());
         require(value.startsWith(" &r&e/slot ") && value.endsWith("&r"), "Help command lacks explicit bright/reset scope: " + entry.key());
         require(!value.contains("&8") && !value.contains("&7") && !value.contains("   "), "Dark body or padded help columns: " + entry.key());
         require(width(Msg.plain(value)) <= 56, "Command line too long: " + entry.key() + " / " + value);
         String description = catalog.get(entry.key() + "-description");
         require(description != null, "Missing help description: " + entry.key());
         require(description.startsWith("&r&f") && description.endsWith("&r"), "Help description style leaks: " + entry.key());
         require(width(Msg.plain(description)) <= 64, "Hover description too long: " + entry.key());
      }
      for (String key : new String[]{"command.help.player", "command.help.admin", "command.help.points-admin", "command.help.details",
         "command.help.right-click", "command.help.spin", "command.admin.create-usage"}) {
         String value = catalog.get(key);
         require(value != null && value.contains("&r") && value.endsWith("&r"), "Help reset missing: " + key);
         require(width(Msg.plain(value)) <= 64, "Help instruction too long: " + key);
      }
      for (Machine.Kind kind : Machine.Kind.values()) {
         require(catalog.containsKey("machine.kind." + kind.key()), "Kind has no localized name: " + kind);
         require(SlotCommands.gameType(kind.key()) != null, "Advertised type is not accepted: " + kind);
      }
      require(!catalog.get("command.help.admin-create").contains("|"), "Create help hardcodes a type list");
      require(!catalog.get("command.admin.create-usage").contains("|"), "Create usage hardcodes a type list");
      require(!catalog.get("command.admin.machine-type").contains("slot, wheel"), "Invalid-type error hardcodes names");
      require(placeholders(catalog.get("game.common.bet-button")).equals(new ArrayList<>(java.util.List.of("0", "1"))), "Bet button placeholder contract changed");
      require(placeholders(catalog.get("game.common.bet-select")).equals(new ArrayList<>(java.util.List.of("0"))), "Bet selection placeholder contract changed");
      require(placeholders(catalog.get("game.common.bet-selected")).isEmpty(), "Bet selected label gained required parameters");
      require(catalog.get("game.common.bet-selected").startsWith("&r&a&l["), "Selected bet needs an explicit, bold text label");
   }

   private static void statusLabels(Map<String, String> catalog, String failed, String warning, String success, String info) {
      Map<String, java.util.List<String>> expected = Map.of(
         "&r&c[" + failed + "]&r&c ", java.util.List.of("command.denied.use", "command.denied.admin", "command.denied.points-write",
            "command.errors.machine-not-found", "command.errors.player-not-found", "command.admin.create-failed", "command.admin.config-unavailable",
            "command.bet.invalid", "command.points.invalid-amount", "command.report.reload.invalid", "messages.no-money",
            "game.common.refund-failed", "hardening.listeners.denied", "hardening.chat.failed", "service.plugin.play.charge-failed",
            "service.plugin.play.invalid-config", "service.plugin.play.refund-failed"),
         "&r&e[" + warning + "]&r&e ", java.util.List.of("messages.busy", "hardening.listeners.occupied", "hardening.listeners.round_occupied",
            "game.common.refund-ok", "hardening.chat.expired", "command.admin.occupied", "admin.factor.busy", "service.plugin.play.refunded"),
         "&r&a[" + success + "]&r&a ", java.util.List.of("command.bet.success", "command.points.granted", "command.points.taken", "command.points.set",
            "command.admin.created", "command.admin.removed", "admin.factor.updated", "command.report.reload.done", "command.report.entities.cleanup-done"),
         "&r&b[" + info + "]&r&f ", java.util.List.of("hardening.listeners.dealing", "hardening.listeners.not_turn", "hardening.listeners.result_pending",
            "hardening.listeners.round_over", "messages.spinning", "hardening.chat.cancelled", "hardening.chat.prompt")
      );
      expected.forEach((prefix, keys) -> keys.forEach(key -> {
         String value = catalog.get(key);
         require(value != null && value.startsWith(prefix) && value.endsWith("&r"), "Status label/color/reset mismatch: " + key);
         require(!value.contains("⚠") && !value.contains("▶"), "Status relies on decorative glyphs: " + key);
      }));
      for (String key : java.util.List.of("config.warning.currency-material-invalid", "config.warning.currency-model-invalid")) {
         require(catalog.get(key).startsWith("[" + warning + "]"), "Config fallback needs a readable plain logger label: " + key);
         require(placeholders(catalog.get(key)).equals(new ArrayList<>(java.util.List.of("0"))), "Currency warning argument changed: " + key);
         require(!catalog.get(key).contains("&"), "Logger warning contains chat formatting: " + key);
      }
   }

   private static int width(String text) {
      return text.codePoints().map(code -> code > 255 ? 2 : 1).sum();
   }

   private static void stockMigration(String code, Map<String, String> defaults) throws Exception {
      JsonObject fingerprints;
      try (var stream = LanguageChecks.class.getClassLoader().getResourceAsStream("lang/stock-defaults-7612177.json")) {
         require(stream != null, "Stock migration fingerprints are not packaged");
         fingerprints = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
      }
      require(fingerprints.get("schema").getAsInt() == 1, "Unexpected stock migration schema");
      require(fingerprints.get("source").getAsString().equals("76121770a12fb875c8c8c4600f0c522c402ceda4"), "Stock migration source changed");
      JsonObject hashes = fingerprints.getAsJsonObject("languages").getAsJsonObject(code);
      for (var entry : hashes.entrySet()) {
         require(entry.getValue().getAsString().matches("[0-9a-f]{64}"), "Malformed stock fingerprint: " + entry.getKey());
         require(defaults.containsKey(entry.getKey()), "Stock migration has no current default: " + entry.getKey());
         require(!sha256(defaults.get(entry.getKey())).equals(entry.getValue().getAsString()), "Fingerprint includes unchanged text: " + entry.getKey());
      }
      Map<String, String> stock = oldStock(code);
      if (code.equals("zh_CN")) {
         for (String key : java.util.List.of("messages.no-money", "messages.spinning", "messages.busy")) {
            String oldValue = stock.get(key);
            require(Lang.isLegacyDefault(key, oldValue), "Legacy config stock is not recognized: " + key);
            require(Lang.legacy(key, oldValue, "fallback").equals(defaults.get(key)), "Legacy config stock overrides new status text: " + key);
            for (String custom : java.util.List.of(" " + oldValue, oldValue + " ", oldValue.replace("&", "§"), "&dCustom " + oldValue)) {
               require(!Lang.isLegacyDefault(key, custom), "Near-match config text was treated as stock: " + key);
               require(Lang.legacy(key, custom, "fallback").equals(custom), "Near-match or custom config text changed: " + key);
            }
         }
         require(!LanguageFiles.isStockDefault("zh_CN", "unrecognized.key", stock.get("messages.busy")), "Stock recognition ignored the key");
         require(!LanguageFiles.isStockDefault("en", "messages.busy", stock.get("messages.busy")), "Stock recognition ignored the language");
         require(!Lang.isLegacyDefault("messages.busy", null), "Null config text is not a stock value");
      }
      stock.forEach((key, value) -> {
         try { require(hashes.has(key) && hashes.get(key).getAsString().equals(sha256(value)), "Old stock fixture is not authenticated: " + key); }
         catch (java.security.NoSuchAlgorithmException ex) { throw new AssertionError(ex); }
      });
      Path root = Files.createTempDirectory("casino-language-upgrade-");
      try {
         Path modular = root.resolve("modular");
         Map<String, Map<String, String>> modules = new LinkedHashMap<>();
         stock.forEach((key, value) -> modules.computeIfAbsent(LanguageFiles.module(key), unused -> new LinkedHashMap<>()).put(key, value));
         String nearMatch = code.equals("en") ? "&cThe bet must be a whole number. " : "&c注额必须是整数。 ";
         modules.get("commands.yml").put("command.bet.invalid", nearMatch);
         modules.get("commands.yml").put("command.help.bet", "&dMy private bet instructions");
         Map<String, byte[]> originals = new LinkedHashMap<>();
         for (var module : modules.entrySet()) {
            module.getValue().put("verification.custom." + module.getKey().replace('/', '.').replace(".yml", ""), "&dUnchanged {0} custom text");
            Path file = modular.resolve("lang/" + code + "/" + module.getKey());
            writeFixture(file, module.getValue());
            originals.put(module.getKey(), Files.readAllBytes(file));
         }
         Path customOnly = modular.resolve("lang/" + code + "/games/slot.yml");
         writeFixture(customOnly, Map.of("game.slot.name", "&dPrivate slot title"));
         byte[] customOnlyBytes = Files.readAllBytes(customOnly);
         LanguageFiles.prepare(modular, code, null);
         for (var module : modules.entrySet()) {
            Path file = modular.resolve("lang/" + code + "/" + module.getKey());
            Map<String, String> migrated = LanguageFiles.readFile(file);
            for (String key : module.getValue().keySet()) {
               require(migrated.get(key).equals(stock.containsKey(key) ? defaults.get(key) : module.getValue().get(key)), "Migration changed a custom value or missed old stock: " + key);
            }
            require(Files.readString(file).contains("keep administrator note"), "Migration removed administrator comments: " + module.getKey());
            Path backup = file.resolveSibling(file.getFileName() + ".pre-stock-7612177.bak");
            require(java.util.Arrays.equals(originals.get(module.getKey()), Files.readAllBytes(backup)), "Stock backup is not the exact pre-upgrade file: " + module.getKey());
         }
         require(java.util.Arrays.equals(customOnlyBytes, Files.readAllBytes(customOnly)), "Custom-only module was rewritten");
         require(!Files.exists(customOnly.resolveSibling("slot.yml.pre-stock-7612177.bak")), "Custom-only module was backed up unnecessarily");
         Map<String, String> commandValues = LanguageFiles.readFile(modular.resolve("lang/" + code + "/commands.yml"));
         require(commandValues.get("command.bet.invalid").equals(nearMatch), "A near-match customization was treated as stock");
         require(!commandValues.containsKey("command.help.types") && defaults.containsKey("command.help.types"), "Missing new keys must continue to use bundled fallback");
         Map<Path, byte[]> once = new LinkedHashMap<>();
         try (var files = Files.walk(modular)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) once.put(file, Files.readAllBytes(file));
         }
         LanguageFiles.prepare(modular, code, null);
         for (var file : once.entrySet()) require(java.util.Arrays.equals(file.getValue(), Files.readAllBytes(file.getKey())), "Repeated startup rewrites language or backup files");
         Path common = modular.resolve("lang/" + code + "/common.yml");
         var customized = new YamlConfiguration();
         customized.load(common.toFile());
         customized.set("game.common.bet-selected", "&dMy private selected label");
         Files.writeString(common, customized.saveToString(), StandardCharsets.UTF_8);
         LanguageFiles.prepare(modular, code, null);
         require(LanguageFiles.readFile(common).get("game.common.bet-selected").equals("&dMy private selected label"), "Post-upgrade custom text was overwritten");
         require(java.util.Arrays.equals(originals.get("common.yml"), Files.readAllBytes(common.resolveSibling("common.yml.pre-stock-7612177.bak"))), "One-time backup was replaced");

         Path legacy = root.resolve("legacy");
         Path legacyMain = legacy.resolve("lang/" + code + ".yml");
         writeFixture(legacyMain, Map.of("messages.prefix", "&dPrivate prefix", "game.common.bet-selected", stock.get("game.common.bet-selected"), "command.help.bet", "&dPrivate legacy help"));
         byte[] legacyBytes = Files.readAllBytes(legacyMain);
         LanguageFiles.prepare(legacy, code, null);
         require(LanguageFiles.readFile(legacy.resolve("lang/" + code + "/common.yml")).get("game.common.bet-selected").equals(defaults.get("game.common.bet-selected")), "Legacy main stock text was copied over new defaults");
         require(LanguageFiles.readFile(legacy.resolve("lang/" + code + "/commands.yml")).get("command.help.bet").equals("&dPrivate legacy help"), "Legacy customization was not preserved");
         require(LanguageFiles.readFile(legacyMain).get("messages.prefix").equals("&dPrivate prefix"), "Legacy prefix was changed");
         require(java.util.Arrays.equals(legacyBytes, Files.readAllBytes(legacyMain.resolveSibling(code + ".yml.pre-modules.bak"))), "Legacy main backup was not preserved");

         Path fresh = root.resolve("fresh");
         LanguageFiles.prepare(fresh, code, null);
         require(LanguageFiles.readFile(fresh.resolve("lang/" + code + "/commands.yml")).get("command.help.admin-create").equals(defaults.get("command.help.admin-create")), "Fresh installation uses old help");
         try (var files = Files.walk(fresh)) { require(files.noneMatch(file -> file.toString().endsWith(".pre-stock-7612177.bak")), "Fresh installation needs no stock backups"); }

         Path obstructed = root.resolve("backup-obstructed");
         Path blockedFile = obstructed.resolve("lang/" + code + "/commands.yml");
         writeFixture(blockedFile, Map.of("command.help.admin-create", stock.get("command.help.admin-create")));
         byte[] blockedBytes = Files.readAllBytes(blockedFile);
         Files.createDirectory(blockedFile.resolveSibling("commands.yml.pre-stock-7612177.bak"));
         boolean refused = false;
         try { LanguageFiles.prepare(obstructed, code, null); }
         catch (java.io.IOException expected) { refused = true; }
         require(refused && java.util.Arrays.equals(blockedBytes, Files.readAllBytes(blockedFile)), "Backup failure must leave the original module untouched");

         Path malformed = root.resolve("malformed");
         Path malformedFile = malformed.resolve("lang/" + code + "/commands.yml");
         Files.createDirectories(malformedFile.getParent());
         Files.writeString(malformedFile, "command: [unterminated", StandardCharsets.UTF_8);
         boolean invalid = false;
         try { LanguageFiles.prepare(malformed, code, null); }
         catch (org.bukkit.configuration.InvalidConfigurationException expected) { invalid = true; }
         require(invalid && Files.readString(malformedFile).equals("command: [unterminated"), "Malformed user YAML must not be repaired or overwritten");
      } finally {
         try (var files = Files.walk(root)) {
            for (Path file : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(file);
         }
      }
   }

   private static void stockCache() throws Exception {
      var lookup = LanguageFiles.class.getDeclaredMethod("stockHashes", String.class);
      lookup.setAccessible(true);
      for (String code : List.of("en", "zh_CN")) {
         Object first = lookup.invoke(null, code);
         require(first == lookup.invoke(null, code), "Legacy item labels repeatedly reparse the packaged stock JSON");
         try {
            ((Map<?, ?>) first).clear();
            throw new AssertionError("Cached language fingerprints are mutable");
         } catch (UnsupportedOperationException expected) { /* Immutable per-classloader snapshot. */ }
      }
      require(!LanguageFiles.isStockDefault(null, "messages.no-money", "custom"), "Missing language code must preserve custom text");
      require(!LanguageFiles.isStockDefault("missing", "messages.no-money", "custom"), "Unknown language code must preserve custom text");
   }
   private static Map<String, String> oldStock(String code) {
      if (code.equals("en")) return Map.of(
         "command.help.admin-create", "  &7/slot 管理 创建 <name> [slot|wheel|derby|plinko|roulette|blackjack|poker|sicbo|mines|scratch|pressdice|memory|voyage]",
         "command.admin.create-usage", "&eUsage: &7/slot 管理 创建 <name> [slot|wheel|derby|plinko|roulette|blackjack|poker|sicbo|mines|scratch|pressdice|memory|voyage]",
         "game.common.bet-selected", "&a▶ Current bet",
         "service.plugin.play.no-permission", "&cYou do not have permission to use casino machines.",
         "hardening.editor.source_missing", "&cPut the item in your cursor or main hand first.",
         "hardening.editor.save_failed", "&cThe change could not be written to disk. Check the console.",
         "game.arcade.busy", "&cThis machine has an active game. Please try again later.");
      return Map.of(
         "command.help.admin-create", "  &7/slot 管理 创建 <名称> [老虎机|财富轮盘|鸭子赛跑|弹珠机|轮盘赌桌|二十一点|扑克桌|皇家骰宝|金库雷阵|豪运刮金|骰王争霸|王牌配对|赌城航线]",
         "command.admin.create-usage", "&e用法：&7/slot 管理 创建 <名称> [老虎机|财富轮盘|鸭子赛跑|弹珠机|轮盘赌桌|二十一点|扑克桌|皇家骰宝|金库雷阵|豪运刮金|骰王争霸|王牌配对|赌城航线]",
         "game.common.bet-selected", "&a▶ 当前注额",
         "service.plugin.play.no-permission", "&c你没有使用赌场机器的权限。",
         "hardening.editor.source_missing", "&c请先把物品放在光标上或主手。",
         "hardening.editor.save_failed", "&c改动未能写入文件，请查看控制台。",
         "game.arcade.busy", "&c这台机器正在对局，请稍后再来。",
         "messages.no-money", "&c金币不够，这一摇要 &e{bet} &c金币。",
         "messages.spinning", "&e这台机器正在转动，稍等这一摇结束。",
         "messages.busy", "&e你手上还有一摇没结算完。");
   }

   private static void writeFixture(Path file, Map<String, String> values) throws java.io.IOException {
      var yaml = new YamlConfiguration();
      values.forEach(yaml::set);
      Files.createDirectories(file.getParent());
      Files.writeString(file, "# keep administrator note\n" + yaml.saveToString(), StandardCharsets.UTF_8);
   }

   private static String sha256(String value) throws java.security.NoSuchAlgorithmException {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
   }

   private static Map<String, String> load(String language) {
      return com.minevegascasino.plugin.i18n.LanguageFiles.bundled(language);
   }

   private static ArrayList<String> placeholders(String message) {
      var placeholders = new ArrayList<String>();
      PLACEHOLDER.matcher(message).results().forEach(match -> placeholders.add(match.group(1)));
      placeholders.sort(String::compareTo);
      return placeholders;
   }

   private static void require(boolean value, String message) {
      if (!value) {
         throw new AssertionError(message);
      }
   }
}
