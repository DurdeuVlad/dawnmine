package com.dwurdy.dawnmine.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dwurdy.dawnmine.config.DawnmineConfig;
import com.electronwill.nightconfig.core.CommentedConfig;
import java.util.HashSet;
import java.util.Optional;
import net.neoforged.fml.config.IConfigSpec;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Every setting of the file can be read and changed in game, and the defaults are the mine as it always was. */
class ConfigKeysTest {
    /** Loads the defaults in memory, as the loader does with a new file. */
    @BeforeAll
    static void loadDefaults() throws ReflectiveOperationException {
        CommentedConfig config = CommentedConfig.inMemory();
        DawnmineConfig.SPEC.correct(config);
        var loaded = Class.forName("net.neoforged.fml.config.LoadedConfig").getDeclaredConstructors()[0];
        loaded.setAccessible(true);
        DawnmineConfig.SPEC.acceptConfig((IConfigSpec.ILoadedConfig) loaded.newInstance(config, null, null));
        ConfigKeys.save = () -> { };
    }

    private static ConfigKeys.Key key(String name) {
        return ConfigKeys.find(name).orElseThrow();
    }

    @Test
    void theFileAndTheCommandsKnowTheSameSettings() {
        assertEquals(new HashSet<>(DawnmineConfig.keys()), new HashSet<>(ConfigKeys.names()));
        assertEquals(DawnmineConfig.keys().size(), ConfigKeys.ALL.size());
    }

    @Test
    void everythingStartsAtItsDefaultAndEveryDefaultIsAccepted() {
        for (ConfigKeys.Key key : ConfigKeys.ALL) {
            assertTrue(key.isDefault(), key.name);
            if (!key.name.endsWith("Blocks") || key.name.startsWith("explosions") || key.name.startsWith("mobs")) {
                String text = key.defaultValue().equals("(empty)") ? "none" : key.defaultValue();
                assertEquals(Optional.empty(), key.set(text), key.name);
                assertTrue(key.isDefault(), key.name);
            }
        }
    }

    @Test
    void theDefaultRulesAreTheOnesTheMineAlwaysHad() {
        assertEquals("off", key("pvp").get());
        assertEquals("minecraft:torch,minecraft:soul_torch,minecraft:ladder", key("placeableBlocks").get());
        assertEquals("(empty)", key("breakableBlocks").get());
        assertEquals("normal", key("mobDrops").get());
        assertEquals("discovered", key("checkpointTravel").get());
        assertEquals("6", key("dispatchRows").get());
        assertEquals("every", key("resetDays").get());
        assertEquals("64", key("mineRegionRadiusChunks").get());
        assertEquals(com.dwurdy.dawnmine.cave.MineLayout.DEFAULT, DawnmineConfig.layout());
    }

    @Test
    void badValuesAreRefusedWithAReasonAndChangeNothing() {
        assertTrue(key("pvp").set("lava").isPresent());
        assertTrue(key("mobDrops").set("gold").isPresent());
        assertTrue(key("resetDays").set("someday").isPresent());
        assertTrue(key("staircasesPerLayer").set("13").orElseThrow().contains("2-12"));
        assertTrue(key("lampTrails").set("maybe").isPresent());
        assertTrue(key("structureSites").set("minecraft:mineshaft").isPresent());
        for (ConfigKeys.Key key : ConfigKeys.ALL) assertTrue(key.isDefault(), key.name);
    }

    @Test
    void valuesAreTidiedAndResetPutsTheDefaultBack() {
        ConfigKeys.Key pvp = key("pvp");
        assertEquals(Optional.empty(), pvp.set("Nether, chaos"));
        assertEquals("chaos,nether", pvp.get());
        assertFalse(pvp.isDefault());
        pvp.reset();
        assertEquals("off", pvp.get());
    }

    @Test
    void listEntriesAreAddedReplacedAndRemoved() {
        ConfigKeys.ListKey sites = (ConfigKeys.ListKey) key("structureSites");
        int before = sites.entries().size();
        assertEquals(Optional.empty(), sites.add("minecraft:mineshaft=9"));
        assertEquals(before, sites.entries().size(), "the same structure is not listed twice");
        assertTrue(sites.entries().contains("minecraft:mineshaft=9"));
        assertEquals(Optional.empty(), sites.remove("minecraft:mineshaft"));
        assertEquals(before - 1, sites.entries().size());
        assertTrue(sites.remove("minecraft:mineshaft").isPresent());
        assertEquals(Optional.empty(), sites.set("none"));
        assertEquals("(empty)", sites.get());
        sites.reset();
        assertTrue(sites.isDefault());
    }
}
