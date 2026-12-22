package com.dwurdy.dawnmine.cave;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Checkpoint stations of a planned cave stack, as a pure function of the stack.
 *
 * <p>Every staircase down ends in a pinned, level landing on the layer below (see
 * {@link CaveStack}). Each of those stair feet is a checkpoint station: a 5x5 timber pad with a
 * barrel (the player's private Foreman's Dispatch) on one side and a lodestone (back to the
 * surface) on the other, both lit by a lantern. Station blocks are part of the terrain, written
 * with the chunk like the rest of the caves, so a reset rebuilds them with no extra work.
 *
 * <p>A station is planned for every staircase but is only offered for travel once someone in the
 * run has reached it; the server records that discovery (shared by everyone, like the run
 * itself). The hub is the station of the top layer, so layer 0 has none here.
 */
public final class CheckpointSites {
    /** Layer names players see, index = layer. */
    public static final String[] LAYER_NAMES = {"Upper Galleries", "Middle Descent", "Chaos Depths", "Nether Layer"};
    private static final String[] REGIONS = {"upper", "middle", "chaos", "nether"};
    /** Pad half-width: the pad and the safe zone are 5x5. */
    public static final int HALF = 2;
    /** No encounter or loot site is planned within this distance (x/z) of a station on its layer. */
    public static final int CLEARANCE = 10;

    /**
     * One station. {@code (x, y, z)} is the arrival (feet) block at the stair foot;
     * {@code (sideX, sideZ)} is the unit vector across the staircase, so the Dispatch barrel
     * stands at {@code feet + 2 * side} and the return lodestone at {@code feet - 2 * side}.
     */
    public record Site(String id, int layer, String region, String label, int x, int y, int z,
                       int sideX, int sideZ) {
        public int dispatchX() { return x + HALF * sideX; }
        public int dispatchZ() { return z + HALF * sideZ; }
        public int returnX() { return x - HALF * sideX; }
        public int returnZ() { return z - HALF * sideZ; }

        public boolean isDispatch(int bx, int by, int bz) {
            return by == y && bx == dispatchX() && bz == dispatchZ();
        }

        public boolean isReturn(int bx, int by, int bz) {
            return by == y && bx == returnX() && bz == returnZ();
        }

        /** True when a position lies on the pad's 5x5 footprint, feet to head height. */
        public boolean onPad(int bx, int by, int bz) {
            return Math.abs(bx - x) <= HALF && Math.abs(bz - z) <= HALF && by >= y - 1 && by <= y + 2;
        }
    }

    private final List<Site> sites = new ArrayList<>();
    private final List<String> palette = new ArrayList<>(List.of("minecraft:air"));
    private final Map<Long, int[]> columns = new HashMap<>();

    public List<Site> sites() {
        return sites;
    }

    /** Block ids indexed by the values in {@link #columns()}; index 0 is air. */
    public List<String> palette() {
        return palette;
    }

    /** Column key (see {@link CaveStack#key}) to {y, paletteIndex, ...} edits, applied last. */
    public Map<Long, int[]> columns() {
        return columns;
    }

    public Site byId(String id) {
        for (Site s : sites) {
            if (s.id().equals(id)) {
                return s;
            }
        }
        return null;
    }

    /** The station whose pad holds this position, or null. */
    public Site padAt(int x, int y, int z) {
        for (Site s : sites) {
            if (s.onPad(x, y, z)) {
                return s;
            }
        }
        return null;
    }

    /** True when a point of the given layer lies within {@code radius} (x/z) of one of its stations. */
    public boolean near(int layer, int x, int z, int radius) {
        for (Site s : sites) {
            if (s.layer() == layer && Math.abs(s.x() - x) <= radius && Math.abs(s.z() - z) <= radius) {
                return true;
            }
        }
        return false;
    }

