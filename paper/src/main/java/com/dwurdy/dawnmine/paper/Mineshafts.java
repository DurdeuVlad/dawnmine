package com.dwurdy.dawnmine.paper;

import com.dwurdy.dawnmine.cave.CavePlanner;
import com.dwurdy.dawnmine.cave.CaveSheet;
import com.dwurdy.dawnmine.cave.CaveStack;
import com.dwurdy.dawnmine.cave.CheckpointSites;
import com.dwurdy.dawnmine.cave.Landmarks;
import com.dwurdy.dawnmine.cave.LootSites;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

/**
 * The mine's mineshafts, as a pure function of the seed. The mod lets the game lay out its own mineshafts and
 * moves them into the rock beside a cave; plugins cannot move them, so the plugin draws its own: timbered tunnels
 * with rails, cobwebs and chests that start at a cave wall, branch through rock and break into caves again.
 * Every tunnel hangs on one that starts in a cave, so none is out of reach. Mine rock can't be broken.
 */
final class Mineshafts {
    static final String ID = "minecraft:mineshaft";
    static final List<String> PALETTE = List.of("minecraft:air", "minecraft:oak_planks",
            "minecraft:oak_fence[east=true]", "minecraft:oak_fence[west=true]", "minecraft:oak_fence[south=true]",
            "minecraft:oak_fence[north=true]", "minecraft:rail[shape=east_west]", "minecraft:rail[shape=north_south]", "minecraft:cobweb",
            "minecraft:chest[facing=west]", "minecraft:chest[facing=east]", "minecraft:chest[facing=north]",
            "minecraft:chest[facing=south]", "minecraft:lantern[hanging=true]");
    private static final int AIR = 0;
    private static final int PLANKS = 1;
    private static final int FENCE = 2;
    private static final int RAIL = 6;
    private static final int WEB = 8;
    private static final int CHEST = 9;
    private static final int LANTERN = 13;
    /** East, west, south, north. */
    private static final int[][] WAYS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int BAY = 5;
    private static final int CLEAR = 3;
    private static final int HUB_HALF = 48;
    private static final int HUB_DISTANCE = 120;
    private static final int ATTEMPTS = 64;
    /** Of this many layouts that fit, the one with the most tunnel is built. */
    private static final int LAYOUTS = 6;
    private static final int MIN_BAYS = 10;
    private static final int GOOD_BAYS = 40;
    private static final int MAX_TUNNELS = 24;

    /** A chest in a tunnel, which gets the loot of its layer. */
    record Chest(int layer, int x, int y, int z) {
        String id() {
            return "shaft:" + x + ":" + y + ":" + z;
        }
    }

    private final CaveStack stack;
    private final int edge;
    /** Columns where no tunnel may run: stairs, checkpoints, landmarks and chests with some room around them. */
    private final Map<Long, List<int[]>> keepOut = new HashMap<>();
    private final Map<Long, int[]> columns = new HashMap<>();
    private final List<Chest> chests = new ArrayList<>();
    private int count;

    /** One end of a tunnel, from which the next ones start. */
    private record End(int x, int y, int z, int way, int depth) { }

    private Mineshafts(CaveStack stack, int radiusChunks) {
        this.stack = stack;
        edge = radiusChunks * 16 - 8;
    }

    /** Column key to {y, palette index, ...}. */
    Map<Long, int[]> columns() {
        return columns;
    }

    List<Chest> chests() {
        return chests;
    }

    /** How many were placed. */
    int count() {
        return count;
    }

    static Mineshafts plan(CaveStack stack, Landmarks landmarks, LootSites loot, CheckpointSites checkpoints,
                           long seed, int radiusChunks, int wanted) {
        Mineshafts out = new Mineshafts(stack, radiusChunks);
        if (wanted <= 0) {
            return out;
        }
        out.keepClear(landmarks, loot, checkpoints);
        for (int i = 0; i < wanted; i++) {
            Random random = new Random(seed ^ 0x4D53484654L + i);
            Shaft best = null;
            int fitting = 0;
            for (int attempt = 0; attempt < ATTEMPTS && fitting < LAYOUTS; attempt++) {
                Shaft shaft = out.dig(random);
                if (shaft != null && shaft.bays >= MIN_BAYS) {
                    fitting++;
                    if (best == null || shaft.bays > best.bays) {
                        best = shaft;
                    }
                    if (best.bays >= GOOD_BAYS) {
                        break;
                    }
                }
            }
            if (best != null) {
                out.build(best);
            }
        }
        return out;
    }

