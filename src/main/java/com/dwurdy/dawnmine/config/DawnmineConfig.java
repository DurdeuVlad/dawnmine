package com.dwurdy.dawnmine.config;

import com.dwurdy.dawnmine.cave.MineLayout;
import com.dwurdy.dawnmine.protection.BlockList;
import com.dwurdy.dawnmine.protection.PvpRule;
import com.dwurdy.dawnmine.run.ResetDays;
import com.electronwill.nightconfig.core.UnmodifiableConfig;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Authoritative Forge SERVER configuration for Dawnmine.
 *
 * <p>Values are stored in {@code <world>/serverconfig/dawnmine-server.toml};
 * {@code defaultconfigs/} gives new worlds their first copy. Every key is also writable in game through
 * {@code /dawnmine config set}, which applies the same bounds.
 */
public final class DawnmineConfig {
    public static final ForgeConfigSpec SPEC;
    /** {@link #SPEC} as Forge gets it, so that the file is read and written safely. */
    public static final SafeConfigSpec FILE;

    /** Hard safety bounds for the optional Netherrack setting. See Decision.md. */
    public static final int NETHERRACK_INTERVAL_MIN = 256;
    public static final int NETHERRACK_INTERVAL_MAX = 65536;
    public static final int NETHERRACK_CLUSTER_MAX_BLOCKS = 3;

    /** Bounds for the active mine region, in 16x16 chunk columns. */
    public static final int REGION_RADIUS_MIN = 48; // below this the staircases no longer fit around the hub
    public static final int REGION_RADIUS_MAX = 96; // the cave layer planner is sized for up to 96 chunks

    /** Bounds for advance reset warnings, in minutes before the reset. */
    public static final int RESET_WARNING_MIN_MINUTES = 1;
    public static final int RESET_WARNING_MAX_MINUTES = 720;
    public static final int RESET_WARNING_MAX_COUNT = 8;

    /** The most health Minecraft lets any mob have. */
    public static final int FOREMAN_HEALTH_LIMIT = 1024;
    public static final List<String> MOB_DROPS_VALUES = List.of("normal", "ore", "both");
    public static final List<String> CHECKPOINT_TRAVEL_VALUES = List.of("discovered", "all", "off");
    public static final List<String> DEFAULT_PLACEABLE =
            List.of("minecraft:torch", "minecraft:soul_torch", "minecraft:ladder");

    private static final ForgeConfigSpec.ConfigValue<Integer> RESET_HOUR;
    private static final ForgeConfigSpec.ConfigValue<Integer> RESET_MINUTE;
    private static final ForgeConfigSpec.ConfigValue<String> RESET_TIME_ZONE;
    private static final ForgeConfigSpec.ConfigValue<List<? extends Integer>> RESET_WARNING_MINUTES;
    private static final ForgeConfigSpec.ConfigValue<Boolean> NETHERRACK_ENABLED;
    private static final ForgeConfigSpec.ConfigValue<Integer> NETHERRACK_COLUMN_INTERVAL;
    private static final ForgeConfigSpec.ConfigValue<Integer> MINE_REGION_RADIUS_CHUNKS;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> STRUCTURE_SITES;

    private static final ForgeConfigSpec.ConfigValue<Boolean> AUTO_SETUP;
    private static final ForgeConfigSpec.ConfigValue<Boolean> JOIN_HINT;
    private static final ForgeConfigSpec.ConfigValue<Boolean> FOREMAN_BOSS;
    private static final ForgeConfigSpec.ConfigValue<Boolean> ORE_DISCOVERY;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> ORE_DISCOVERY_EXCLUDED;

