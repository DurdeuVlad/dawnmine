package com.dwurdy.dawnmine.protection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PvpRuleTest {
    @Test
    void readsWordsAndLayers() {
        assertEquals(PvpRule.OFF, PvpRule.parse("false").orElseThrow());
        assertEquals(PvpRule.ALL, PvpRule.parse("On").orElseThrow());
        assertEquals(PvpRule.ALL, PvpRule.parse("upper,middle,chaos,nether").orElseThrow());
        assertEquals("chaos,nether", PvpRule.parse("nether, chaos").orElseThrow().toString());
        for (String bad : new String[] {"", ",", "chaos,", "deep", null}) {
            assertTrue(PvpRule.parse(bad).isEmpty(), "accepted " + bad);
        }
    }

    @Test
    void layersFollowTheHeight() {
        PvpRule deep = PvpRule.parse("chaos,nether").orElseThrow();
        assertFalse(deep.allowsAt(60));
        assertFalse(deep.allowsAt(0));
        assertTrue(deep.allowsAt(-40));
        assertTrue(deep.allowsAt(-90));
        assertEquals("Chaos Depths, Nether Layer", deep.layerNames());
    }

    @Test
    void theTravelLockCountsDownAndEnds() {
        assertEquals(10, TravelLock.secondsLeft(1_000, 1_000, 10));
        assertEquals(1, TravelLock.secondsLeft(1_000, 10_500, 10));
        assertEquals(0, TravelLock.secondsLeft(1_000, 11_000, 10));
        assertEquals(0, TravelLock.secondsLeft(1_000, 1_000, 0));
    }

    @Test
    void listEntriesAreIdsTagsOrEverything() {
        assertTrue(BlockList.isEntry("minecraft:stone"));
        assertTrue(BlockList.isEntry("#minecraft:planks"));
        assertTrue(BlockList.isEntry("*"));
        assertFalse(BlockList.isEntry("stone"));
        assertFalse(BlockList.isEntry("Minecraft:Stone"));
        assertFalse(BlockList.isEntry(3));
    }
}
