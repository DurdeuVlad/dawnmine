package com.dwurdy.dawnmine;

import net.minecraft.nbt.CompoundTag;

/**
 * Minecraft 1.20.1 writes every dimension into level.dat, and then refuses to open the world when the mod of
 * one of them is gone. Dawnmine needs no such entry: the game adds the dimension from the mod's own data
 * whenever a world is opened. So it is left out, and the world still opens without Dawnmine.
 */
public final class SavedDimensions {
    private SavedDimensions() {
    }

    /** @param levelData what is about to be written into level.dat */
    public static void leaveOutMine(CompoundTag levelData) {
        levelData.getCompound("WorldGenSettings").getCompound("dimensions").remove(Dawnmine.MOD_ID + ":mine");
    }
}
