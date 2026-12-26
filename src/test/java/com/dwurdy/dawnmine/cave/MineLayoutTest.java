package com.dwurdy.dawnmine.cave;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MineLayoutTest {
    @Test
    void savesReadsBackAndFallsBackToTheDefault() {
        MineLayout layout = new MineLayout(4, 130, 50, 0, 20, false);
        assertEquals(layout, MineLayout.parse(layout.save()));
        assertEquals(MineLayout.DEFAULT, MineLayout.parse(""));
        assertEquals(MineLayout.DEFAULT, MineLayout.parse("4,x,1,1,1,1"));
        assertEquals(new MineLayout(12, 50, 0, 140, 130, true), new MineLayout(99, 1, -5, 999, 999, true));
    }

    @Test
    void theLayoutShapesThePlan() {
        MineLayout small = new MineLayout(3, 60, 0, 0, 0, false);
        CaveStack stack = CaveStack.plan(48, 7L, small);
        for (int layer = 0; layer < CavePlanner.LAYERS - 1; layer++) {
            int at = layer;
            assertEquals(3, stack.descents().stream().filter(d -> d.fromLayer() == at).count());
        }
        Landmarks landmarks = Landmarks.plan(stack, 7L);
        assertTrue(landmarks.placements().isEmpty());
        LootSites loot = LootSites.plan(stack, landmarks, 7L);
        assertTrue(EncounterSites.plan(stack, landmarks, 7L).sites().isEmpty());
        assertTrue(LampTrails.plan(stack, landmarks, loot, CheckpointSites.plan(stack)).lamps().isEmpty());
    }

    @Test
    void theDefaultLayoutIsThePlanWithoutOne() {
        CaveStack before = CaveStack.plan(64, 42L);
        CaveStack now = CaveStack.plan(64, 42L, MineLayout.DEFAULT);
        assertEquals(before.descents().size(), now.descents().size());
        for (int x = -900; x < 900; x += 7) {
            for (int z = -900; z < 900; z += 7) {
                for (int layer = 0; layer < CavePlanner.LAYERS; layer++) {
                    assertEquals(before.sheet(layer).isOpen(x, z), now.sheet(layer).isOpen(x, z));
                }
            }
        }
    }
}
