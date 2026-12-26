package com.dwurdy.dawnmine.paper;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * What an owner changed about ores, monsters, difficulty and loot, in {@code overrides.yml}. Only changes are in
 * there; everything else keeps the value the plugin ships with, also after an update.
 */
final class Tuning {
    /** The four strengths of monsters by level, as in the mod. */
    static final List<String> BANDS = List.of("1-2", "3-5", "6-8", "9+");
    static final List<String> STATS = List.of("health", "damage", "speed");
    private static final double[][] BONUS = {{0, 0, 0}, {0.25, 0.20, 0.10}, {0.60, 0.50, 0.25}, {1.20, 1.00, 0.40}};

    record Loot(String item, int weight, int min, int max) {
        static Loot parse(String saved) {
            String[] part = saved.split(" ");
            return new Loot(part[0], Integer.parseInt(part[1]), Integer.parseInt(part[2]), Integer.parseInt(part[3]));
        }

        @Override
        public String toString() {
            return item + " " + weight + " " + min + " " + max;
        }
    }

    private final DawnminePlugin plugin;
    private final File file;
    private YamlConfiguration values = empty();

    Tuning(DawnminePlugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "overrides.yml");
        load();
    }

    /** Block and item names have dots and colons in them, so paths are split at another sign. */
    private static YamlConfiguration empty() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().pathSeparator('|');
        return yaml;
    }

    /** False when the file cannot be read; the values from before stay. */
    boolean load() {
        YamlConfiguration in = empty();
        try {
            if (file.exists()) {
                in.load(file);
            }
            values = in;
            return true;
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getSLF4JLogger().error("overrides.yml cannot be read; the values from before stay", e);
            return false;
        }
    }

    void set(String path, Object value) {
        values.set(path, value);
        // A section that lost its last entry goes too, so the file only shows real changes.
        for (int cut = path.lastIndexOf('|'); cut > 0; cut = path.lastIndexOf('|', cut - 1)) {
            ConfigurationSection parent = values.getConfigurationSection(path.substring(0, cut));
            if (parent != null && parent.getKeys(false).isEmpty()) {
                values.set(path.substring(0, cut), null);
            }
        }
        try {
            values.save(file);
        } catch (IOException e) {
            plugin.getSLF4JLogger().error("The changes could not be saved to {}", file, e);
        }
    }

    List<String> list(String path) {
        return values.getStringList(path);
    }

    /** Adds to or takes from a list; true when it changed. */
    boolean change(String path, String entry, boolean add) {
        List<String> now = new ArrayList<>(list(path));
        boolean changed = add ? !now.contains(entry) && now.add(entry) : now.remove(entry);
        if (changed) {
            set(path, now.isEmpty() ? null : now);
        }
        return changed;
    }

    List<Loot> addedLoot(String layer) {
        return list("loot|" + layer + "|add").stream().map(Loot::parse).toList();
    }

    /** How much more of a stat a monster of this level has: 0.25 is a quarter more. */
    double bonus(int level, String stat) {
        int band = level <= 2 ? 0 : level <= 5 ? 1 : level <= 8 ? 2 : 3;
        return bonus(BANDS.get(band), stat);
    }

    double bonus(String band, String stat) {
        return values.getDouble("difficulty|" + band + "|" + stat, BONUS[BANDS.indexOf(band)][STATS.indexOf(stat)]);
    }

    /** The ore changes as text. A run keeps the ones it was made with, so its plan never changes underway. */
    /** What the next mine is made with, to be kept with the run. */
    String changes() {
        YamlConfiguration ores = empty();
        ores.set("layout", plugin.settings().layout().save());
        ores.set("mineshafts", plugin.settings().mineshafts());
        ores.set("ore", values.getConfigurationSection("ore"));
        ores.set("density", values.getConfigurationSection("density"));
        return ores.saveToString();
    }

    static ConfigurationSection parse(String saved) {
        YamlConfiguration yaml = empty();
        try {
            yaml.loadFromString(saved);
        } catch (InvalidConfigurationException e) {
            throw new IllegalArgumentException("The ore changes of this run cannot be read", e);
        }
        return yaml;
    }

    /** Every change as a line each. */
    List<String> describe() {
        List<String> lines = new ArrayList<>();
        for (String path : values.getKeys(true)) {
            if (!values.isConfigurationSection(path)) {
                lines.add("  " + path.replace('|', ' ') + ": " + values.get(path));
            }
        }
        return lines.isEmpty() ? List.of("  Nothing is changed; every value is the shipped one.") : lines;
    }
}
