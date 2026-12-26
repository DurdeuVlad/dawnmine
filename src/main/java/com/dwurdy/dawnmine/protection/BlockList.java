package com.dwurdy.dawnmine.protection;

import java.util.List;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.state.BlockState;

/** A list of blocks in the config: "modid:block", "#modid:tag", or "*" for every block. */
public final class BlockList {
    public static final String EVERY_BLOCK = "*";
    private static final String ENTRY = "\\*|#?[a-z0-9_.\\-]+:[a-z0-9_/.\\-]+";

    private BlockList() { }

    public static boolean isEntry(Object value) {
        return value instanceof String text && text.matches(ENTRY);
    }

    public static boolean contains(List<? extends String> entries, BlockState state) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        for (String entry : entries) {
            if (entry.equals(EVERY_BLOCK) || entry.equals(id.toString())) {
                return true;
            }
            if (entry.startsWith("#")) {
                ResourceLocation tag = ResourceLocation.tryParse(entry.substring(1));
                if (tag != null && state.is(TagKey.create(Registries.BLOCK, tag))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** What an operator typed as a list entry ("stone" means "minecraft:stone"), or nothing when this
     * server has no such block or tag. */
    public static Optional<String> entryFor(String typed) {
        String text = typed.trim().toLowerCase(java.util.Locale.ROOT);
        if (text.equals(EVERY_BLOCK)) {
            return Optional.of(text);
        }
        boolean tag = text.startsWith("#");
        ResourceLocation id = ResourceLocation.tryParse(tag ? text.substring(1) : text);
        if (id == null) {
            return Optional.empty();
        }
        boolean known = tag
                ? BuiltInRegistries.BLOCK.getTag(TagKey.create(Registries.BLOCK, id)).isPresent()
                : BuiltInRegistries.BLOCK.containsKey(id);
        return known ? Optional.of((tag ? "#" : "") + id) : Optional.empty();
    }
}