    public static CheckpointSites plan(CaveStack stack) {
        CheckpointSites out = new CheckpointSites();
        Map<Long, TreeMap<Integer, Integer>> working = new HashMap<>();
        for (CaveStack.Descent d : stack.descents()) {
            int n = d.length() - 1;
            if (n < 1) {
                continue;
            }
            int layer = d.fromLayer() + 1;
            int x = d.xs()[n];
            int z = d.zs()[n];
            int y = d.floors()[n] + 1;
            int dx = Integer.compare(x, d.xs()[n - 1]);
            int dz = Integer.compare(z, d.zs()[n - 1]);
            // Across the direction of travel: the stair's 3 lanes are -1..1 on this axis, so the
            // consoles at +-2 stand just beside the staircase mouth, never in its way.
            int sideX = dx != 0 ? 0 : 1;
            int sideZ = dx != 0 ? 1 : 0;
            String compass = compass(x, z);
            String id = "l" + layer + "-" + d.name();
            // Coordinates make two stair feet in the same compass direction tell apart.
            String label = LAYER_NAMES[layer] + ", " + compass + " stair foot (" + x + ", " + z + ")";
            Site site = new Site(id, layer, REGIONS[layer], label, x, y, z, sideX, sideZ);
            out.sites.add(site);
            out.stamp(working, site);
        }
        for (var e : working.entrySet()) {
            int[] edits = new int[e.getValue().size() * 2];
            int i = 0;
            for (var cell : e.getValue().entrySet()) {
                edits[i++] = cell.getKey();
                edits[i++] = cell.getValue();
            }
            out.columns.put(e.getKey(), edits);
        }
        return out;
    }

    private void stamp(Map<Long, TreeMap<Integer, Integer>> working, Site s) {
        int floor = s.y() - 1;
        int ring = paletteIndex(ringBlock(s.layer()));
        int planks = paletteIndex("minecraft:spruce_planks");
        for (int dz = -HALF; dz <= HALF; dz++) {
            for (int dx = -HALF; dx <= HALF; dx++) {
                boolean edge = Math.abs(dx) == HALF || Math.abs(dz) == HALF;
                put(working, s.x() + dx, floor, s.z() + dz, edge ? ring : planks);
                for (int dy = 0; dy <= 2; dy++) {
                    put(working, s.x() + dx, s.y() + dy, s.z() + dz, 0);
                }
            }
        }
        int lantern = paletteIndex("minecraft:lantern");
        put(working, s.dispatchX(), s.y(), s.dispatchZ(), paletteIndex("minecraft:barrel[facing=up]"));
        put(working, s.dispatchX(), s.y() + 1, s.dispatchZ(), lantern);
        put(working, s.returnX(), s.y(), s.returnZ(), paletteIndex("minecraft:lodestone"));
        put(working, s.returnX(), s.y() + 1, s.returnZ(), lantern);
    }

    /** The pad's rim matches the layer's own rock, so the station reads as built into it. */
    private static String ringBlock(int layer) {
        return switch (layer) {
            case 1 -> "minecraft:polished_deepslate";
            case 2 -> "minecraft:polished_blackstone_bricks";
            default -> "minecraft:polished_basalt";
        };
    }

    private int paletteIndex(String block) {
        int i = palette.indexOf(block);
        if (i < 0) {
            palette.add(block);
            i = palette.size() - 1;
        }
        return i;
    }

    private static void put(Map<Long, TreeMap<Integer, Integer>> working, int x, int y, int z, int idx) {
        working.computeIfAbsent(CaveStack.key(x, z), k -> new TreeMap<>()).put(y, idx);
    }

    /** Eight-point compass direction of a position seen from the hub (north is -z). */
    public static String compass(int x, int z) {
        double deg = Math.toDegrees(Math.atan2(-z, x)); // 0 = east, 90 = north
        int octant = (int) Math.floorMod(Math.round(deg / 45.0), 8);
        return switch (octant) {
            case 0 -> "east";
            case 1 -> "north-east";
            case 2 -> "north";
            case 3 -> "north-west";
            case 4 -> "west";
            case 5 -> "south-west";
            case 6 -> "south";
            default -> "south-east";
        };
    }
}
