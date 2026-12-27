package com.dwurdy.dawnmine.command;

import com.dwurdy.dawnmine.cave.MineLayout;
import com.dwurdy.dawnmine.config.DawnmineConfig;
import com.dwurdy.dawnmine.config.RecentChanges;
import com.dwurdy.dawnmine.protection.BlockList;
import com.dwurdy.dawnmine.protection.PvpRule;
import com.dwurdy.dawnmine.run.ResetDays;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Registry of config keys exposed through {@code /dawnmine config}: every setting of the config file.
 *
 * <p>Each key declares its parser, hard bounds, documentation, and when a
 * change takes effect. Only listed keys are writable; unknown keys are
 * rejected with the valid list.
 */
public final class ConfigKeys {
    private ConfigKeys() {}

    /** Writes the changed settings to the file. Unit tests, which have no file, replace it. */
    static Runnable save = DawnmineConfig.SPEC::save;

    /** When a config change takes effect. */
    public enum Timing {
        IMMEDIATE("immediately"),
        NEXT_FIGHT("when the Foreman wakes the next time"),
        NEXT_RUN("in the next run; '/dawnmine reset now' starts one"),
        NEXT_RESET("at the next scheduled reset"),
        NEXT_RESTART("after a server restart");

        public final String phrase;
        Timing(String phrase) { this.phrase = phrase; }
    }

    /** The headings of the list an operator sees. */
    public enum Group {
        RULES("Rules in the mine"), FOREMAN("The Foreman"), LAYOUT("Shape of the mine"),
        RESET("Reset"), ORES("Ores"), SETUP("Setup");

        public final String title;
        Group(String title) { this.title = title; }
    }

    /** Turns what an operator typed into a value, or says why it cannot. */
    private interface Parser<T> {
        T parse(String raw) throws Rejected;
    }

    private static final class Rejected extends Exception {
        Rejected(String reason) { super(reason, null, false, false); }
    }

    /** One setting. */
    public static class Key {
        public final Group group;
        public final String name;
        public final String doc;
        public final String validRange;
        public final String example;
        public final Timing timing;
        private final ModConfigSpec.ConfigValue<Object> backing;
        private final Parser<?> parser;

        private Key(Group group, String name, String doc, String validRange, String example, Timing timing,
                    Parser<?> parser) {
            this.group = group;
            this.name = name;
            this.doc = doc;
            this.validRange = validRange;
            this.example = example;
            this.timing = timing;
            this.parser = parser;
            this.backing = DawnmineConfig.value(name);
        }

        public String get() { return show(backing.get()); }

        public String defaultValue() { return show(backing.getDefault()); }

        public boolean isDefault() { return get().equals(defaultValue()); }

        /** Returns empty on success, or the friendly rejection reason. */
        public Optional<String> set(String raw) {
            try {
                store(parser.parse(raw.trim()));
                return Optional.empty();
            } catch (Rejected rejected) {
                return Optional.of(rejected.getMessage());
            }
        }

        public void reset() { store(backing.getDefault()); }

        private void store(Object value) {
            RecentChanges.set(DawnmineConfig.SPEC, backing, value);
            save.run();
        }

        private static String show(Object value) {
            if (value instanceof List<?> list) {
                return list.isEmpty() ? "(empty)" : list.stream().map(String::valueOf).collect(Collectors.joining(","));
            }
            return String.valueOf(value);
        }
    }

    /** A setting that holds a list of names; single entries can be added and removed. */
    public static final class ListKey extends Key {
        private final Parser<String> entry;
        /** Two entries with the same identity cannot stand side by side; the newer one replaces the older. */
        private final Function<String, String> identity;

        private ListKey(Group group, String name, String doc, String validRange, String example, Timing timing,
                        Parser<String> entry, Function<String, String> identity) {
            super(group, name, doc, validRange, example, timing, raw -> {
                List<String> entries = new ArrayList<>();
                if (!raw.isEmpty() && !raw.equalsIgnoreCase("none") && !raw.equalsIgnoreCase("empty")) {
                    for (String part : raw.split(",")) {
                        if (!part.isBlank()) put(entries, entry.parse(part.trim()), identity);
                    }
                }
                return List.copyOf(entries);
            });
            this.entry = entry;
            this.identity = identity;
        }

