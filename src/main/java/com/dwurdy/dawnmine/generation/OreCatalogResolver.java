package com.dwurdy.dawnmine.generation;

import com.dwurdy.dawnmine.generation.OreCatalog.Entry;
import com.dwurdy.dawnmine.generation.OreCatalog.Kind;
import com.dwurdy.dawnmine.generation.OreCatalog.OreCatalogSnapshot;
import com.dwurdy.dawnmine.generation.OreCatalog.Tier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.TierSortingRegistry;

/**
 * Fits the declared ore catalog to the mods that are actually installed, so the mine works in any
 * pack: absent ores are left out, and unknown ores in the {@code forge:ores} convention tags are placed
 * by the tool they need (stone or less: upper, iron: middle, diamond: chaos; netherrack ores: nether).
 *
 * <p>Ores that need more than a diamond pickaxe and End ores stay out: they are the late-game goals
 * of the packs that have them, and a mine that restocks every day would give them away.
 */
final class OreCatalogResolver {
    /** Every found ore is rare next to the catalog's own, so a pack with many mods keeps its iron and coal. */
    static final int DISCOVERED_WEIGHT = 1;
    static final int DISCOVERED_VEIN = 2;

    enum Tool { ANY, STONE, IRON, DIAMOND, BEYOND_DIAMOND }

    enum Ground { OVERWORLD, NETHER, END }

    /** What the tags and the block itself say about one ore the catalog does not declare. */
    record TaggedOre(ResourceLocation blockId, Tool tool, Ground ground, boolean requiresCorrectTool,
                     List<ResourceLocation> drops, String unusableReason) { }

    private OreCatalogResolver() { }

    static OreCatalogSnapshot resolve(OreCatalogSnapshot declared, Predicate<ResourceLocation> blockExists,
                                      Predicate<ResourceLocation> itemExists,
                                      Predicate<ResourceLocation> entityExists,
                                      Collection<TaggedOre> tagged, boolean discovery, List<String> excluded) {
        Map<ResourceLocation, Entry> entries = new LinkedHashMap<>();
        List<ResourceLocation> skipped = new ArrayList<>();
        declared.entries().values().stream()
                .sorted(Comparator.comparing(entry -> entry.blockId().toString()))
                .forEach(entry -> {
                    List<ResourceLocation> drops = entry.nativeDropItems().stream().filter(itemExists).toList();
                    boolean usable = blockExists.test(entry.blockId())
                            && (entry.kind() == Kind.RESOURCE ? !drops.isEmpty()
                                    : entityExists.test(entry.encounterEntity()));
                    if (!usable) {
                        skipped.add(entry.blockId());
                        return;
                    }
                    entries.put(entry.blockId(), drops.size() == entry.nativeDropItems().size() ? entry
                            : new Entry(entry.blockId(), entry.tier(), entry.weight(), entry.maxVeinSize(),
                                    entry.kind(), entry.requiresCorrectTool(), entry.minimumTestedTool(),
                                    drops, entry.encounterEntity()));
                });
        TreeSet<ResourceLocation> discovered = new TreeSet<>();
        Map<ResourceLocation, String> ignored = new TreeMap<>();
        for (TaggedOre ore : tagged) {
            if (declared.entries().containsKey(ore.blockId())) {
                continue;
            }
            String reason = !discovery ? "ore discovery is off"
                    : isExcluded(ore.blockId(), excluded) ? "excluded in the config"
                    : ore.unusableReason() != null ? ore.unusableReason()
                    : ore.ground() == Ground.END ? "End ore"
                    : ore.tool() == Tool.BEYOND_DIAMOND ? "needs more than a diamond pickaxe"
                    : ore.drops().isEmpty() ? "has no item"
                    : null;
            if (reason != null) {
                ignored.put(ore.blockId(), reason);
                continue;
            }
            entries.put(ore.blockId(), new Entry(ore.blockId(), tierFor(ore), DISCOVERED_WEIGHT, DISCOVERED_VEIN,
                    Kind.RESOURCE, ore.requiresCorrectTool(), toolItem(ore.tool()), ore.drops(), null));
            discovered.add(ore.blockId());
        }
        return new OreCatalogSnapshot(entries, declared.errors(), skipped, discovered, ignored);
    }

    static Tier tierFor(TaggedOre ore) {
        if (ore.ground() == Ground.NETHER) {
            return Tier.NETHER;
        }
        return switch (ore.tool()) {
            case ANY, STONE -> Tier.UPPER;
            case IRON -> Tier.MIDDLE;
            case DIAMOND, BEYOND_DIAMOND -> Tier.CHAOS;
        };
    }

    /** Patterns are {@code modid:block} or {@code modid:*}. */
    static boolean isExcluded(ResourceLocation id, List<String> patterns) {
        for (String pattern : patterns) {
            if (pattern.equals(id.toString()) || pattern.equals(id.getNamespace() + ":*")) {
                return true;
            }
        }
        return false;
    }

