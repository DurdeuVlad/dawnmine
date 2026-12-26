package com.dwurdy.dawnmine.cave;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Which layout belongs to which run seed. Chunks are generated on many threads and know only the seed
 * of their run, so the run record notes the layout here before that seed is used.
 */
public final class SeedLayouts {
    private static final Map<Long, MineLayout> BY_SEED = new ConcurrentHashMap<>();

    private SeedLayouts() { }

    public static void use(long seed, MineLayout layout) {
        BY_SEED.put(seed, layout);
    }

    public static MineLayout of(long seed) {
        return BY_SEED.getOrDefault(seed, MineLayout.DEFAULT);
    }

    /** Forgets everything once a server has stopped. */
    public static void clear() {
        BY_SEED.clear();
    }
}