    private void keepClear(Landmarks landmarks, LootSites loot, CheckpointSites checkpoints) {
        for (CaveStack.Descent d : stack.descents()) {
            for (int i = 0; i < d.length(); i++) {
                block(d.xs()[i] - 1 - CLEAR, d.xs()[i] + 1 + CLEAR, d.zs()[i] - 1 - CLEAR, d.zs()[i] + 1 + CLEAR,
                        d.floors()[i] - CLEAR, d.floors()[i] + CaveStack.TUBE_HEIGHT + CLEAR);
            }
        }
        int half = CheckpointSites.HALF + CLEAR;
        for (CheckpointSites.Site s : checkpoints.sites()) {
            block(s.x() - half, s.x() + half, s.z() - half, s.z() + half, s.y() - 1 - CLEAR, s.y() + 2 + CLEAR);
        }
        for (Landmarks.Placement p : landmarks.placements()) {
            block(p.minX() - CLEAR, p.maxX() + CLEAR, p.minZ() - CLEAR, p.maxZ() + CLEAR, p.y() - 1 - CLEAR,
                    p.y() + 8 + CLEAR);
        }
        for (LootSites.Site s : loot.sites()) {
            block(s.x() - 1, s.x() + 1, s.z() - 1, s.z() + 1, s.y() - 1, s.y() + 1);
        }
    }

