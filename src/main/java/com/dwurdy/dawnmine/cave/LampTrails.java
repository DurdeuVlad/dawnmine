package com.dwurdy.dawnmine.cave;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Lit trails of the top layer, a pure function of the cave stack: from the hub's Mine Gate along the
 * shortest walk to the top of every staircase down. A newcomer steps out of the hub into the dark, so
 * the rule is one sentence: follow the lamps and you reach a way down. Deeper layers stay dark.
 *
 * <p>Lamps are part of the terrain, like checkpoint pads, so a reset rebuilds them with no extra work.
 * A lamp is a lantern on a post beside the path, or a torch on the path where a post would be in the way.
 */
public final class LampTrails {
    /** Blocks of walking between two lamps: from each lamp the next one is in sight and no step is dark. */
    public static final int SPACING = 10;
    private static final int REACH = 3;
    private static final int[][] NEIGHBOURS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    /** A lamp standing on the floor block at {@code floor}. */
    public record Lamp(int floor, boolean onPost) { }

    private final Map<Long, Lamp> lamps = new HashMap<>();
    private final Set<Long> path = new HashSet<>();

    /** Column key (see {@link CaveStack#key}) to the lamp in that column of the top layer. */
    public Map<Long, Lamp> lamps() { return lamps; }

    /** Column keys of the walk the lamps follow. */
    Set<Long> path() { return path; }

    public static LampTrails plan(CaveStack stack, Landmarks landmarks, LootSites loot, CheckpointSites checkpoints) {
        LampTrails out = new LampTrails();
        if (!stack.layout().lampTrails()) {
            return out;
        }
        CaveSheet sheet = stack.sheet(0);
        int gateX = 0;
        while (gateX <= sheet.maxX() && !sheet.isOpen(gateX, 0)) {
            gateX++;
        }
        int[] distance = WalkDistance.from(sheet, new int[][] {{gateX, 0}});
        Map<Long, Integer> lampSpots = new HashMap<>();
        for (CaveStack.Descent descent : stack.descents()) {
            if (descent.fromLayer() == 0) {
                out.trace(sheet, distance, descent.top(), lampSpots);
            }
        }
        for (long spot : lampSpots.keySet().stream().sorted().toList()) {
            int x = (int) (spot >> 32);
            int z = (int) spot;
            Long post = out.postBeside(stack, x, z, landmarks, loot, checkpoints);
            if (post != null) {
                out.lamps.put(post, new Lamp(sheet.floorAt((int) (post >> 32), (int) (long) post), true));
            } else if (free(stack, x, z, landmarks, loot, checkpoints)) {
                out.lamps.put(spot, new Lamp(sheet.floorAt(x, z), false));
            }
        }
        return out;
    }

    /** Walks back from a staircase to the gate, always downhill in distance; trails that meet share their lamps. */
    private void trace(CaveSheet sheet, int[] distance, CaveStack.Waypoint top, Map<Long, Integer> lampSpots) {
        int x = top.x();
        int z = top.z();
        int here = sheet.isOpen(x, z) ? distance[sheet.index(x, z)] : -1;
        while (here > 0 && path.add(CaveStack.key(x, z))) {
            int nextX = x;
            int nextZ = z;
            int next = here;
            for (int[] step : NEIGHBOURS) {
                int nx = x + step[0];
                int nz = z + step[1];
                if (!sheet.isOpen(nx, nz) || !sheet.isOpen(nx, z) || !sheet.isOpen(x, nz)) continue;
                int d = distance[sheet.index(nx, nz)];
                if (d >= 0 && d < next) {
                    next = d;
                    nextX = nx;
                    nextZ = nz;
                }
            }
            // Distances are tenths of a block: a lamp wherever the walk crosses a multiple of the spacing.
            if (here / (SPACING * 10) != next / (SPACING * 10)) {
                lampSpots.put(CaveStack.key(x, z), here);
            }
            if (next == here) return;
            x = nextX;
            z = nextZ;
            here = next;
        }
    }

    /** The closest column beside the walk where a post stands in nobody's way. */
    private Long postBeside(CaveStack stack, int x, int z, Landmarks landmarks, LootSites loot,
                            CheckpointSites checkpoints) {
        CaveSheet sheet = stack.sheet(0);
        Long best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (int dz = -REACH; dz <= REACH; dz++) {
            for (int dx = -REACH; dx <= REACH; dx++) {
                int px = x + dx;
                int pz = z + dz;
                int away = dx * dx + dz * dz;
                if (away < 4 || away >= bestDistance || !free(stack, px, pz, landmarks, loot, checkpoints)
                        || sheet.heightAt(px, pz) < 3 || !roomAround(sheet, px, pz)) continue;
                best = CaveStack.key(px, pz);
                bestDistance = away;
            }
        }
        return best;
    }

    /** Open floor on all sides and off the walk, so that a post never narrows a passage. */
    private boolean roomAround(CaveSheet sheet, int x, int z) {
        if (path.contains(CaveStack.key(x, z))) return false;
        for (int[] step : NEIGHBOURS) {
            if (!sheet.isOpen(x + step[0], z + step[1]) || path.contains(CaveStack.key(x + step[0], z + step[1]))) {
                return false;
            }
        }
        return true;
    }

    private static boolean free(CaveStack stack, int x, int z, Landmarks landmarks, LootSites loot,
                                CheckpointSites checkpoints) {
        long key = CaveStack.key(x, z);
        return stack.sheet(0).isOpen(x, z) && loot.atColumn(0, x, z) == null && stack.tubeSpans(x, z) == null
                && stack.stairTreadsAt(x, z).isEmpty() && !landmarks.columns().containsKey(key)
                && !checkpoints.columns().containsKey(key);
    }
}