    private static final ForgeConfigSpec.ConfigValue<String> PVP;
    private static final ForgeConfigSpec.ConfigValue<Integer> PVP_TRAVEL_LOCK_SECONDS;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> BREAKABLE_BLOCKS;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> PLACEABLE_BLOCKS;
    private static final ForgeConfigSpec.ConfigValue<Boolean> ALLOW_HAZARD_ITEMS;
    private static final ForgeConfigSpec.ConfigValue<Boolean> EXPLOSIONS_BREAK_BLOCKS;
    private static final ForgeConfigSpec.ConfigValue<Boolean> MOBS_BREAK_BLOCKS;
    private static final ForgeConfigSpec.ConfigValue<String> MOB_DROPS;
    private static final ForgeConfigSpec.ConfigValue<String> CHECKPOINT_TRAVEL;
    private static final ForgeConfigSpec.ConfigValue<Integer> DISPATCH_ROWS;
    private static final ForgeConfigSpec.ConfigValue<String> RESET_DAYS;
    private static final ForgeConfigSpec.ConfigValue<Integer> FOREMAN_HEALTH;
    private static final ForgeConfigSpec.ConfigValue<Integer> FOREMAN_HEALTH_PER_PLAYER;
    private static final ForgeConfigSpec.ConfigValue<Integer> FOREMAN_MAX_HEALTH;
    private static final ForgeConfigSpec.ConfigValue<Integer> FOREMAN_DAMAGE_PERCENT;
    private static final ForgeConfigSpec.ConfigValue<Integer> FOREMAN_CREW;
    private static final ForgeConfigSpec.ConfigValue<Integer> STAIRCASES_PER_LAYER;
    private static final ForgeConfigSpec.ConfigValue<Integer> CAVE_PERCENT;
    private static final ForgeConfigSpec.ConfigValue<Integer> LANDMARK_PERCENT;
    private static final ForgeConfigSpec.ConfigValue<Integer> CRATE_PERCENT;
    private static final ForgeConfigSpec.ConfigValue<Integer> PATROL_PERCENT;
    private static final ForgeConfigSpec.ConfigValue<Boolean> LAMP_TRAILS;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        builder.comment(
                        "Dawnmine server settings.",
                        "These values can also be inspected and changed in game with",
                        "'/dawnmine config get' and '/dawnmine config set' (operator level 2+).")
                .push("lifecycle");

        AUTO_SETUP = builder.comment(
                        "Create the mine by itself when a world has none yet. Default off: the first",
                        "setup writes about 16,000 chunks in the background, so an operator starts it with",
                        "'/dawnmine setup initialize'. Modpacks can ship this file, turned on, in defaultconfigs/, so that",
                        "players find an open mine without any command.")
                .define("autoSetup", false);

        JOIN_HINT = builder.comment(
                        "Tell each player once, when they join and the mine is open, how to get there.")
                .define("joinHint", true);

        RESET_HOUR = builder.comment(
                        "Local hour (0-23) when the shared mine resets each day.",
                        "Default 6 = 06:00. Changing it never resets the mine on the spot:",
                        "the next reset is the next time the new hour comes round, with its warnings.")
                .defineInRange("resetHour", 6, 0, 23);

        RESET_MINUTE = builder.comment("Local minute (0-59) of the daily reset, combined with resetHour.")
                .defineInRange("resetMinute", 0, 0, 59);

        RESET_DAYS = builder.comment(
                        "The days the mine resets on: \"every\", a list of weekdays such as \"saturday\" or",
                        "\"monday,thursday\", or \"never\". Default \"every\". '/dawnmine reset status' shows the next",
                        "one, '/dawnmine reset now' starts one at any time.")
                .define("resetDays", "every", o -> o instanceof String s && ResetDays.parse(s).isPresent());

        RESET_TIME_ZONE = builder.comment(
                        "IANA time zone used for the daily reset clock, for example 'Europe/Bucharest'.",
                        "The special value 'server' uses the host machine's default zone.")
                .define("resetTimeZone", "server", o -> o instanceof String s && isValidTimeZone(s));

        RESET_WARNING_MINUTES = builder.comment(
                        "Minutes before the daily reset when players inside the mine are warned.",
                        "Each entry must be between " + RESET_WARNING_MIN_MINUTES + " and "
                                + RESET_WARNING_MAX_MINUTES + "; at most " + RESET_WARNING_MAX_COUNT
                                + " entries are used. An empty list disables warnings.",
                        "Warnings only reach players inside the mine; staff see reset diagnostics",
                        "in '/dawnmine status' and the server log.")
                .defineList("resetWarningMinutes", List.of(15, 5, 1),
                        o -> o instanceof Integer i
                                && i >= RESET_WARNING_MIN_MINUTES && i <= RESET_WARNING_MAX_MINUTES);

