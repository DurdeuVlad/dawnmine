package com.dwurdy.dawnmine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class SavedDimensionsTest {
    @Test
    void onlyOurDimensionIsLeftOut() {
        CompoundTag dimensions = new CompoundTag();
        for (String name : List.of("minecraft:overworld", "dawnmine:mine", "other:mine")) {
            dimensions.put(name, new CompoundTag());
        }
        CompoundTag settings = new CompoundTag();
        settings.put("dimensions", dimensions);
        CompoundTag levelData = new CompoundTag();
        levelData.put("WorldGenSettings", settings);

        SavedDimensions.leaveOutMine(levelData);

        assertEquals(Set.of("minecraft:overworld", "other:mine"), dimensions.getAllKeys());
    }

    @Test
    void dataWithoutDimensionsStaysAsItIs() {
        CompoundTag levelData = new CompoundTag();
        SavedDimensions.leaveOutMine(levelData);
        assertTrue(levelData.isEmpty());
    }
}
