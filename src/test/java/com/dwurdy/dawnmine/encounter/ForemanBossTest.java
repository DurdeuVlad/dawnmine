package com.dwurdy.dawnmine.encounter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ForemanBossTest {
    @Test
    void healthGrowsWithTheGroupUpToALimit() {
        assertEquals(300, ForemanBoss.healthFor(0));
        assertEquals(300, ForemanBoss.healthFor(1));
        assertEquals(600, ForemanBoss.healthFor(3));
        assertEquals(1000, ForemanBoss.healthFor(40));
    }

    @Test
    void theNightShiftComesAtTwoThirdsAndOneThird() {
        assertEquals(0, ForemanBoss.shiftsDue(1F));
        assertEquals(1, ForemanBoss.shiftsDue(0.6F));
        assertEquals(2, ForemanBoss.shiftsDue(0.3F));
    }
}
