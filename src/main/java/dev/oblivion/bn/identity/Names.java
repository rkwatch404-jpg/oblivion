package dev.oblivion.bn.identity;

import dev.oblivion.bn.OblivionPlugin;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class Names {
    private static final List<String> STYLES = List.of("null", "random", "realistic", "custom");
    private static final String CHARS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_";
    private Names() { }
    public static List<String> styles() { return STYLES; }

    public static String generate(OblivionPlugin plugin, String style, Set<String> reserved) {
        if (!STYLES.contains(style)) throw new IllegalArgumentException("Unknown style: " + style);
        ThreadLocalRandom random = ThreadLocalRandom.current();
        List<String> custom = plugin.getConfig().getStringList("identity.custom");
        List<String> realistic = plugin.getConfig().getStringList("identity.realistic");
        List<String> prefixes = plugin.getConfig().getStringList("identity.prefixes");
        List<String> suffixes = plugin.getConfig().getStringList("identity.suffixes");
        for (int attempt = 0; attempt < 200; attempt++) {
            String name;
            switch (style) {
                case "null" -> {
                    String[] variants = {"null", "nulI", "nu11", "Null_", "1ull", "NulI", "_null", "nUll"};
                    name = variants[random.nextInt(variants.length)] + (attempt == 0 && random.nextBoolean() ? "" : random.nextInt(100000));
                }
                case "custom" -> {
                    if (custom.isEmpty()) throw new IllegalArgumentException("identity.custom is empty");
                    name = custom.get(random.nextInt(custom.size()));
                    if (attempt > 0) name = trim(name, 11) + "_" + random.nextInt(10000);
                }
                case "realistic" -> {
                    if (!realistic.isEmpty() && random.nextInt(3) == 0) name = realistic.get(random.nextInt(realistic.size()));
                    else {
                        String first = prefixes.isEmpty() ? "Night" : prefixes.get(random.nextInt(prefixes.size()));
                        String last = suffixes.isEmpty() ? "Fox" : suffixes.get(random.nextInt(suffixes.size()));
                        name = trim(first + last, 12) + (random.nextBoolean() ? "" : random.nextInt(999));
                    }
                }
                default -> {
                    StringBuilder builder = new StringBuilder();
                    for (int i = 0, length = random.nextInt(6, 14); i < length; i++) builder.append(CHARS.charAt(random.nextInt(CHARS.length())));
                    name = builder.toString();
                }
            }
            name = trim(name, 16);
            if (name.matches("[A-Za-z0-9_]{1,16}") && reserved.add(name.toLowerCase(Locale.ROOT))) return name;
        }
        String fallback;
        do { fallback = "n_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12); }
        while (!reserved.add(fallback.toLowerCase(Locale.ROOT)));
        return fallback;
    }

    private static String trim(String name, int size) { return name.substring(0, Math.min(size, name.length())); }
}