    private static ResourceLocation toolItem(Tool tool) {
        return new ResourceLocation(switch (tool) {
            case ANY -> "wooden_pickaxe";
            case STONE -> "stone_pickaxe";
            case IRON -> "iron_pickaxe";
            case DIAMOND, BEYOND_DIAMOND -> "diamond_pickaxe";
        });
    }

    // ---------- live registries ----------

    static OreCatalogSnapshot resolveLive(OreCatalogSnapshot declared, boolean discovery, List<String> excluded) {
        Map<ResourceLocation, TaggedOre> tagged = new TreeMap<>();
        for (TagKey<Block> tag : OreCatalog.ORE_TAGS) {
            for (Holder<Block> holder : BuiltInRegistries.BLOCK.getTagOrEmpty(tag)) {
                ResourceLocation id = BuiltInRegistries.BLOCK.getKey(holder.value());
                tagged.computeIfAbsent(id, key -> describe(key, holder));
            }
        }
        return resolve(declared, BuiltInRegistries.BLOCK::containsKey, BuiltInRegistries.ITEM::containsKey,
                BuiltInRegistries.ENTITY_TYPE::containsKey, tagged.values(), discovery, excluded);
    }

    private static TaggedOre describe(ResourceLocation id, Holder<Block> holder) {
        BlockState state = holder.value().defaultBlockState();
        String unusable = null;
        if (state.hasBlockEntity()) {
            unusable = "has a block entity";
        } else if (holder.value() instanceof Fallable) {
            unusable = "falls like sand";
        } else if (!isFullCube(state)) {
            unusable = "is not a full block";
        }
        return new TaggedOre(id, toolFor(holder), groundFor(id, holder), state.requiresCorrectToolForDrops(),
                dropsFor(id, holder), unusable);
    }

    private static boolean isFullCube(BlockState state) {
        try {
            return state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        } catch (RuntimeException e) {
            return false; // a shape that needs a real world is not plain rock
        }
    }

    private static Tool toolFor(Holder<Block> holder) {
        BlockState state = holder.value().defaultBlockState();
        // Asks every tool tier of the installed mods, also those with their own needs_..._tool tags.
        if (state.requiresCorrectToolForDrops() && !TierSortingRegistry.isCorrectTierForDrops(Tiers.DIAMOND, state)
                || holder.is(TagKey.create(Registries.BLOCK,
                        new ResourceLocation("forge", "needs_netherite_tool")))) {
            return Tool.BEYOND_DIAMOND;
        }
        if (holder.is(BlockTags.NEEDS_DIAMOND_TOOL)) return Tool.DIAMOND;
        if (holder.is(BlockTags.NEEDS_IRON_TOOL)) return Tool.IRON;
        if (holder.is(BlockTags.NEEDS_STONE_TOOL)) return Tool.STONE;
        return Tool.ANY;
    }

    private static Ground groundFor(ResourceLocation id, Holder<Block> holder) {
        String path = id.getPath();
        if (holder.is(common("ores_in_ground/end_stone")) || path.startsWith("end_") || path.contains("end_stone")) {
            return Ground.END;
        }
        if (holder.is(common("ores_in_ground/netherrack")) || path.startsWith("nether_")
                || path.contains("netherrack") || path.contains("blackstone")) {
            return Ground.NETHER;
        }
        return Ground.OVERWORLD;
    }

    private static TagKey<Block> common(String path) {
        return TagKey.create(Registries.BLOCK, new ResourceLocation("forge", path));
    }

    /** What a mine mob carries for this ore: the raw material, gem or dust the common tags pair with it
     * (from the same mod when there is one), or the ore block itself. */
    private static List<ResourceLocation> dropsFor(ResourceLocation id, Holder<Block> holder) {
        List<String> materials = holder.tags()
                .map(TagKey::location)
                .filter(tag -> tag.getNamespace().equals("forge") && tag.getPath().startsWith("ores/"))
                .map(tag -> tag.getPath().substring("ores/".length()))
                .sorted().toList();
        for (String material : materials) {
            for (String kind : List.of("raw_materials/", "gems/", "dusts/")) {
                TagKey<Item> tag = TagKey.create(Registries.ITEM,
                        new ResourceLocation("forge", kind + material));
                List<ResourceLocation> items = new ArrayList<>();
                for (Holder<Item> item : BuiltInRegistries.ITEM.getTagOrEmpty(tag)) {
                    items.add(BuiltInRegistries.ITEM.getKey(item.value()));
                }
                if (!items.isEmpty()) {
                    return List.of(items.stream().sorted(Comparator
                            .comparing((ResourceLocation item) -> !item.getNamespace().equals(id.getNamespace()))
                            .thenComparing(ResourceLocation::toString)).findFirst().orElseThrow());
                }
            }
        }
        Item block = holder.value().asItem();
        return block == Items.AIR ? List.of() : List.of(BuiltInRegistries.ITEM.getKey(block));
    }
}
