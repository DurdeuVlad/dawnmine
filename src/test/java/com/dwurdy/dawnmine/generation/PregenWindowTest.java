package com.dwurdy.dawnmine.generation;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PregenWindowTest {
    private static final long QUIET = 2_000_000L;
    private static final long BUSY = 60_000_000L;

    @Test
    void slowsDownForABusyServerAndMoreForUnsavedChunksButNeverStops() {
        int full = MineGenerator.pregenWindow(QUIET, 1_000);
        int busy = MineGenerator.pregenWindow(BUSY, 1_000);
        int saving = MineGenerator.pregenWindow(QUIET, 8_000);
        assertTrue(full > busy && busy > saving, full + " > " + busy + " > " + saving);
        assertTrue(saving > 0, "chunks held by others would stop the preparation for good");
        assertTrue(MineGenerator.pregenWindow(BUSY, 8_000) == saving, "unsaved chunks count first");
    }
}
