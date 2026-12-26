package com.dwurdy.dawnmine.command;

import com.dwurdy.dawnmine.cave.CheckpointSites;
import com.dwurdy.dawnmine.config.DawnmineConfig;
import com.dwurdy.dawnmine.generation.OreCatalog;
import com.dwurdy.dawnmine.progression.ProgressionGraph;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What {@code /dawnmine progression} tells a player: what each layer of the mine holds with the
 * mods installed here, which pickaxe it takes, and what is worth making from it. Item names are
 * sent as translation keys, so everybody reads them in their own language.
 */
final class MineGuide {
    /** Names listed per pickaxe and layer before "and N more"; large packs have hundreds of ores. */
    static final int MAX_NAMES = 12;

    /** The weakest pickaxe that gets the drop, by the block tags of the installed pack. */
    enum Pickaxe {
        ANY("any pickaxe"), STONE("a stone pickaxe"), IRON("an iron pickaxe"), DIAMOND("a diamond pickaxe");

        private final String label;

        Pickaxe(String label) {
            this.label = label;
        }

        static Pickaxe forBlock(BlockState state) {
            if (state.is(BlockTags.NEEDS_DIAMOND_TOOL)) return DIAMOND;
            if (state.is(BlockTags.NEEDS_IRON_TOOL)) return IRON;
            return state.is(BlockTags.NEEDS_STONE_TOOL) ? STONE : ANY;
        }
    }

    private MineGuide() {}

    static List<Component> lines() {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.literal("=== What the mine holds ===").withStyle(ChatFormatting.GOLD));
        for (OreCatalog.Tier layer : OreCatalog.Tier.values()) {
            Map<Pickaxe, Set<ResourceLocation>> drops = dropsByPickaxe(OreCatalog.active().entries().values(), layer);
            if (drops.isEmpty()) continue;
            lines.add(Component.literal(CheckpointSites.LAYER_NAMES[layer.ordinal()]).withStyle(ChatFormatting.YELLOW));
            drops.forEach((pickaxe, items) -> lines.add(
                    Component.literal("  With " + pickaxe.label + ": ").append(names(items))));
        }
        List<Component> worthMaking = new ArrayList<>();
        for (ProgressionGraph.Upgrade upgrade : ProgressionGraph.active().upgrades()) {
            if (upgrade.hint().isEmpty()) continue;
            worthMaking.add(Component.literal("  ").append(name(upgrade.output())).append(": " + upgrade.hint()));
        }
        if (!worthMaking.isEmpty()) {
            lines.add(Component.literal("Worth making").withStyle(ChatFormatting.YELLOW));
            lines.addAll(worthMaking);
        }
        lines.add(Component.literal("Everything you carry out is yours to keep. The mine is new "
                + DawnmineConfig.resetDays().rhythm() + "."));
        return lines;
    }

    private static Map<Pickaxe, Set<ResourceLocation>> dropsByPickaxe(Collection<OreCatalog.Entry> entries,
                                                                      OreCatalog.Tier layer) {
        Map<Pickaxe, Set<ResourceLocation>> drops = new TreeMap<>();
        entries.stream()
                .filter(entry -> entry.tier() == layer && !entry.nativeDropItems().isEmpty())
                .sorted(Comparator.comparingInt(OreCatalog.Entry::weight).reversed()
                        .thenComparing(OreCatalog.Entry::blockId))
                .forEach(entry -> drops.computeIfAbsent(Pickaxe.forBlock(
                                BuiltInRegistries.BLOCK.get(entry.blockId()).defaultBlockState()),
                        pickaxe -> new LinkedHashSet<>()).addAll(entry.nativeDropItems()));
        return drops;
    }

    private static Component names(Set<ResourceLocation> items) {
        MutableComponent text = Component.empty();
        int shown = 0;
        for (ResourceLocation item : items) {
            if (shown == MAX_NAMES) {
                return text.append(" and " + (items.size() - shown) + " more");
            }
            if (shown++ > 0) text.append(", ");
            text.append(name(item));
        }
        return text;
    }

    static Component name(ResourceLocation item) {
        return Component.translatable(BuiltInRegistries.ITEM.get(item).getDescriptionId());
    }
}
