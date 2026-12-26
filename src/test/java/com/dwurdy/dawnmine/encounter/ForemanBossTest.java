package com.dwurdy.dawnmine.encounter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ForemanBossTest {
    @Test
    void healthGrowsWithTheGroupUpToALimit() {
        assertEquals(300, ForemanBoss.healthFor(0, 300, 150, 1000));
        assertEquals(300, ForemanBoss.healthFor(1, 300, 150, 1000));
        assertEquals(600, ForemanBoss.healthFor(3, 300, 150, 1000));
        assertEquals(1000, ForemanBoss.healthFor(40, 300, 150, 1000));
        assertEquals(500, ForemanBoss.healthFor(1, 800, 0, 500));
    }

    @Test
    void theNightShiftComesAtTwoThirdsAndOneThird() {
        assertEquals(0, ForemanBoss.shiftsDue(1F));
        assertEquals(1, ForemanBoss.shiftsDue(0.6F));
        assertEquals(2, ForemanBoss.shiftsDue(0.3F));
    }
}