    private void block(int x0, int x1, int z0, int z1, int low, int high) {
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                List<int[]> spans = keepOut.computeIfAbsent(CaveStack.key(x, z), k -> new ArrayList<>(1));
                if (spans.stream().noneMatch(span -> span[0] <= low && span[1] >= high)) {
                    spans.add(new int[] {low, high});
                }
            }
        }
    }

    /** One layout while it is drawn. */
    private static final class Shaft {
        final int layer;
        final Map<Long, TreeMap<Integer, Integer>> blocks = new HashMap<>();
        final Set<Long> floor = new HashSet<>();
        final List<Chest> chests = new ArrayList<>();
        int bays;

        Shaft(int layer) {
            this.layer = layer;
        }

        void set(int x, int y, int z, int block) {
            blocks.computeIfAbsent(CaveStack.key(x, z), k -> new TreeMap<>()).put(y, block);
        }
    }

    private void build(Shaft shaft) {
        count++;
        chests.addAll(shaft.chests);
        shaft.blocks.forEach((key, blocks) -> {
            int[] old = columns.getOrDefault(key, new int[0]);
            int[] edits = java.util.Arrays.copyOf(old, old.length + 2 * blocks.size());
            int i = old.length;
            for (var block : blocks.entrySet()) {
                edits[i++] = block.getKey();
                edits[i++] = block.getValue();
            }
            columns.put(key, edits);
            keepOut.computeIfAbsent(key, k -> new ArrayList<>(1))
                    .add(new int[] {blocks.firstKey() - CLEAR, blocks.lastKey() + CLEAR});
        });
    }

    /** Draws a mineshaft from a random cave wall, or null when the place has none. */
    private Shaft dig(Random random) {
        int layer = random.nextInt(stack.layers());
        CaveSheet sheet = stack.sheet(layer);
        CavePlanner.Spec band = CavePlanner.Spec.layer(layer, (edge + 8) / 16);
        for (int tries = 0; tries < 60; tries++) {
            int x = sheet.minX() + random.nextInt(sheet.sizeX());
            int z = sheet.minZ() + random.nextInt(sheet.sizeZ());
            int way = random.nextInt(WAYS.length);
            if (!sheet.isOpen(x, z) || Math.abs(x) + Math.abs(z) < HUB_DISTANCE) {
                continue;
            }
            int[] step = WAYS[way];
            while (sheet.isOpen(x + step[0], z + step[1])) {
                x += step[0];
                z += step[1];
            }
            int y = sheet.floorAt(x, z) + 1;
            Shaft shaft = new Shaft(layer);
            ArrayDeque<End> ends = new ArrayDeque<>(List.of(new End(x, y, z, way, 0)));
            int tunnels = 0;
            while (!ends.isEmpty() && tunnels < MAX_TUNNELS) {
                End end = ends.poll();
                if (tunnel(shaft, sheet, band, end, ends, random)) {
                    tunnels++;
                } else if (end.depth() == 0) {
                    break;
                }
            }
            if (shaft.bays > 0) {
                return shaft;
            }
        }
        return null;
    }

    /** Digs one tunnel of a few bays and lists the ends it leaves; false when not one bay fits. */
    private boolean tunnel(Shaft shaft, CaveSheet sheet, CavePlanner.Spec band, End from, ArrayDeque<End> ends,
                           Random random) {
        int[] step = WAYS[from.way()];
        int bays = 3 + random.nextInt(4);
        // A tunnel on the way may slope, one block down or up for each step, as in the game's own shafts.
        int slope = from.depth() > 0 && random.nextInt(5) == 0 ? random.nextBoolean() ? 1 : -1 : 0;
        boolean rails = random.nextInt(3) > 0;
        int x = from.x();
        int y = from.y();
        int z = from.z();
        int dug = 0;
        boolean opened = false;
        while (dug < bays && !opened) {
            int fits = fits(shaft, sheet, band, x, y, z, step, slope);
            if (fits < 0) {
                break;
            }
            // The first bay starts in a cave, so only a later one opens onto the next cave.
            opened = fits > 0 && (from.depth() > 0 || dug > 0);
            bay(shaft, sheet, x, y, z, step, from.way(), slope, rails, random);
            x += step[0] * BAY;
            z += step[1] * BAY;
            y += slope * BAY;
            slope = 0;
            dug++;
        }
        shaft.bays += dug;
        if (dug == 0 || opened) {
            return dug > 0;
        }
        boolean stopped = dug < bays;
        int before = ends.size();
        if (from.depth() < 8) {
            for (int way = 0; way < WAYS.length; way++) {
                boolean back = WAYS[way][0] == -step[0] && WAYS[way][1] == -step[1];
                if (!back && !(stopped && way == from.way()) && random.nextInt(3) > 0) {
                    // A side tunnel starts in the wall, one block off the middle.
                    int off = way == from.way() ? 0 : 1;
                    ends.add(new End(x + WAYS[way][0] * off, y, z + WAYS[way][1] * off, way, from.depth() + 1));
                }
            }
        }
        if ((stopped || ends.size() == before) && random.nextInt(5) < 2) {
            shaft.set(x, y, z, CHEST + from.way());
            shaft.chests.add(new Chest(shaft.layer, x, y, z));
        }
        return true;
    }

    /**
     * Whether the bay after this point can be dug: -1 when it can't, 1 when it breaks into a cave at a height one
     * can walk through, 0 when it stays in rock.
     */
    private int fits(Shaft shaft, CaveSheet sheet, CavePlanner.Spec band, int x, int y, int z, int[] step, int slope) {
        int open = 0;
        for (int i = 1; i <= BAY; i++) {
            int floor = y + slope * i;
            for (int side = -1; side <= 1; side++) {
                int cx = x + step[0] * i + step[1] * side;
                int cz = z + step[1] * i + step[0] * side;
                long key = CaveStack.key(cx, cz);
                if (Math.abs(cx) > edge || Math.abs(cz) > edge || Math.abs(cx) <= HUB_HALF && Math.abs(cz) <= HUB_HALF
                        || floor - 2 <= band.bandMinY() || floor + 4 >= band.bandMaxY()
                        || shaft.floor.contains(key)) {
                    return -1;
                }
                for (int[] span : keepOut.getOrDefault(key, List.of())) {
                    if (floor - 1 <= span[1] && floor + 3 >= span[0]) {
                        return -1;
                    }
                }
                for (int layer = 0; layer < stack.layers(); layer++) {
                    CaveSheet cave = stack.sheet(layer);
                    if (!meets(cave, cx, cz, floor)) {
                        continue;
                    }
                    if (cave != sheet || Math.abs(cave.floorAt(cx, cz) + 1 - floor) > 1) {
                        return -1;
                    }
                    open++;
                }
            }
        }
        return open >= BAY ? 1 : 0;
    }

    /** Whether the cave is open at a tunnel's height here; tunnels may pass above and below caves. */
    private static boolean meets(CaveSheet cave, int x, int z, int floor) {
        return cave.isOpen(x, z) && cave.floorAt(x, z) <= floor + 3 && cave.ceilingAt(x, z) >= floor - 1;
    }

    private void bay(Shaft shaft, CaveSheet sheet, int x, int y, int z, int[] step, int way, int slope, boolean rails,
                     Random random) {
        boolean lantern = random.nextInt(4) == 0;
        for (int i = 1; i <= BAY; i++) {
            int floor = y + slope * i;
            for (int side = -1; side <= 1; side++) {
                int cx = x + step[0] * i + step[1] * side;
                int cz = z + step[1] * i + step[0] * side;
                boolean cave = meets(sheet, cx, cz, floor);
                shaft.floor.add(CaveStack.key(cx, cz));
                boolean web = random.nextInt(24) == 0;
                boolean rail = random.nextInt(10) < 7;
                if (cave) {
                    continue;
                }
                // A sloping tunnel is one higher, so nobody hits their head on the way.
                for (int up = 0; up < (slope == 0 ? 3 : 4); up++) {
                    shaft.set(cx, floor + up, cz, AIR);
                }
                if (slope != 0) {
                    continue;
                }
                if (i == 3) {
                    shaft.set(cx, floor + 2, cz, PLANKS);
                    if (side != 0) {
                        // Joined to the wall, as the game does it.
                        int out = side * (step[0] + step[1]);
                        int fence = FENCE + (step[0] != 0 ? 2 : 0) + (out > 0 ? 0 : 1);
                        shaft.set(cx, floor, cz, fence);
                        shaft.set(cx, floor + 1, cz, fence);
                    }
                } else if (web && side != 0) {
                    shaft.set(cx, floor + 2, cz, WEB);
                }
                if (side == 0 && rails && rail) {
                    shaft.set(cx, floor, cz, RAIL + (step[0] != 0 ? 0 : 1));
                }
                if (side == 0 && i == 4 && lantern) {
                    shaft.set(cx, floor + 2, cz, LANTERN);
                }
            }
        }
    }
}
