package com.dwurdy.dawnmine.generation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dwurdy.dawnmine.generation.OreCatalog.OreCatalogSnapshot;
import com.dwurdy.dawnmine.generation.OreCatalog.Tier;
import com.dwurdy.dawnmine.generation.OreCatalogResolver.Ground;
import com.dwurdy.dawnmine.generation.OreCatalogResolver.TaggedOre;
import com.dwurdy.dawnmine.generation.OreCatalogResolver.Tool;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class OreCatalogResolverTest {
    private static final Predicate<ResourceLocation> VANILLA_ONLY = id -> id.getNamespace().equals("minecraft");
    private static final Predicate<ResourceLocation> ANY = id -> true;

    private static OreCatalogSnapshot bundled() throws Exception {
        try (var in = OreCatalogResolverTest.class.getResourceAsStream("/data/dawnmine/ore_catalog/standard.json")) {
            return OreCatalog.parseSnapshot(Map.of(id("dawnmine:standard"),
                    JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))));
        }
    }

    @Test
    void aServerWithoutAnyOtherModGetsACompleteMine() throws Exception {
        OreCatalogSnapshot active = OreCatalogResolver.resolve(bundled(), VANILLA_ONLY, VANILLA_ONLY, VANILLA_ONLY,
                List.of(), true, List.of());
        assertTrue(active.entries().keySet().stream().allMatch(VANILLA_ONLY));
        for (Tier tier : Tier.values()) {
            assertFalse(active.entries(tier).isEmpty(), "no ore in " + tier);
        }
        assertEquals(bundled().entries().size(), active.entries().size() + active.skipped().size());
        assertTrue(active.completeness(Set.of(), active.entries().keySet(), Set.of(),
                Set.copyOf(active.entries().values().stream().flatMap(e -> e.nativeDropItems().stream()).toList()))
                .complete());
    }

    @Test
    void thePackThatHasEveryModKeepsItsCatalogUntouched() throws Exception {
        OreCatalogSnapshot active = OreCatalogResolver.resolve(bundled(), ANY, ANY, ANY, List.of(), true, List.of());
        assertEquals(bundled().entries(), active.entries());
        assertEquals(bundled().fingerprint(), active.fingerprint());
    }

    @Test
    void unknownOresAreLayeredByTheToolTheyNeed() throws Exception {
        OreCatalogSnapshot active = resolve(true, List.of(),
                ore("a:tin_ore", Tool.STONE, Ground.OVERWORLD),
                ore("a:lead_ore", Tool.IRON, Ground.OVERWORLD),
                ore("a:iridium_ore", Tool.DIAMOND, Ground.OVERWORLD),
                ore("a:nether_sulfur_ore", Tool.ANY, Ground.NETHER));
        assertEquals(Tier.UPPER, active.entries().get(id("a:tin_ore")).tier());
        assertEquals(Tier.MIDDLE, active.entries().get(id("a:lead_ore")).tier());
        assertEquals(Tier.CHAOS, active.entries().get(id("a:iridium_ore")).tier());
        assertEquals(Tier.NETHER, active.entries().get(id("a:nether_sulfur_ore")).tier());
        assertEquals(4, active.discovered().size());
        assertEquals(1, active.entries().get(id("a:tin_ore")).weight());
    }

    @Test
    void lateGameUnsafeAndExcludedOresStayOutWithAReason() throws Exception {
        OreCatalogSnapshot active = resolve(true, List.of("b:*", "a:tin_ore"),
                ore("a:end_ore", Tool.IRON, Ground.END),
                ore("a:allthemodium_ore", Tool.BEYOND_DIAMOND, Ground.OVERWORLD),
                ore("a:tin_ore", Tool.STONE, Ground.OVERWORLD),
                ore("b:lead_ore", Tool.IRON, Ground.OVERWORLD),
                new TaggedOre(id("a:machine_ore"), Tool.IRON, Ground.OVERWORLD, true, List.of(id("a:x")),
                        "has a block entity"),
                new TaggedOre(id("a:ghost_ore"), Tool.IRON, Ground.OVERWORLD, true, List.of(), null));
        assertTrue(active.discovered().isEmpty());
        assertEquals(6, active.ignored().size());
        assertEquals("excluded in the config", active.ignored().get(id("b:lead_ore")));
        assertEquals("has a block entity", active.ignored().get(id("a:machine_ore")));
    }

    @Test
    void discoveryCanBeTurnedOffAndNeverOverridesTheCatalog() throws Exception {
        assertTrue(resolve(false, List.of(), ore("a:tin_ore", Tool.STONE, Ground.OVERWORLD)).discovered().isEmpty());
        OreCatalogSnapshot active = resolve(true, List.of(), ore("minecraft:coal_ore", Tool.DIAMOND, Ground.OVERWORLD));
        assertEquals(bundled().entries().get(id("minecraft:coal_ore")), active.entries().get(id("minecraft:coal_ore")));
    }

    private static OreCatalogSnapshot resolve(boolean discovery, List<String> excluded, TaggedOre... ores)
            throws Exception {
        return OreCatalogResolver.resolve(bundled(), ANY, ANY, ANY, List.of(ores), discovery, excluded);
    }

    private static TaggedOre ore(String block, Tool tool, Ground ground) {
        return new TaggedOre(id(block), tool, ground, true, List.of(id("a:raw")), null);
    }

    private static ResourceLocation id(String value) {
        return ResourceLocation.parse(value);
    }
}
