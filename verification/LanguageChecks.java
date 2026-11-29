import com.minevegascasino.plugin.i18n.Msg;
import com.minevegascasino.plugin.i18n.Lang;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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
      System.out.println("LanguageChecks: " + english.size() + " bilingual keys and formatting checks passed");
   }

   private static Map<String, String> load(String language) throws Exception {
      String resource = "lang/" + language + ".yml";
      var stream = LanguageChecks.class.getClassLoader().getResourceAsStream(resource);
      require(stream != null, "Missing resource: " + resource);
      var config = new YamlConfiguration();
      try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
         config.load(reader);
      }
      var strings = new TreeMap<String, String>();
      config.getValues(true).forEach((key, value) -> {
         if (value instanceof String string) {
            strings.put(key, string);
         }
      });
      return strings;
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
