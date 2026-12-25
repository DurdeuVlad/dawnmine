package com.dwurdy.dawnmine.gametest;

import java.util.Objects;
import net.minecraft.gametest.framework.GameTestHelper;

/** The value comparison that {@link GameTestHelper} itself only has since Minecraft 1.20.5. */
public final class GameTestValues {
    private GameTestValues() { }

    public static <N> void assertValueEqual(GameTestHelper helper, N actual, N expected, String valueName) {
        helper.assertTrue(Objects.equals(actual, expected),
                "Expected " + valueName + " to be " + expected + ", but was " + actual);
    }
}
