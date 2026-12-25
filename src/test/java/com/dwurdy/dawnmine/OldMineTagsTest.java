package com.dwurdy.dawnmine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dwurdy.dawnmine.encounter.OldMineTags;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import org.junit.jupiter.api.Test;

/** Mobs written by Dawnmine for Forge on Minecraft 1.20.1. */
class OldMineTagsTest {
    private static final String FOREMAN = "{dawnmineForeman:1b,dawnmineRunId:\"2026-12-25-1\",dawnmineLevel:12}";

    @Test
    void takesOverTheTagsOfTheMineOnly() throws Exception {
        CompoundTag current = new CompoundTag();
        OldMineTags.adopt(current, TagParser.parseTag("{id:\"minecraft:wither_skeleton\",ForgeData:"
                + FOREMAN.replace("}", ",othermod:1b}") + "}"));
        assertEquals(TagParser.parseTag(FOREMAN), current);
    }

    @Test
    void keepsNewerTags() throws Exception {
        CompoundTag current = TagParser.parseTag("{dawnmineRunId:\"2026-12-26-1\"}");
        OldMineTags.adopt(current, TagParser.parseTag("{ForgeData:{dawnmineRunId:\"2026-12-25-1\"}}"));
        assertEquals("2026-12-26-1", current.getString("dawnmineRunId"));
    }
}
