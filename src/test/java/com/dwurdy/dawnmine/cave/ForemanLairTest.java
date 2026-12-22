package com.dwurdy.dawnmine.cave;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ForemanLairTest {
    @Test
    void everyRunHasAReachableWideLairAwayFromSafeZones() {
        for (long seed : new long[] {1, 42, -7046029254386365396L}) {
            CaveStack stack = CaveStack.plan(64, seed);
            CheckpointSites checkpoints = CheckpointSites.plan(stack);
            ForemanLair lair = ForemanLair.plan(stack, checkpoints);
            assertNotNull(lair, "seed " + seed + " has no lair");
            assertEquals(lair, ForemanLair.plan(stack, checkpoints), "planning must be deterministic");
            int layer = stack.layers() - 1;
            CaveSheet sheet = stack.sheet(layer);
            assertTrue(sheet.isOpen(lair.x(), lair.z()));
            assertEquals(sheet.floorAt(lair.x(), lair.z()) + 1, lair.y());
            assertTrue(sheet.heightAt(lair.x(), lair.z()) >= ForemanLair.HEADROOM);
            assertTrue(Math.abs(lair.x()) + Math.abs(lair.z()) >= ForemanLair.HUB_CLEARANCE);
            assertFalse(checkpoints.near(layer, lair.x(), lair.z(), ForemanLair.CHECKPOINT_CLEARANCE));
            assertTrue(ForemanLair.openness(sheet, lair.x(), lair.z()) >= 45);
        }
    }
}
