package com.dwurdy.dawnmine.cave;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LampTrailsTest {
    private static LampTrails plan(CaveStack stack, long seed) {
        Landmarks landmarks = Landmarks.plan(stack, seed);
        return LampTrails.plan(stack, landmarks, LootSites.plan(stack, landmarks, seed), CheckpointSites.plan(stack));
    }

    /** From the gate, hopping only between lamps in sight of each other, a player gets to every staircase. */
    @ParameterizedTest
    @ValueSource(longs = {1, -7046029254386359768L})
    void followingTheLampsLeadsFromTheGateToEveryStaircase(long seed) {
        CaveStack stack = CaveStack.plan(64, seed);
        LampTrails trails = plan(stack, seed);
        Set<Long> reached = new HashSet<>();
        ArrayDeque<Long> open = new ArrayDeque<>();
        open.add(CaveStack.key(26, 0));
        int hop = LampTrails.SPACING * 2 + 6;
        while (!open.isEmpty()) {
            long at = open.poll();
            for (long lamp : trails.lamps().keySet()) {
                if (!reached.contains(lamp) && Math.hypot((lamp >> 32) - (at >> 32), (int) lamp - (int) at) <= hop) {
                    reached.add(lamp);
                    open.add(lamp);
                }
            }
        }
        assertEquals(trails.lamps().size(), reached.size(), "lamps cut off from the gate");
        for (CaveStack.Descent descent : stack.descents()) {
            if (descent.fromLayer() != 0) continue;
            assertTrue(reached.stream().anyMatch(lamp -> Math.hypot((lamp >> 32) - descent.top().x(),
                    (int) (long) lamp - descent.top().z()) <= hop), "no lamp at " + descent.top());
        }
        System.out.println("  lamps " + trails.lamps().size() + ", on posts "
                + trails.lamps().values().stream().filter(LampTrails.Lamp::onPost).count());
    }

    @Test
    void lampsStandOnTheFloorAndPostsLeaveTheWalkFree() {
        CaveStack stack = CaveStack.plan(64, 1);
        LampTrails trails = plan(stack, 1);
        CaveSheet sheet = stack.sheet(0);
        for (Map.Entry<Long, LampTrails.Lamp> lamp : trails.lamps().entrySet()) {
            int x = (int) (lamp.getKey() >> 32);
            int z = (int) (long) lamp.getKey();
            assertTrue(sheet.isOpen(x, z));
            assertEquals(sheet.floorAt(x, z), lamp.getValue().floor());
            assertTrue(!lamp.getValue().onPost() || !trails.path().contains(lamp.getKey()), "post on the walk");
        }
    }

    @Test
    void patrolsAreRareAtTheGateAndFullFarOutAndBelow() {
        assertEquals(EncounterSites.GATE_CHANCE, EncounterSites.chance(0, 60, 0));
        assertEquals(EncounterSites.TOP_LAYER_CHANCE, EncounterSites.chance(0, 700, 0));
        assertTrue(EncounterSites.chance(0, 150, 0) < EncounterSites.chance(0, 300, 0));
        assertEquals(EncounterSites.CELL_CHANCE, EncounterSites.chance(1, 60, 0));
        assertFalse(EncounterSites.chance(0, 0, 0) <= 0);
    }
}
