package com.minevegascasino.plugin.i18n;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.configuration.InvalidConfigurationException;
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
        Map<String, String> messages = new HashMap<>(language.equals(ENGLISH) ? Bundled.ZH : Bundled.EN);
        messages.putAll(language.equals(ENGLISH) ? Bundled.EN : Bundled.ZH);
        if (!configured.equalsIgnoreCase(language)) {
            plugin.getLogger().warning(render(messages, "language.unsupported", configured, language));
        }
        for (String code : new String[]{CHINESE, ENGLISH}) {
            try {
                LanguageFiles.prepare(plugin.getDataFolder().toPath(), code, plugin.getConfig().getString("msg.prefix"));
            } catch (IOException | InvalidConfigurationException | RuntimeException ex) {
                plugin.getLogger().warning(render(messages, "language.read-error", code, ex.getMessage()));
            }
        }
        Map<String, String> overrides = new LinkedHashMap<>();
        for (String resource : LanguageFiles.resources(language)) {
            Path path = plugin.getDataFolder().toPath().resolve(resource);
            if (!Files.isRegularFile(path) || Files.isSymbolicLink(path)) continue;
            try {
                LanguageFiles.merge(overrides, LanguageFiles.readFile(path), resource);
            } catch (IOException | InvalidConfigurationException | RuntimeException ex) {
                plugin.getLogger().warning(render(messages, "language.read-error", resource, ex.getMessage()));
            }
        }
        messages.putAll(overrides);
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
        return value != null && (value.equals(Bundled.ZH.get(key)) || LanguageFiles.isStockDefault(CHINESE, key, value));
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


    private static Map<String, String> bundled(String language) {
        return LanguageFiles.bundled(language);
    }


    private static final class Template {
        static final Pattern POSITIONAL = Pattern.compile("\\{(\\d+)}");
        static final Pattern NAMED = Pattern.compile("\\{([^{}]+)}");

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
