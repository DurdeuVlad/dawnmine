package com.dwurdy.dawnmine.cave;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LayerRockTest {
    private static final long SEED = 42L;
    private static final int MIN_Y = -160;
    private static final int HEIGHT = 480;
    private static final CaveStack STACK = CaveStack.plan(64, SEED);
    private static final LayerRock ROCK = new LayerRock(STACK, SEED);
    private static final LayerRock.Rock[] BASE = {LayerRock.Rock.STONE, LayerRock.Rock.DEEPSLATE,
            LayerRock.Rock.BLACKSTONE, LayerRock.Rock.NETHERRACK};

    /** Every floor and ceiling a player walks past: mostly the layer's own rock, with clear patches. */
    @Test
    void everyLayerShowsItsOwnRockWithPatches() {
        for (int layer = 0; layer < STACK.layers(); layer++) {
            CaveSheet sheet = STACK.sheet(layer);
            Map<LayerRock.Rock, Integer> seen = new EnumMap<>(LayerRock.Rock.class);
            int total = 0;
            for (int x = sheet.minX(); x <= sheet.maxX(); x += 7) {
                for (int z = sheet.minZ(); z <= sheet.maxZ(); z += 7) {
                    if (!sheet.isOpen(x, z)) {
                        continue;
                    }
                    LayerRock.Rock[] column = ROCK.column(x, z, MIN_Y, HEIGHT);
                    for (int y : new int[] {sheet.floorAt(x, z), sheet.ceilingAt(x, z)}) {
                        LayerRock.Rock rock = column[y - MIN_Y];
                        seen.merge(rock == null ? LayerRock.Rock.STONE : rock, 1, Integer::sum);
                        total++;
                    }
                }
            }
            double base = seen.getOrDefault(BASE[layer], 0) / (double) total;
            assertTrue(base > 0.55 && base < 0.9, "layer " + layer + " base rock share " + base + " of " + seen);
            assertTrue(seen.size() >= 3, "layer " + layer + " has no variety: " + seen);
        }
    }

    @Test
    void theWorldFloorAndEverythingAboveTheCavesStayPlain() {
        LayerRock.Rock[] column = ROCK.column(300, 300, MIN_Y, HEIGHT);
        for (int i = 0; i < 6; i++) {
            assertNull(column[i], "bedrock rule needs plain rock at " + (MIN_Y + i));
        }
        assertNull(column[HEIGHT - 1]);
    }

    @Test
    void sameSeedSameRock() {
        assertArrayEquals(ROCK.column(17, -230, MIN_Y, HEIGHT),
                new LayerRock(STACK, SEED).column(17, -230, MIN_Y, HEIGHT));
    }

    @Test
    void oresTakeTheVariantOfTheirLayer() {
        assertEquals("minecraft:iron_ore", OreRock.variant(0, "minecraft:deepslate_iron_ore"));
        assertEquals("create:deepslate_zinc_ore", OreRock.variant(1, "create:zinc_ore"));
        assertEquals("minecraft:deepslate_diamond_ore", OreRock.variant(2, "minecraft:deepslate_diamond_ore"));
        assertEquals("minecraft:nether_gold_ore", OreRock.variant(3, "minecraft:nether_gold_ore"));
    }
}