        NETHERRACK_ENABLED = builder.comment(
                        "Optional Netherrack placement inside the mine. Default OFF.",
                        "When enabled, generation may place at most one attempt per",
                        "netherrackColumnInterval eligible 16x16 chunk columns in the deepest",
                        "configured region only, with at most one cluster of three blocks per",
                        "column. Netherrack placement is applied at generation; no config value can make",
                        "Netherrack more common or shallower than the hard bounds.")
                .define("netherrackEnabled", false);

        NETHERRACK_COLUMN_INTERVAL = builder.comment(
                        "Eligible-column interval for optional Chaos-region Netherrack placement.",
                        "Hard range " + NETHERRACK_INTERVAL_MIN + "-" + NETHERRACK_INTERVAL_MAX
                                + "; larger values make Netherrack rarer.",
                        "Only meaningful when netherrackEnabled is true.")
                .defineInRange("netherrackColumnInterval", NETHERRACK_INTERVAL_MIN,
                        NETHERRACK_INTERVAL_MIN, NETHERRACK_INTERVAL_MAX);

        MINE_REGION_RADIUS_CHUNKS = builder.comment(
                        "Radius, in 16x16 chunk columns, of the active mine region centred on",
                        "the arrival point of the mine dimension. Range "
                                + REGION_RADIUS_MIN + "-" + REGION_RADIUS_MAX + ".",
                        "A mine of 96 has 2.3 times the ground of the normal 64 and takes that much longer to",
                        "build; one of 48 has about half. Changes show in the next run.")
                .defineInRange("mineRegionRadiusChunks", 64, REGION_RADIUS_MIN, REGION_RADIUS_MAX);

        FOREMAN_BOSS = builder.comment(
                        "One boss per run, the Foreman, in a wide cavern of the deepest layer.",
                        "'/dawnmine status' tells players where. Its loot table is dawnmine:gameplay/foreman.")
                .define("foremanBoss", true);

        ORE_DISCOVERY = builder.comment(
                        "Add the ores of other installed mods to the mine by their common tag (forge:ores).",
                        "The tool an ore needs decides its layer: stone or less in the Upper Galleries,",
                        "iron in the Middle Descent, diamond in the Chaos Depths, and ores that grow in",
                        "netherrack in the Nether Layer. End ores and ores that need more than a diamond",
                        "pickaxe are never added. Changes apply after a restart and start a new run.")
                .define("oreDiscovery", true);

        ORE_DISCOVERY_EXCLUDED = builder.comment(
                        "Ores that oreDiscovery must leave out: 'modid:block' or 'modid:*'.",
                        "To place single ores yourself, ship a data pack with",
                        "data/<any>/ore_catalog/<any>.json in the format of dawnmine's own file.")
                .defineListAllowEmpty("oreDiscoveryExcluded", List.of(),
                        DawnmineConfig::isExcludedOre);

        STRUCTURE_SITES = builder.comment(
                        "Optional structure integration: 'modid:structure_id=N' entries",
                        "placed once per run, at run-seeded spots on open cave floors,",
                        "when the mine finishes preparing. Structures for mods that are",
                        "not installed are skipped with a log line, so pack owners can",
                        "add entries for any mod structure without code changes.",
                        "Every placement must fit inside one cave layer, stay below y64,",
                        "open onto a cave, and keep clear of the hub, staircases,",
                        "checkpoint pads, landmarks, loot spots, safe zones and other",
                        "placed structures. Changes apply from the next run.")
                .defineListAllowEmpty("structureSites",
                        List.of("minecraft:mineshaft=5",
                                "valhelsia_structures:deep_spawner_room=2",
                                "valhelsia_structures:spawner_room=1",
                                "betterdungeons:skeleton_dungeon=1",
                                "betterdungeons:small_dungeon=2"),
                        DawnmineConfig::isStructureSite);

        builder.pop();

        builder.comment(
                        "Rules inside the mine. All of them apply immediately. The hub and the checkpoints",
                        "stay safe zones whatever is set here: no fights and no building there.")
                .push("rules");