        private static void put(List<String> entries, String added, Function<String, String> identity) {
            entries.removeIf(old -> identity.apply(old).equals(identity.apply(added)));
            entries.add(added);
        }

        @SuppressWarnings("unchecked")
        public List<String> entries() {
            return new ArrayList<>((List<String>) super.backing.get());
        }

        public Optional<String> add(String raw) {
            try {
                List<String> entries = entries();
                put(entries, entry.parse(raw.trim()), identity);
                super.store(List.copyOf(entries));
                return Optional.empty();
            } catch (Rejected rejected) {
                return Optional.of(rejected.getMessage());
            }
        }

        /** Takes out an entry as it is listed, or by its name alone ("stone", "minecraft:mineshaft"). */
        public Optional<String> remove(String raw) {
            String typed = raw.trim();
            List<String> entries = entries();
            boolean removed = entries.removeIf(old -> old.equals(typed) || identity.apply(old).equals(typed)
                    || identity.apply(old).equals("minecraft:" + typed)
                    || identity.apply(old).equals("#minecraft:" + typed.replaceFirst("^#", "")) && typed.startsWith("#"));
            if (!removed) {
                return Optional.of("'" + typed + "' is not in the list");
            }
            super.store(List.copyOf(entries));
            return Optional.empty();
        }
    }

    private static int number(String text, int min, int max) throws Rejected {
        final int value;
        try {
            value = Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new Rejected("'" + text + "' is not a whole number");
        }
        if (value < min || value > max) {
            throw new Rejected(value + " is outside the allowed range " + min + "-" + max);
        }
        return value;
    }

    private static Key intKey(Group group, String name, String doc, int min, int max, Timing timing, String example) {
        return new Key(group, name, doc, "a whole number between " + min + " and " + max, example, timing,
                raw -> number(raw, min, max));
    }

    private static Key boolKey(Group group, String name, String doc, Timing timing, String example) {
        return new Key(group, name, doc, "true or false", example, timing, raw -> switch (raw.toLowerCase(Locale.ROOT)) {
            case "true", "on", "yes" -> true;
            case "false", "off", "no" -> false;
            default -> throw new Rejected("'" + raw + "' must be true or false");
        });
    }

    private static Key choiceKey(Group group, String name, String doc, List<String> choices, Timing timing) {
        return new Key(group, name, doc, String.join(", ", choices), choices.get(1), timing, raw -> {
            String choice = raw.toLowerCase(Locale.ROOT);
            if (!choices.contains(choice)) {
                throw new Rejected("'" + raw + "' is none of " + String.join(", ", choices));
            }
            return choice;
        });
    }

    private static Key blockListKey(String name, String doc, String example) {
        return new ListKey(Group.RULES, name, doc, "blocks like minecraft:stone, tags like #minecraft:planks, or * for"
                + " every block, separated by commas (none = empty list)", example, Timing.IMMEDIATE,
                raw -> BlockList.entryFor(raw).orElseThrow(
                        () -> new Rejected("this server has no block or block tag '" + raw + "'")), id -> id);
    }

    private static Key warningsKey() {
        int max = DawnmineConfig.RESET_WARNING_MAX_COUNT;
        int from = DawnmineConfig.RESET_WARNING_MIN_MINUTES;
        int to = DawnmineConfig.RESET_WARNING_MAX_MINUTES;
        return new Key(Group.RESET, "resetWarningMinutes", "minutes before the reset when mine occupants are warned",
                "a comma-separated list of up to " + max + " whole numbers, each between " + from + " and " + to
                        + " (none = no warnings)", "15,5,1", Timing.NEXT_RESET, raw -> {
            List<Integer> minutes = new ArrayList<>();
            if (!raw.equalsIgnoreCase("none") && !raw.equalsIgnoreCase("empty")) {
                for (String part : raw.split(",")) {
                    if (part.isBlank()) continue;
                    int value = number(part.trim(), from, to);
                    if (!minutes.contains(value)) minutes.add(value);
                }
            }
            if (minutes.size() > max) {
                throw new Rejected("at most " + max + " entries are allowed");
            }
            return List.copyOf(minutes);
        });
    }

