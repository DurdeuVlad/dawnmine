package com.dwurdy.dawnmine.paper;

import java.io.File;
import java.io.IOException;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Every rule a server owner can change, in {@code plugins/Dawnmine/config.yml} and with
 * {@code /dawnmine config}. Names, values and defaults are the mod's, so a guide for one fits the other.
 */
final class Settings {
    /** When a change is felt. */
    enum Timing {
        NOW("It applies immediately."),
        NEXT_RESET("It applies to the next scheduled reset."),
        NEXT_RUN("It applies from the next run, so the open mine stays as it is."),
        RESTART("It applies after a server restart.");

        final String text;

        Timing(String text) {
            this.text = text;
        }
    }

    /** Turns what an admin typed, or the file holds, into a value; an exception's message says what is wrong. */
    private interface Reader {
        Object read(String raw);
    }

    /** {@code allowed} is shown to admins; {@code entry} is set for lists and reads one entry. */
    record Key(String name, Object standard, String allowed, String doc, Timing timing,
               Reader reader, Reader entry, int maxEntries) {
        boolean isList() {
            return entry != null;
        }
    }

    private static final Map<String, Key> KEYS = new LinkedHashMap<>();

    static {
        flag("autoSetup", false, "create the mine by itself in a world that has none", Timing.RESTART);
        flag("joinHint", true, "tell each player once how to get to the open mine", Timing.NOW);
        number("resetHour", 6, 0, 23, "local hour of the daily reset", Timing.NEXT_RESET);
        number("resetMinute", 0, 0, 59, "local minute of the daily reset", Timing.NEXT_RESET);
        add(new Key("resetTimeZone", "server", "a time zone like Europe/Bucharest, or 'server' for the machine's own",
                "time zone used for the reset clock", Timing.NEXT_RESET, Settings::zone, null, 0));
        number("resetEveryDays", 1, 1, 30, "days from one scheduled reset to the next", Timing.NEXT_RESET);
        list("resetWarningMinutes", List.of(15, 5, 1), "numbers from 1 to 720, at most 8 of them",
                "minutes before the reset when players in the mine are warned", Timing.NEXT_RESET,
                raw -> whole(raw, 1, 720), 8);
        add(new Key("pvp", "off", "off, all, or layers: upper, middle, chaos, nether (several with commas)",
                "where players can fight each other; never in the hub, at checkpoints or at the surface exit",
                Timing.NOW, Settings::pvp, null, 0));
        number("pvpTravelLockSeconds", 10, 0, 300,
                "seconds after a hit between players in which neither can leave or travel", Timing.NOW);
        list("breakableBlocks", List.of(), "blocks like minecraft:cobblestone",
                "blocks players can break besides the mine's ores; they are back after the next reset", Timing.NOW,
                Settings::block, 500);
        list("placeableBlocks", List.of("minecraft:torch", "minecraft:soul_torch", "minecraft:ladder"),
                "blocks like minecraft:cobblestone", "blocks players can place; gone after the next reset", Timing.NOW,
                Settings::block, 500);
        flag("allowHazardItems", false, "players can use buckets, flint and steel, spawn eggs, minecarts and end "
                + "crystals in the mine", Timing.NOW);
        flag("explosionsBreakBlocks", false, "creepers and other explosions break the mine's blocks", Timing.NOW);
        flag("mobsBreakBlocks", false, "monsters can change blocks and pick up items in the mine", Timing.NOW);
        choice("checkpointTravel", "discovered", List.of("discovered", "all", "off"),
                "travel to checkpoints somebody found today, to all of them, or to none", Timing.NOW);
        number("dispatchRows", 6, 1, 6, "rows of the private storage; stacks in lost rows are kept", Timing.NOW);
        flag("foremanBoss", true, "one boss per run in the deepest layer", Timing.NOW);
        number("foremanHealth", 300, 20, 1024, "the Foreman's health against one player", Timing.NOW);
        number("foremanHealthPerPlayer", 150, 0, 1024, "health he gains with every further player", Timing.NOW);
        number("foremanMaxHealth", 1000, 20, 1024, "the most health he can have", Timing.NOW);
        number("foremanDamagePercent", 100, 0, 1000, "how hard he hits, in percent", Timing.NOW);
        number("foremanCrew", 6, 0, 20, "the most miners he calls at a time", Timing.NOW);
        list("structureSites", List.of(Mineshafts.ID + "=5"), Mineshafts.ID + "=<0 to 32>",
                "how many mineshafts a mine has; the structures of other mods exist only in the Dawnmine mod",
                Timing.NEXT_RUN, Settings::structure, 1);
        number("mineRegionRadiusChunks", 64, 64, 96, "radius of the mine in chunks", Timing.NEXT_RUN);
    }