        PVP = builder.comment(
                        "Where players may fight each other: \"off\", \"all\", or a list of layers out of",
                        "upper, middle, chaos and nether, for example \"chaos,nether\". Default \"off\".",
                        "'pvp=false' in server.properties still switches it off everywhere.")
                .define("pvp", "off", o -> o instanceof String s && PvpRule.parse(s).isPresent());

        PVP_TRAVEL_LOCK_SECONDS = builder.comment(
                        "After a hit between players, how many seconds both cannot use '/dawnmine leave' or",
                        "'/dawnmine checkpoint' to get away. The lodestones in safe zones always work. 0 = no lock.",
                        "Only matters where pvp is on.")
                .defineInRange("pvpTravelLockSeconds", 10, 0, 300);

        BREAKABLE_BLOCKS = builder.comment(
                        "Blocks players may break besides the mine's ores, which can always be mined:",
                        "\"modid:block\", \"#modid:tag\", or \"*\" for every block. Everything is rebuilt at the reset.")
                .defineListAllowEmpty("breakableBlocks", List.of(), BlockList::isEntry);

        PLACEABLE_BLOCKS = builder.comment(
                        "Blocks players may place: \"modid:block\", \"#modid:tag\", or \"*\" for every block.",
                        "Add them to breakableBlocks too if players should be able to take them back.")
                .defineListAllowEmpty("placeableBlocks", DEFAULT_PLACEABLE,
                        BlockList::isEntry);

        ALLOW_HAZARD_ITEMS = builder.comment(
                        "Let players use buckets, flint and steel, fire charges, minecarts, end crystals and",
                        "spawn eggs on the blocks of the mine. Default false.")
                .define("allowHazardItems", false);

        EXPLOSIONS_BREAK_BLOCKS = builder.comment(
                        "Let explosions (creepers, TNT) break blocks outside the safe zones. Default false.")
                .define("explosionsBreakBlocks", false);

        MOBS_BREAK_BLOCKS = builder.comment(
                        "Let mobs change blocks in other ways, as endermen and ravagers do, and pick up items.",
                        "Default false.")
                .define("mobsBreakBlocks", false);

        MOB_DROPS = builder.comment(
                        "What the mine's mobs drop: \"normal\" (what they drop anywhere), \"ore\" (ore of their layer",
                        "instead, more from higher levels) or \"both\". Default \"normal\".")
                .define("mobDrops", "normal", o -> o instanceof String s && MOB_DROPS_VALUES.contains(s));

        CHECKPOINT_TRAVEL = builder.comment(
                        "Travel with '/dawnmine checkpoint': \"discovered\" (once somebody stood on it in this run),",
                        "\"all\" (every checkpoint from the start) or \"off\". Default \"discovered\".",
                        "Checkpoints opened by \"all\" stay open until the next run.")
                .define("checkpointTravel", "discovered",
                        o -> o instanceof String s && CHECKPOINT_TRAVEL_VALUES.contains(s));

        DISPATCH_ROWS = builder.comment(
                        "Rows of nine slots in everyone's private storage, the Foreman's Dispatch. Things in rows",
                        "that are switched off are kept and come back with the rows.")
                .defineInRange("dispatchRows", 6, 1, 6);

        builder.pop();

        builder.comment("How strong the Foreman is. Applies from his next fight; lifecycle.foremanBoss switches him off.")
                .push("foreman");

        FOREMAN_HEALTH = builder.comment("Health against one player (2 = one heart).")
                .defineInRange("foremanHealth", 300, 20, FOREMAN_HEALTH_LIMIT);

        FOREMAN_HEALTH_PER_PLAYER = builder.comment("Health he gains for every further player in the fight.")
                .defineInRange("foremanHealthPerPlayer", 150, 0, FOREMAN_HEALTH_LIMIT);

        FOREMAN_MAX_HEALTH = builder.comment(
                        "The most health he can have. Minecraft itself allows no mob more than "
                                + FOREMAN_HEALTH_LIMIT + ".")
                .defineInRange("foremanMaxHealth", 1000, 20, FOREMAN_HEALTH_LIMIT);

        FOREMAN_DAMAGE_PERCENT = builder.comment("Damage of his pickaxe and his ground slam, 100 = normal.")
                .defineInRange("foremanDamagePercent", 100, 0, 500);