    public static final List<Key> ALL = List.of(
            new Key(Group.RULES, "pvp", "where players may fight each other; never in the hub or at checkpoints",
                    "off, all, or a list of layers out of upper, middle, chaos, nether", "chaos,nether",
                    Timing.IMMEDIATE, raw -> PvpRule.parse(raw).orElseThrow(
                            () -> new Rejected("'" + raw + "' is neither off, all nor a list of layers")).toString()),
            intKey(Group.RULES, "pvpTravelLockSeconds",
                    "how long players who hit each other cannot leave or travel by command (0 = no lock)",
                    0, 300, Timing.IMMEDIATE, "10"),
            blockListKey("breakableBlocks", "blocks players may break besides the ores, outside the safe zones",
                    "minecraft:cobweb,#minecraft:planks"),
            blockListKey("placeableBlocks", "blocks players may place in the mine",
                    "minecraft:torch,minecraft:ladder,minecraft:scaffolding"),
            boolKey(Group.RULES, "allowHazardItems",
                    "let players use buckets, flint and steel, minecarts, end crystals and spawn eggs",
                    Timing.IMMEDIATE, "true"),
            boolKey(Group.RULES, "explosionsBreakBlocks", "let creepers and TNT break blocks outside the safe zones",
                    Timing.IMMEDIATE, "true"),
            boolKey(Group.RULES, "mobsBreakBlocks", "let endermen, ravagers and the like change blocks",
                    Timing.IMMEDIATE, "true"),
            choiceKey(Group.RULES, "mobDrops", "what the mine's mobs drop: their normal drops, ore of their layer, or both",
                    DawnmineConfig.MOB_DROPS_VALUES, Timing.IMMEDIATE),
            choiceKey(Group.RULES, "checkpointTravel", "travel by command to checkpoints somebody found, to all, or none",
                    DawnmineConfig.CHECKPOINT_TRAVEL_VALUES, Timing.IMMEDIATE),
            intKey(Group.RULES, "dispatchRows",
                    "rows of nine slots in everyone's private storage; things in rows that are off are kept",
                    1, 6, Timing.IMMEDIATE, "3"),

            boolKey(Group.FOREMAN, "foremanBoss", "one boss per run in the deepest layer", Timing.IMMEDIATE, "true"),
            intKey(Group.FOREMAN, "foremanHealth", "his health against one player (2 = one heart)",
                    20, DawnmineConfig.FOREMAN_HEALTH_LIMIT, Timing.NEXT_FIGHT, "300"),
            intKey(Group.FOREMAN, "foremanHealthPerPlayer", "health he gains for every further player in the fight",
                    0, DawnmineConfig.FOREMAN_HEALTH_LIMIT, Timing.NEXT_FIGHT, "150"),
            intKey(Group.FOREMAN, "foremanMaxHealth", "the most health he can have",
                    20, DawnmineConfig.FOREMAN_HEALTH_LIMIT, Timing.NEXT_FIGHT, "1000"),
            intKey(Group.FOREMAN, "foremanDamagePercent", "damage of his pickaxe and his ground slam, 100 = normal",
                    0, 500, Timing.NEXT_FIGHT, "150"),
            intKey(Group.FOREMAN, "foremanCrew", "the most miners he calls at a time (0 = he fights alone)",
                    0, 20, Timing.NEXT_FIGHT, "6"),

            intKey(Group.LAYOUT, "mineRegionRadiusChunks", "half the width of the mine in chunks; 96 takes over twice"
                    + " as long to build as 64", DawnmineConfig.REGION_RADIUS_MIN, DawnmineConfig.REGION_RADIUS_MAX,
                    Timing.NEXT_RUN, "64"),
            intKey(Group.LAYOUT, "staircasesPerLayer", "staircases down from every layer, each with a checkpoint",
                    MineLayout.STAIRCASES_MIN, MineLayout.STAIRCASES_MAX, Timing.NEXT_RUN, "4"),
            intKey(Group.LAYOUT, "cavePercent", "how much of the rock is open cavern, 100 = normal",
                    MineLayout.CAVE_PERCENT_MIN, MineLayout.CAVE_PERCENT_MAX, Timing.NEXT_RUN, "130"),
            intKey(Group.LAYOUT, "landmarkPercent", "side chambers: geodes, ruins, camps, old shafts, 100 = normal",
                    0, MineLayout.LANDMARK_PERCENT_MAX, Timing.NEXT_RUN, "50"),
            intKey(Group.LAYOUT, "cratePercent", "loot crates in the caves, 100 = normal",
                    0, MineLayout.CRATE_PERCENT_MAX, Timing.NEXT_RUN, "50"),
            intKey(Group.LAYOUT, "patrolPercent", "places in the caves where mobs wait, 100 = normal",
                    0, MineLayout.PATROL_PERCENT_MAX, Timing.NEXT_RUN, "50"),
            boolKey(Group.LAYOUT, "lampTrails", "lamps from the hub to every staircase of the first layer",
                    Timing.NEXT_RUN, "false"),
            new ListKey(Group.LAYOUT, "structureSites", "structures of Minecraft or other mods placed in the caves",
                    "entries like minecraft:mineshaft=5 (structure=how many), separated by commas (none = empty list)",
                    "minecraft:mineshaft=5", Timing.NEXT_RUN, raw -> {
                        if (!DawnmineConfig.isStructureSite(raw)) {
                            throw new Rejected("'" + raw + "' is not of the form modid:structure=count");
                        }
                        return raw;
                    }, site -> site.substring(0, Math.max(0, site.lastIndexOf('=')))),

            intKey(Group.RESET, "resetHour", "local hour of the reset", 0, 23, Timing.NEXT_RESET, "6"),
            intKey(Group.RESET, "resetMinute", "local minute of the reset", 0, 59, Timing.NEXT_RESET, "0"),
            new Key(Group.RESET, "resetDays", "the days the mine resets on",
                    "every, never, or a list of weekdays such as monday,thursday", "saturday", Timing.NEXT_RESET,
                    raw -> ResetDays.parse(raw).orElseThrow(
                            () -> new Rejected("'" + raw + "' is neither every, never nor a list of weekdays")).toString()),
            new Key(Group.RESET, "resetTimeZone", "time zone used for the reset clock",
                    "an IANA time zone like Europe/Bucharest, or 'server'", "Europe/Bucharest", Timing.NEXT_RESET, raw -> {
                        if (!DawnmineConfig.isValidTimeZone(raw)) {
                            throw new Rejected("'" + raw + "' is not a known time zone");
                        }
                        return raw;
                    }),
            warningsKey(),

            boolKey(Group.ORES, "oreDiscovery", "add the ores of other installed mods by their common tag",
                    Timing.NEXT_RESTART, "true"),
            new ListKey(Group.ORES, "oreDiscoveryExcluded", "ores that oreDiscovery leaves out",
                    "entries like modid:block or modid:*, separated by commas (none = empty list)", "modid:*",
                    Timing.NEXT_RESTART, raw -> {
                        if (!DawnmineConfig.isExcludedOre(raw)) {
                            throw new Rejected("'" + raw + "' is not of the form modid:block or modid:*");
                        }
                        return raw;
                    }, id -> id),
            boolKey(Group.ORES, "netherrackEnabled", "optional ultra-rare Netherrack placement (off by default)",
                    Timing.NEXT_RUN, "false"),
            intKey(Group.ORES, "netherrackColumnInterval",
                    "one Netherrack attempt per N eligible 16x16 chunk columns (larger = rarer)",
                    DawnmineConfig.NETHERRACK_INTERVAL_MIN, DawnmineConfig.NETHERRACK_INTERVAL_MAX,
                    Timing.NEXT_RUN, "512"),

            boolKey(Group.SETUP, "autoSetup", "create the mine by itself in a world that has none",
                    Timing.NEXT_RESTART, "true"),
            boolKey(Group.SETUP, "joinHint", "tell each player once how to get to the open mine",
                    Timing.IMMEDIATE, "true"));

    public static Optional<Key> find(String name) {
        for (Key key : ALL) {
            if (key.name.equalsIgnoreCase(name)) {
                return Optional.of(key);
            }
        }
        return Optional.empty();
    }

    public static List<String> names() {
        return ALL.stream().map(key -> key.name).toList();
    }

    public static List<String> listNames() {
        return ALL.stream().filter(ListKey.class::isInstance).map(key -> key.name).toList();
    }
}
