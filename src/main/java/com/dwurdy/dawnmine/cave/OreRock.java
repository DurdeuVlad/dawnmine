package com.dwurdy.dawnmine.cave;

/** Names of the stone and deepslate variants of an ore, by the convention vanilla and most mods share. */
public final class OreRock {
    private static final String DEEPSLATE = "deepslate_";
    private static final int TOP_LAYER = 0;
    /** The bottom layer is netherrack: its ores have no such variants. */
    private static final int BOTTOM_LAYER = CavePlanner.LAYERS - 1;

    private OreRock() { }

    /** The id the ore would have in the rock of a layer; the block need not exist. */
    public static String variant(int layer, String blockId) {
        if (layer == BOTTOM_LAYER) {
            return blockId;
        }
        int colon = blockId.indexOf(':');
        String namespace = blockId.substring(0, colon + 1);
        String name = blockId.substring(colon + 1);
        boolean deep = name.startsWith(DEEPSLATE);
        if (layer == TOP_LAYER) {
            return deep ? namespace + name.substring(DEEPSLATE.length()) : blockId;
        }
        return deep ? blockId : namespace + DEEPSLATE + name;
    }
}