        FOREMAN_CREW = builder.comment(
                        "The most miners he calls at two thirds and at one third of his health. 0 = he fights alone.")
                .defineInRange("foremanCrew", 6, 0, 20);

        builder.pop();

        builder.comment(
                        "The shape of the mine. Changes show in the next run ('/dawnmine reset now' starts one);",
                        "the mine that is open now keeps its layout, also after a restart.",
                        "Its size is lifecycle.mineRegionRadiusChunks, other mods' structures are",
                        "lifecycle.structureSites. The four layers themselves are fixed.")
                .push("layout");

        STAIRCASES_PER_LAYER = builder.comment(
                        "Staircases down from every layer, spread evenly around the hub. Each ends at a checkpoint.")
                .defineInRange("staircasesPerLayer", MineLayout.DEFAULT.staircases(),
                        MineLayout.STAIRCASES_MIN, MineLayout.STAIRCASES_MAX);

        CAVE_PERCENT = builder.comment(
                        "How much of the rock is open cavern, 100 = normal. Less makes a mine of tunnels,",
                        "more makes one of wide halls.")
                .defineInRange("cavePercent", 100, MineLayout.CAVE_PERCENT_MIN, MineLayout.CAVE_PERCENT_MAX);

        LANDMARK_PERCENT = builder.comment("Side chambers: geodes, ruins, camps, old shafts. 100 = normal, 0 = none.")
                .defineInRange("landmarkPercent", 100, 0, MineLayout.LANDMARK_PERCENT_MAX);

        CRATE_PERCENT = builder.comment("Loot crates in the caves. 100 = normal, 0 = none.")
                .defineInRange("cratePercent", 100, 0, MineLayout.CRATE_PERCENT_MAX);

        PATROL_PERCENT = builder.comment(
                        "Places in the caves where mobs wait. 100 = normal, 0 = none. Side chambers have their own mobs.")
                .defineInRange("patrolPercent", 100, 0, MineLayout.PATROL_PERCENT_MAX);

        LAMP_TRAILS = builder.comment("Lamps from the hub to every staircase of the first layer.")
                .define("lampTrails", true);

