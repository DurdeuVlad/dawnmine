package com.dwurdy.dawnmine.encounter;

import net.minecraft.nbt.CompoundTag;

/**
 * The mine's tags on mobs and arrows of a world saved by Forge on Minecraft 1.20.1: which run a mob
 * belongs to, its level, and whether it is the Foreman. Forge keeps them under {@code ForgeData}.
 * NeoForge only reads {@code NeoForgeData} and drops the rest on the next save.
 */
public final class OldMineTags {
    private static final String FORGE_DATA = "ForgeData";
    private static final String PREFIX = "dawnmine";

    private OldMineTags() { }

    /** Copies the mine's tags out of a saved entity, never over tags it already has here. */
    public static void adopt(CompoundTag current, CompoundTag saved) {
        CompoundTag old = saved.getCompound(FORGE_DATA);
        for (String key : old.getAllKeys()) {
            if (key.startsWith(PREFIX) && !current.contains(key)) {
                current.put(key, old.get(key).copy());
            }
        }
    }
}
