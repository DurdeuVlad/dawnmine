package com.dwurdy.dawnmine.cave;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CheckpointSitesTest {
    private static final long SEED = 1;
    private static final CaveStack STACK = CaveStack.plan(64, SEED);
    private static final CheckpointSites SITES = CheckpointSites.plan(STACK);

    @Test
    void everyStaircaseFootIsAStationOnTheLayerBelow() {
        assertEquals(STACK.descents().size(), SITES.sites().size());
        Set<String> ids = new HashSet<>();
        for (CheckpointSites.Site s : SITES.sites()) {
            assertTrue(ids.add(s.id()), "duplicate station id " + s.id());
            // MineRunData only accepts lower-case ids of letters, digits, '_' and '-'.
            assertTrue(s.id().matches("[a-z0-9_-]+") && s.id().length() <= 96, "bad id " + s.id());
            assertTrue(s.layer() >= 1 && s.layer() < STACK.layers(), "station on layer " + s.layer());
            assertFalse(s.label().contains("\u2014"), "label uses an em dash: " + s.label());
            assertTrue(s.label().length() <= 128, "label too long: " + s.label());
            assertEquals(1, Math.abs(s.sideX()) + Math.abs(s.sideZ()), "side must be a unit axis");
        }
        assertEquals(SITES.sites(), CheckpointSites.plan(STACK).sites(), "planning must be deterministic");
    }

    @Test
    void padsSitOnLevelOpenFloorWithHeadroom() {
        for (CheckpointSites.Site s : SITES.sites()) {
            CaveSheet sheet = STACK.sheet(s.layer());
            for (int dz = -CheckpointSites.HALF; dz <= CheckpointSites.HALF; dz++) {
                for (int dx = -CheckpointSites.HALF; dx <= CheckpointSites.HALF; dx++) {
                    int x = s.x() + dx;
                    int z = s.z() + dz;
                    assertTrue(sheet.isOpen(x, z), s.id() + ": pad column " + x + "," + z + " is not open cave");
                    assertEquals(s.y() - 1, sheet.floorAt(x, z), s.id() + ": pad floor is not level at " + x + "," + z);
                    assertTrue(sheet.heightAt(x, z) >= 3, s.id() + ": less than 3 blocks of headroom at " + x + "," + z);
                }
            }
        }
    }

    @Test
    void padsDoNotOverlapAndConsolesAreFindable() {
        for (CheckpointSites.Site a : SITES.sites()) {
            for (CheckpointSites.Site b : SITES.sites()) {
                if (a != b && a.layer() == b.layer()) {
                    assertTrue(Math.abs(a.x() - b.x()) > 2 * CheckpointSites.HALF
                                    || Math.abs(a.z() - b.z()) > 2 * CheckpointSites.HALF,
                            a.id() + " overlaps " + b.id());
                }
            }
            assertEquals(a, SITES.padAt(a.dispatchX(), a.y(), a.dispatchZ()));
            assertTrue(a.isDispatch(a.dispatchX(), a.y(), a.dispatchZ()));
            assertTrue(a.isReturn(a.returnX(), a.y(), a.returnZ()));
            assertFalse(a.isDispatch(a.x(), a.y(), a.z()), "the arrival block must stay clear");
            assertNotNull(SITES.byId(a.id()));
            int[] edits = SITES.columns().get(CaveStack.key(a.x(), a.z()));
            assertNotNull(edits, a.id() + ": no block edits at the arrival column");
        }
    }

    @Test
    void noEncounterOrLootWaitsOnAStation() {
        Landmarks landmarks = Landmarks.plan(STACK, SEED);
        EncounterSites encounters = EncounterSites.plan(STACK, landmarks, SEED);
        LootSites loot = LootSites.plan(STACK, landmarks, SEED);
        for (CheckpointSites.Site s : SITES.sites()) {
            for (EncounterSites.Site e : encounters.sites()) {
                if (e.layer() == s.layer() && e.kind().equals("patrol")) {
                    assertFalse(Math.abs(e.x() - s.x()) <= CheckpointSites.CLEARANCE
                            && Math.abs(e.z() - s.z()) <= CheckpointSites.CLEARANCE,
                            "patrol " + e.id() + " waits on station " + s.id());
                }
            }
            for (LootSites.Site l : loot.sites()) {
                if (l.layer() == s.layer()) {
                    assertFalse(Math.abs(l.x() - s.x()) <= CheckpointSites.HALF
                            && Math.abs(l.z() - s.z()) <= CheckpointSites.HALF,
                            "loot " + l.id() + " sits on station " + s.id());
                }
            }
        }
    }

    @Test
    void compassNamesFollowMinecraftAxes() {
        assertEquals("east", CheckpointSites.compass(100, 0));
        assertEquals("north", CheckpointSites.compass(0, -100));
        assertEquals("south-west", CheckpointSites.compass(-100, 100));
    }
}
