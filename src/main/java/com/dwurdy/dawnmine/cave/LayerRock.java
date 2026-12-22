package com.dwurdy.dawnmine.cave;

/**
 * Which rock a cell of the mine is made of. The generator and the daily reset both ask here, so a
 * mine that was reset looks the same as a new one. Every layer has its own base rock over its whole
 * height, and patches of related rock on the surfaces a player can see.
 */
public final class LayerRock {
    public enum Rock {
        STONE, ANDESITE, GRANITE, DIRT, COBBLESTONE, MOSSY_COBBLESTONE,
        DEEPSLATE, TUFF, COBBLED_DEEPSLATE,
        BLACKSTONE, SMOOTH_BASALT, BASALT,
        NETHERRACK
    }

    private static final Rock[] BASE = {Rock.STONE, Rock.DEEPSLATE, Rock.BLACKSTONE, Rock.NETHERRACK};
    /** Kinds of patches per layer, the strongest first: the rock of the patch and the rock in its heart. */
    private static final Rock[][][] PATCHES = {
            {{Rock.COBBLESTONE, Rock.MOSSY_COBBLESTONE}, {Rock.ANDESITE, Rock.ANDESITE}, {Rock.GRANITE, Rock.DIRT}},
            {{Rock.TUFF, Rock.TUFF}, {Rock.COBBLED_DEEPSLATE, Rock.STONE}},
            {{Rock.SMOOTH_BASALT, Rock.SMOOTH_BASALT}, {Rock.DEEPSLATE, Rock.BASALT}},
            {{Rock.BASALT, Rock.BASALT}, {Rock.BLACKSTONE, Rock.SMOOTH_BASALT}}};

    /** Heights where one layer's rock gives way to the next, in the rock between their caves. */
    private static final int[] BORDER_Y = {21, -28, -63};
    /** How far a border wanders up and down; always less than the gap between the two layers. */
    private static final int[] BORDER_SWING = {2, 1, 3};
    /** The world floor keeps plain rock: the bedrock surface rule only replaces that. */
    private static final int KEEP_ABOVE_FLOOR = 6;
    /** Plain rock again above the caves of the top layer. */
    private static final int TOP_Y = 104;

    private static final int PATCH_SIZE_XZ = 9;
    private static final int PATCH_SIZE_Y = 6;
    private static final int BORDER_SIZE = 24;
    /** Noise above this makes a patch, per layer; the top layer has one kind more, so each is rarer. */
    private static final double[] PATCH_FROM = {0.69, 0.66, 0.66, 0.66};
    private static final double HEART_FROM = 0.76;
    /** Mining an ore block bares the rock behind it, so patches reach one block further than the surface. */
    private static final int SURFACE_DEPTH = 2;
    private static final int[][] NEIGHBOURS = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1},
            {2, 0}, {-2, 0}, {0, 2}, {0, -2}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    private final CaveStack stack;
    private final long seed;

    public LayerRock(CaveStack stack, long seed) {
        this.stack = stack;
        this.seed = seed;
    }

    /** The rock of one column, index 0 at {@code minY}; null means that the plain rock stays. */
    public Rock[] column(int x, int z, int minY, int height) {
        Rock[] rocks = new Rock[height];
        int from = minY + KEEP_ABOVE_FLOOR;
        int to = Math.min(minY + height - 1, TOP_Y);
        int[] borders = new int[BORDER_Y.length];
        for (int i = 0; i < borders.length; i++) {
            borders[i] = borderY(i, x, z);
        }
        for (int y = from; y <= to; y++) {
            Rock base = BASE[layerAt(borders, y)];
            rocks[y - minY] = base == Rock.STONE ? null : base;
        }
        for (int layer = 0; layer < Math.min(stack.layers(), BASE.length); layer++) {
            CaveSheet sheet = stack.sheet(layer);
            int low = Integer.MAX_VALUE;
            int high = Integer.MIN_VALUE;
            for (int[] n : NEIGHBOURS) {
                if (sheet.isOpen(x + n[0], z + n[1])) {
                    low = Math.min(low, sheet.floorAt(x + n[0], z + n[1]));
                    high = Math.max(high, sheet.ceilingAt(x + n[0], z + n[1]));
                }
            }
            for (int y = Math.max(from, low == Integer.MAX_VALUE ? to + 1 : low - SURFACE_DEPTH);
                    y <= Math.min(to, high + SURFACE_DEPTH); y++) {
                if (layerAt(borders, y) == layer) {
                    Rock patch = patch(layer, x, y, z);
                    if (patch != null) {
                        rocks[y - minY] = patch;
                    }
                }
            }
        }
        return rocks;
    }

    private static int layerAt(int[] borders, int y) {
        int layer = 0;
        while (layer < borders.length && y < borders[layer]) {
            layer++;
        }
        return layer;
    }

    /** The same in every run: a reset then has little rock to change. */
    private static int borderY(int border, int x, int z) {
        double wander = noise(0x5EA11L + border, x, 0, z, BORDER_SIZE, 1) * 2 - 1;
        return BORDER_Y[border] + (int) Math.round(wander * BORDER_SWING[border]);
    }

    private Rock patch(int layer, int x, int y, int z) {
        long salt = seed ^ (layer + 1) * 0x9E3779B97F4A7C15L;
        for (int kind = 0; kind < PATCHES[layer].length; kind++) {
            double strength = noise(salt ^ kind * 0xBF58476D1CE4E5B9L, x, y, z, PATCH_SIZE_XZ, PATCH_SIZE_Y);
            if (strength > PATCH_FROM[layer]) {
                return PATCHES[layer][kind][strength > HEART_FROM ? 1 : 0];
            }
        }
        return null;
    }

    /** Smooth value noise in 0..1. */
    private static double noise(long salt, int x, int y, int z, int sizeXz, int sizeY) {
        int cx = Math.floorDiv(x, sizeXz);
        int cy = Math.floorDiv(y, sizeY);
        int cz = Math.floorDiv(z, sizeXz);
        double fx = smooth((x - cx * sizeXz) / (double) sizeXz);
        double fy = smooth((y - cy * sizeY) / (double) sizeY);
        double fz = smooth((z - cz * sizeXz) / (double) sizeXz);
        double low = plane(salt, cx, cy, cz, fx, fz);
        return fy == 0 ? low : low + (plane(salt, cx, cy + 1, cz, fx, fz) - low) * fy;
    }

    private static double plane(long salt, int cx, int cy, int cz, double fx, double fz) {
        double a = corner(salt, cx, cy, cz);
        double b = corner(salt, cx + 1, cy, cz);
        double c = corner(salt, cx, cy, cz + 1);
        double d = corner(salt, cx + 1, cy, cz + 1);
        double near = a + (b - a) * fx;
        return near + (c + (d - c) * fx - near) * fz;
    }

    private static double corner(long salt, int x, int y, int z) {
        long h = salt ^ x * 0xC2B2AE3D27D4EB4FL ^ y * 0xD6E8FEB86659FD93L ^ z * 0x165667B19E3779F9L;
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        return ((h ^ (h >>> 31)) >>> 11) * 0x1.0p-53;
    }

    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }
}
