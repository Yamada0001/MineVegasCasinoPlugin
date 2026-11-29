package com.minevegascasino.plugin.i18n;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/** The server-wide language, published as an immutable snapshot on reload. */
public final class Lang {
    private static final String CHINESE = "zh_CN";
    private static final String ENGLISH = "en";
    private static volatile Map<String, String> active;

    private Lang() {}

    private static final class Bundled {
        static final Map<String, String> ZH = bundled(CHINESE);
        static final Map<String, String> EN = bundled(ENGLISH);
    }

    public static void load(JavaPlugin plugin) {
        String configured = plugin.getConfig().getString("language", CHINESE).trim();
        String language = ENGLISH.equalsIgnoreCase(configured) ? ENGLISH : CHINESE;
        Map<String, String> defaults = language.equals(ENGLISH) ? Bundled.EN : Bundled.ZH;
        Map<String, String> messages = new HashMap<>(language.equals(ENGLISH) ? Bundled.ZH : Bundled.EN);
        messages.putAll(defaults);
        if (!configured.equalsIgnoreCase(language)) {
            plugin.getLogger().warning(render(messages, "language.unsupported", configured, language));
        }

        // Export both languages for operators, but never overwrite their edited files.
        for (String code : new String[]{CHINESE, ENGLISH}) {
            String resource = resource(code);
            Path path = plugin.getDataFolder().toPath().resolve(resource);
            if (!Files.exists(path)) {
                try {
                    plugin.saveResource(resource, false);
                } catch (RuntimeException ex) {
                    plugin.getLogger().warning(render(messages, "language.read-error", resource, ex.getMessage()));
                }
            }
            if (!language.equals(code) || !Files.isRegularFile(path)) {
                continue;
            }
            try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                messages.putAll(read(reader));
            } catch (IOException | InvalidConfigurationException ex) {
                plugin.getLogger().warning(render(messages, "language.read-error", resource, ex.getMessage()));
            }
        }
        active = Map.copyOf(messages);
    }

    public static String text(String key, Object... arguments) {
        return render(current(), key, arguments);
    }

    public static boolean has(String key) {
        return current().containsKey(key);
    }

    /** Recognizes an old stock value without treating a translated or custom value as stock. */
    public static boolean isLegacyDefault(String key, String value) {
        return value != null && value.equals(Bundled.ZH.get(key));
    }

    public static String legacy(String key, String value, String fallback) {
        if (value != null && !isLegacyDefault(key, value)) {
            return value;
        }
        return has(key) ? text(key) : fallback;
    }

    public static String fill(String template, String... pairs) {
        if (template == null) {
            return "";
        }
        Map<String, String> values = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            values.putIfAbsent(String.valueOf(pairs[i]), pairs[i + 1] == null ? "" : pairs[i + 1]);
        }
        return Template.replace(template, Template.NAMED, values);
    }

    private static Map<String, String> current() {
        Map<String, String> snapshot = active;
        return snapshot == null ? Bundled.ZH : snapshot;
    }

    private static String render(Map<String, String> messages, String key, Object... arguments) {
        String template = messages.getOrDefault(key, key);
        if (arguments.length == 0) {
            return template;
        }
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i < arguments.length; i++) {
            values.put(Integer.toString(i), String.valueOf(arguments[i]));
        }
        return Template.replace(template, Template.POSITIONAL, values);
    }

    private static String resource(String language) {
        return "lang/" + language + ".yml";
    }

    private static Map<String, String> bundled(String language) {
        String resource = resource(language);
        try (InputStream stream = Lang.class.getClassLoader().getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IllegalStateException("Missing bundled resource: " + resource);
            }
            return Map.copyOf(read(new InputStreamReader(stream, StandardCharsets.UTF_8)));
        } catch (IOException | InvalidConfigurationException ex) {
            throw new IllegalStateException("Invalid bundled resource: " + resource, ex);
        }
    }

    private static Map<String, String> read(Reader reader) throws IOException, InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(reader);
        Map<String, String> result = new HashMap<>();
        yaml.getValues(true).forEach((key, value) -> {
            if (value instanceof String message) {
                result.put(key, message);
            }
        });
        return result;
    }

    private static final class Template {
        static final Pattern POSITIONAL = Pattern.compile("\\{(\\d+)\\}");
        static final Pattern NAMED = Pattern.compile("\\{([^{}]+)\\}");

        static String replace(String template, Pattern pattern, Map<String, String> values) {
            if (values.isEmpty()) {
                return template;
            }
            Matcher matcher = pattern.matcher(template);
            StringBuilder output = new StringBuilder();
            while (matcher.find()) {
                matcher.appendReplacement(output, Matcher.quoteReplacement(values.getOrDefault(matcher.group(1), matcher.group())));
            }
            return matcher.appendTail(output).toString();
        }
    }
}