        builder.pop();
        SPEC = builder.build();
        FILE = new SafeConfigSpec(SPEC);
    }

    private DawnmineConfig() {}

    /** The setting of this name, whichever section of the file it stands in. */
    @SuppressWarnings("unchecked")
    public static <T> ForgeConfigSpec.ConfigValue<T> value(String key) {
        for (Object section : SPEC.getValues().valueMap().values()) {
            Object value = ((UnmodifiableConfig) section).get(key);
            if (value != null) {
                return (ForgeConfigSpec.ConfigValue<T>) value;
            }
        }
        throw new IllegalArgumentException("no setting is called " + key);
    }

    /** Every setting of the file, in its order. */
    public static List<String> keys() {
        List<String> keys = new ArrayList<>();
        for (Object section : SPEC.getValues().valueMap().values()) {
            keys.addAll(((UnmodifiableConfig) section).valueMap().keySet());
        }
        return keys;
    }

    public static PvpRule pvp() {
        return PvpRule.parse(PVP.get()).orElse(PvpRule.OFF);
    }

    public static int pvpTravelLockSeconds() { return PVP_TRAVEL_LOCK_SECONDS.get(); }
    public static List<? extends String> breakableBlocks() { return BREAKABLE_BLOCKS.get(); }
    public static List<? extends String> placeableBlocks() { return PLACEABLE_BLOCKS.get(); }
    public static boolean allowHazardItems() { return ALLOW_HAZARD_ITEMS.get(); }
    public static boolean explosionsBreakBlocks() { return EXPLOSIONS_BREAK_BLOCKS.get(); }
    public static boolean mobsBreakBlocks() { return MOBS_BREAK_BLOCKS.get(); }
    public static boolean mobsDropOre() { return !MOB_DROPS.get().equals("normal"); }
    public static boolean mobsDropTheirOwn() { return !MOB_DROPS.get().equals("ore"); }
    public static boolean checkpointTravel() { return !CHECKPOINT_TRAVEL.get().equals("off"); }
    public static boolean allCheckpointsOpen() { return CHECKPOINT_TRAVEL.get().equals("all"); }
    public static int dispatchRows() { return DISPATCH_ROWS.get(); }
    public static ResetDays resetDays() { return ResetDays.parse(RESET_DAYS.get()).orElse(ResetDays.EVERY); }
    public static int foremanHealth() { return FOREMAN_HEALTH.get(); }
    public static int foremanHealthPerPlayer() { return FOREMAN_HEALTH_PER_PLAYER.get(); }
    public static int foremanMaxHealth() { return FOREMAN_MAX_HEALTH.get(); }
    public static int foremanDamagePercent() { return FOREMAN_DAMAGE_PERCENT.get(); }
    public static int foremanCrew() { return FOREMAN_CREW.get(); }

    /** The layout the next run gets. */
    public static MineLayout layout() {
        return new MineLayout(STAIRCASES_PER_LAYER.get(), CAVE_PERCENT.get(), LANDMARK_PERCENT.get(),
                CRATE_PERCENT.get(), PATROL_PERCENT.get(), LAMP_TRAILS.get());
    }

    public static boolean isStructureSite(Object value) {
        return value instanceof String s && s.matches("[a-z0-9_.\\-]+:[a-z0-9_/\\-.]+=[0-9]+");
    }

    public static boolean isExcludedOre(Object value) {
        return value instanceof String s && s.matches("[a-z0-9_.\\-]+:([a-z0-9_/\\-.]+|\\*)");
    }

    public static boolean isValidTimeZone(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        if (value.equalsIgnoreCase("server")) {
            return true;
        }
        try {
            ZoneId.of(value);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static int resetHour() {
        return RESET_HOUR.get();
    }

    public static int resetMinute() {
        return RESET_MINUTE.get();
    }

    public static String resetTimeZoneName() {
        return RESET_TIME_ZONE.get();
    }

    public static ZoneId resetZoneId() {
        String name = RESET_TIME_ZONE.get();
        if (name.equalsIgnoreCase("server")) {
            return ZoneId.systemDefault();
        }
        try {
            return ZoneId.of(name);
        } catch (Exception e) {
            return ZoneId.systemDefault();
        }
    }

    /** Validated warning offsets in configured order: in-range entries only,
     * deduplicated, capped at {@link #RESET_WARNING_MAX_COUNT}. An empty list
     * means the operator deliberately disabled warnings. */
    public static List<Integer> resetWarningMinutes() {
        List<Integer> warnings = new ArrayList<>();
        List<? extends Integer> stored = RESET_WARNING_MINUTES.get();
        if (stored == null) {
            return warnings;
        }
        for (Integer value : stored) {
            if (value != null && value >= RESET_WARNING_MIN_MINUTES
                    && value <= RESET_WARNING_MAX_MINUTES && !warnings.contains(value)) {
                warnings.add(value);
                if (warnings.size() >= RESET_WARNING_MAX_COUNT) {
                    break;
                }
            }
        }
        return warnings;
    }

    public static boolean netherrackEnabled() {
        return NETHERRACK_ENABLED.get();
    }

    public static int netherrackColumnInterval() {
        return NETHERRACK_COLUMN_INTERVAL.get();
    }

    public static int mineRegionRadiusChunks() {
        return MINE_REGION_RADIUS_CHUNKS.get();
    }

    public static boolean autoSetup() {
        return AUTO_SETUP.get();
    }

    public static boolean joinHint() {
        return JOIN_HINT.get();
    }

    public static boolean foremanBoss() {
        return FOREMAN_BOSS.get();
    }

    /** Readable before the server config is loaded (data packs load first): then the default. */
    public static boolean oreDiscovery() {
        return SPEC.isLoaded() ? ORE_DISCOVERY.get() : ORE_DISCOVERY.getDefault();
    }

    public static List<String> oreDiscoveryExcluded() {
        return SPEC.isLoaded() ? List.copyOf(ORE_DISCOVERY_EXCLUDED.get()) : List.of();
    }

    /** Configured 'modid:structure_id=N' optional site specs. */
    public static List<String> structureSites() {
        return List.copyOf(STRUCTURE_SITES.get());
    }
}