    private final DawnminePlugin plugin;
    private final File file;
    private final Map<String, Object> values = new LinkedHashMap<>();

    Settings(DawnminePlugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "config.yml");
        load();
    }

    /** Reads the file and writes it back, so new settings and their explanations always show up in it. */
    void load() {
        YamlConfiguration in = YamlConfiguration.loadConfiguration(file);
        for (Key key : KEYS.values()) {
            Object value = key.standard();
            if (in.contains(key.name())) {
                try {
                    value = key.isList() ? entries(key, in.getStringList(key.name()))
                            : key.reader().read(String.valueOf(in.get(key.name())));
                } catch (IllegalArgumentException e) {
                    plugin.getSLF4JLogger().warn("config.yml: {}: {}. Using {} instead.", key.name(), e.getMessage(),
                            show(value));
                }
            }
            values.put(key.name(), value);
        }
        save();
    }

    private void save() {
        YamlConfiguration out = new YamlConfiguration();
        out.options().setHeader(List.of("Dawnmine settings. Also in game: /dawnmine config",
                "After editing this file by hand, run /dawnmine config reload."));
        for (Key key : KEYS.values()) {
            out.set(key.name(), values.get(key.name()));
            out.setComments(key.name(), java.util.Arrays.asList(null, key.doc() + ".",
                    "Allowed: " + key.allowed() + ". Default: " + show(key.standard()) + ". " + key.timing().text));
        }
        try {
            out.save(file);
        } catch (IOException e) {
            plugin.getSLF4JLogger().error("The settings could not be saved to {}", file, e);
        }
    }

    static List<String> names() {
        return List.copyOf(KEYS.keySet());
    }

    /** The setting of this name, in any capitals, or null. */
    static Key find(String name) {
        return KEYS.values().stream().filter(key -> key.name().equalsIgnoreCase(name)).findFirst().orElse(null);
    }

    String shown(Key key) {
        return show(values.get(key.name()));
    }

    void set(Key key, String raw) {
        Object value = key.isList()
                ? entries(key, raw.isBlank() || raw.equalsIgnoreCase("none") ? List.of() : List.of(raw.split("[,\\s]+")))
                : key.reader().read(raw.trim());
        values.put(key.name(), value);
        save();
    }

    void reset(Key key) {
        values.put(key.name(), key.standard());
        save();
    }

    /** Adds one entry to a list, or takes it out; false when there was nothing to do. */
    boolean change(Key key, String raw, boolean add) {
        Object entry = key.entry().read(raw.trim());
        List<Object> now = new ArrayList<>((List<?>) values.get(key.name()));
        if (add == now.contains(entry)) {
            return false;
        }
        if (!add) {
            now.remove(entry);
        } else if (now.size() >= key.maxEntries()) {
            throw new IllegalArgumentException("at most " + key.maxEntries() + " entries are allowed");
        } else {
            now.add(entry);
        }
        values.put(key.name(), List.copyOf(now));
        save();
        return true;
    }

    boolean flag(String name) {
        return (Boolean) values.get(name);
    }

    int number(String name) {
        return (Integer) values.get(name);
    }

    @SuppressWarnings("unchecked")
    int mineshafts() {
        return this.<String>list("structureSites").stream()
                .mapToInt(entry -> Integer.parseInt(entry.substring(entry.indexOf('=') + 1))).sum();
    }

    <T> List<T> list(String name) {
        return (List<T>) values.get(name);
    }

    ZoneId resetZone() {
        String zone = word("resetTimeZone");
        return zone.equals("server") ? ZoneId.systemDefault() : ZoneId.of(zone);
    }

    /** The layers where players can fight each other. */
    List<String> pvpLayers() {
        String pvp = word("pvp");
        return pvp.equals("off") ? List.of() : pvp.equals("all") ? Rules.LAYERS : List.of(pvp.split(","));
    }

    String word(String name) {
        return (String) values.get(name);
    }

    private static List<Object> entries(Key key, List<String> raw) {
        List<Object> entries = new ArrayList<>();
        for (String one : raw) {
            Object entry = key.entry().read(one.trim());
            if (!entries.contains(entry)) {
                entries.add(entry);
            }
        }
        if (entries.size() > key.maxEntries()) {
            throw new IllegalArgumentException("at most " + key.maxEntries() + " entries are allowed");
        }
        return List.copyOf(entries);
    }

    private static String show(Object value) {
        return value instanceof List<?> list
                ? list.isEmpty() ? "(empty)" : String.join(", ", list.stream().map(String::valueOf).toList())
                : String.valueOf(value);
    }

    private static void add(Key key) {
        KEYS.put(key.name(), key);
    }

    private static void flag(String name, boolean standard, String doc, Timing timing) {
        add(new Key(name, standard, "true or false", doc, timing, raw -> switch (raw.toLowerCase(Locale.ROOT)) {
            case "true", "on", "yes" -> true;
            case "false", "off", "no" -> false;
            default -> throw new IllegalArgumentException("'" + raw + "' must be true or false");
        }, null, 0));
    }

    private static void number(String name, int standard, int min, int max, String doc, Timing timing) {
        add(new Key(name, standard, "a whole number from " + min + " to " + max, doc, timing,
                raw -> whole(raw, min, max), null, 0));
    }

    private static void list(String name, List<?> standard, String allowed, String doc, Timing timing, Reader entry,
                             int maxEntries) {
        add(new Key(name, standard, allowed + " (an empty list is fine)", doc, timing, null, entry, maxEntries));
    }

    private static void choice(String name, String standard, List<String> options, String doc, Timing timing) {
        String allowed = String.join(", ", options);
        add(new Key(name, standard, allowed, doc, timing, raw -> {
            // YAML reads a bare off as false.
            String value = raw.equals("false") ? "off" : raw.toLowerCase(Locale.ROOT);
            if (!options.contains(value)) {
                throw new IllegalArgumentException("'" + raw + "' is not one of " + allowed);
            }
            return value;
        }, null, 0));
    }

    private static String pvp(String raw) {
        String value = raw.equals("false") ? "off" : raw.equals("true") ? "all" : raw.toLowerCase(Locale.ROOT);
        if (value.equals("off") || value.equals("all")) {
            return value;
        }
        List<String> layers = List.of(value.split("[,\\s]+"));
        for (String layer : layers) {
            if (!Rules.LAYERS.contains(layer)) {
                throw new IllegalArgumentException("'" + layer + "' is not a layer");
            }
        }
        return String.join(",", Rules.LAYERS.stream().filter(layers::contains).toList());
    }

    private static String structure(String raw) {
        String[] part = raw.trim().split("=", 2);
        if (!part[0].equals(Mineshafts.ID) || part.length < 2 || !part[1].matches("[0-9]|[12][0-9]|3[0-2]")) {
            throw new IllegalArgumentException("'" + raw + "' is not " + Mineshafts.ID + "=<0 to 32>");
        }
        return raw.trim();
    }

    private static String block(String raw) {
        Material material = Material.matchMaterial(raw);
        if (material == null || !material.isBlock()) {
            throw new IllegalArgumentException("'" + raw + "' is not a block");
        }
        return material.getKey().toString();
    }

    private static int whole(String raw, int min, int max) {
        int value;
        try {
            value = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + raw + "' is not a whole number");
        }
        if (value < min || value > max) {
            throw new IllegalArgumentException(value + " is outside " + min + " to " + max);
        }
        return value;
    }

    private static String zone(String raw) {
        if (raw.equalsIgnoreCase("server")) {
            return "server";
        }
        try {
            return ZoneId.of(raw).getId();
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("'" + raw + "' is not a known time zone");
        }
    }
}
