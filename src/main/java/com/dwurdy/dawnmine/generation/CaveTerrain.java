package com.dwurdy.dawnmine.generation;

import com.dwurdy.dawnmine.cave.CavePlanner;
import com.dwurdy.dawnmine.cave.CaveSheet;
import com.dwurdy.dawnmine.cave.CaveStack;
import com.dwurdy.dawnmine.cave.Landmarks;
import com.dwurdy.dawnmine.cave.LayerRock;
import com.dwurdy.dawnmine.cave.OreRock;
import com.dwurdy.dawnmine.cave.MineLayout;
import com.dwurdy.dawnmine.cave.OreField;
import com.dwurdy.dawnmine.cave.SeedLayouts;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.chunk.ChunkAccess;

/**
 * Applies the run's planned cave stack (three layers joined by descent tunnels) to terrain.
 * The stack is a pure function of the run seed, the shell size and the run's layout, so chunk generation,
 * restarts and the daily reset all see the same caves with nothing to record: the reset's
 * "restore to baseline" step simply regenerates them from the new run's seed.
 */
public final class CaveTerrain {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState COBBLESTONE = Blocks.COBBLESTONE.defaultBlockState();
    private static final BlockState MOSSY_COBBLESTONE = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
    private static final BlockState ANDESITE = Blocks.ANDESITE.defaultBlockState();
    private static final BlockState GRANITE = Blocks.GRANITE.defaultBlockState();
    private static final BlockState DIRT = Blocks.DIRT.defaultBlockState();
    private static final BlockState NETHERRACK = Blocks.NETHERRACK.defaultBlockState();
    private static final BlockState BASALT = Blocks.BASALT.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState DEEPSLATE = Blocks.DEEPSLATE.defaultBlockState();
    private static final BlockState TUFF = Blocks.TUFF.defaultBlockState();
    private static final BlockState COBBLED_DEEPSLATE = Blocks.COBBLED_DEEPSLATE.defaultBlockState();
    private static final BlockState BLACKSTONE = Blocks.BLACKSTONE.defaultBlockState();
    private static final BlockState SMOOTH_BASALT = Blocks.SMOOTH_BASALT.defaultBlockState();
    private static final BlockState[] LAMP_POST = {Blocks.SPRUCE_FENCE.defaultBlockState(),
            Blocks.LANTERN.defaultBlockState()};
    private static final BlockState[] LAMP_TORCH = {Blocks.TORCH.defaultBlockState()};
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    /** Least-recently-used cache; each value (including a failure) is shared by every waiter. */
    private static final java.util.LinkedHashMap<String, CompletableFuture<CaveStack>> CACHE =
            new java.util.LinkedHashMap<>(8, 0.75f, true);
    private static final int CACHE_SIZE = 4;

    private CaveTerrain() { }

    private static String key(long seed, int shellRadiusChunks) {
        return key(seed, shellRadiusChunks, SeedLayouts.of(seed));
    }

    private static String key(long seed, int shellRadiusChunks, MineLayout layout) {
        return seed + ":" + shellRadiusChunks + ":" + layout.save();
    }

    /** The ore field for a stack with the block of each ore resolved once. */
    private record Ores(OreField field, BlockState[] states, String fingerprint) { }

    /** The landmark plan for a stack with every palette entry resolved once. */
    private record Marks(Landmarks plan, BlockState[] states, com.dwurdy.dawnmine.cave.EncounterSites sites,
                         com.dwurdy.dawnmine.cave.LootSites loot,
                         com.dwurdy.dawnmine.cave.CheckpointSites checkpoints, BlockState[] checkpointStates,
                         com.dwurdy.dawnmine.cave.ForemanLair foreman,
                         com.dwurdy.dawnmine.cave.LampTrails lamps) { }

    private static final java.util.IdentityHashMap<CaveStack, CompletableFuture<Marks>> MARK_PLANS =
            new java.util.IdentityHashMap<>();
    /** The marks used last with their stack, in one value so that no thread can pair a stack with another's marks. */
    private record LastMarks(CaveStack stack, Marks marks) { }
    private static volatile LastMarks lastMarks;

    /** The landmarks of a stack: planned once per stack outside any lock; the current and previous run are held. */
    private static Marks marks(CaveStack stack, long seed) {
        LastMarks fast = lastMarks;
        if (fast != null && fast.stack() == stack) {
            return fast.marks();
        }
        CompletableFuture<Marks> future;
        boolean planner = false;
        synchronized (MARK_PLANS) {
            future = MARK_PLANS.get(stack);
            if (future == null) {
                future = new CompletableFuture<>();
                if (MARK_PLANS.size() >= 2) {
                    MARK_PLANS.clear();
                }
                MARK_PLANS.put(stack, future);
                planner = true;
            }
        }
        if (planner) {
            try {
                Landmarks plan = Landmarks.plan(stack, seed);
                BlockState[] states = new BlockState[plan.palette().size()];
                for (int i = 0; i < states.length; i++) {
                    states[i] = net.minecraft.commands.arguments.blocks.BlockStateParser.parseForBlock(
                            net.minecraft.core.registries.BuiltInRegistries.BLOCK.asLookup(),
                            plan.palette().get(i), false).blockState();
                }
                com.dwurdy.dawnmine.cave.CheckpointSites checkpoints =
                        com.dwurdy.dawnmine.cave.CheckpointSites.plan(stack);
                BlockState[] checkpointStates = new BlockState[checkpoints.palette().size()];
                for (int i = 0; i < checkpointStates.length; i++) {
                    checkpointStates[i] = net.minecraft.commands.arguments.blocks.BlockStateParser.parseForBlock(
                            net.minecraft.core.registries.BuiltInRegistries.BLOCK.asLookup(),
                            checkpoints.palette().get(i), false).blockState();
                }
                com.dwurdy.dawnmine.cave.LootSites loot = com.dwurdy.dawnmine.cave.LootSites.plan(stack, plan, seed);
                future.complete(new Marks(plan, states, com.dwurdy.dawnmine.cave.EncounterSites.plan(stack, plan, seed),
                        loot, checkpoints, checkpointStates,
                        com.dwurdy.dawnmine.cave.ForemanLair.plan(stack, checkpoints),
                        com.dwurdy.dawnmine.cave.LampTrails.plan(stack, plan, loot, checkpoints)));
            } catch (Throwable t) {
                LOGGER.error("[dawnmine] landmark planning failed for seed {}", seed, t);
                future.completeExceptionally(t);
            }
        }
        Marks made = future.join();
        lastMarks = new LastMarks(stack, made);
        return made;
    }

    /** Frees the plans of earlier runs (a stack is tens of MB) once the mine of this seed is finished. */
    static void keepOnly(long seed, int shellRadiusChunks) {
        CompletableFuture<CaveStack> kept;
        synchronized (CACHE) {
            CACHE.keySet().retainAll(java.util.Set.of(key(seed, shellRadiusChunks)));
            kept = CACHE.get(key(seed, shellRadiusChunks));
        }
        CaveStack stack = kept == null || !kept.isDone() || kept.isCompletedExceptionally() ? null : kept.join();
        synchronized (MARK_PLANS) {
            MARK_PLANS.keySet().removeIf(held -> held != stack);
        }
        synchronized (ORES) {
            ORES.keySet().removeIf(held -> held != stack);
        }
        LastMarks last = lastMarks;
        if (last != null && last.stack() != stack) {
            lastMarks = null;
        }
    }

    /** How many cave plans are held in memory. */
    static int plansHeld() {
        synchronized (CACHE) {
            return CACHE.size();
        }
    }

    /** Frees every held plan (a stack is tens of MB) once a server has stopped. */
    public static void clear() {
        synchronized (CACHE) {
            CACHE.clear();
        }
        synchronized (MARK_PLANS) {
            MARK_PLANS.clear();
        }
        synchronized (ORES) {
            ORES.clear();
        }
        SeedLayouts.clear();
        lastMarks = null;
    }

    /** The run's caves, or null while they are still being planned. */
    public static CaveStack stackIfReady(long seed, int shellRadiusChunks) {
        CompletableFuture<CaveStack> planned;
        synchronized (CACHE) {
            planned = CACHE.get(key(seed, shellRadiusChunks));
        }
        return planned == null || !planned.isDone() || planned.isCompletedExceptionally() ? null : planned.join();
    }

    /** The boss's cavern, or null while the run is still being planned or when no cavern is wide enough. */
    public static com.dwurdy.dawnmine.cave.ForemanLair foremanLairIfReady(long seed, int shellRadiusChunks) {
        CompletableFuture<CaveStack> stackFuture;
        synchronized (CACHE) {
            stackFuture = CACHE.get(key(seed, shellRadiusChunks));
        }
        if (stackFuture == null || !stackFuture.isDone() || stackFuture.isCompletedExceptionally()) {
            return null;
        }
        CompletableFuture<Marks> marksFuture;
        synchronized (MARK_PLANS) {
            marksFuture = MARK_PLANS.get(stackFuture.join());
        }
        if (marksFuture == null || !marksFuture.isDone() || marksFuture.isCompletedExceptionally()) {
            return null;
        }
        return marksFuture.join().foreman();
    }

    /** Encounter sites of the run, or null while its stack and landmarks are still being planned (never blocks). */
    public static com.dwurdy.dawnmine.cave.EncounterSites sitesIfReady(long seed, int shellRadiusChunks) {
        CompletableFuture<CaveStack> stackFuture;
        synchronized (CACHE) {
            stackFuture = CACHE.get(key(seed, shellRadiusChunks));
        }
        if (stackFuture == null || !stackFuture.isDone() || stackFuture.isCompletedExceptionally()) {
            return null;
        }
        CompletableFuture<Marks> marksFuture;
        synchronized (MARK_PLANS) {
            marksFuture = MARK_PLANS.get(stackFuture.join());
        }
        if (marksFuture == null || !marksFuture.isDone() || marksFuture.isCompletedExceptionally()) {
            return null;
        }
        return marksFuture.join().sites();
    }

    /** Checkpoint stations of the run, or null while its stack is still being planned (never blocks). */
    public static com.dwurdy.dawnmine.cave.CheckpointSites checkpointsIfReady(long seed, int shellRadiusChunks) {
        CompletableFuture<CaveStack> stackFuture;
        synchronized (CACHE) {
            stackFuture = CACHE.get(key(seed, shellRadiusChunks));
        }
        if (stackFuture == null || !stackFuture.isDone() || stackFuture.isCompletedExceptionally()) {
            return null;
        }
        CompletableFuture<Marks> marksFuture;
        synchronized (MARK_PLANS) {
            marksFuture = MARK_PLANS.get(stackFuture.join());
        }
        if (marksFuture == null || !marksFuture.isDone() || marksFuture.isCompletedExceptionally()) {
            return null;
        }
        return marksFuture.join().checkpoints();
    }

    /** Loot sites of the run, or null while its stack and landmarks are still being planned. */
    public static com.dwurdy.dawnmine.cave.LootSites lootSitesIfReady(long seed, int shellRadiusChunks) {
        CompletableFuture<CaveStack> stackFuture;
        synchronized (CACHE) {
            stackFuture = CACHE.get(key(seed, shellRadiusChunks));
        }
        if (stackFuture == null || !stackFuture.isDone() || stackFuture.isCompletedExceptionally()) {
            return null;
        }
        CompletableFuture<Marks> marksFuture;
        synchronized (MARK_PLANS) {
            marksFuture = MARK_PLANS.get(stackFuture.join());
        }
        if (marksFuture == null || !marksFuture.isDone() || marksFuture.isCompletedExceptionally()) {
            return null;
        }
        return marksFuture.join().loot();
    }

    /** Encounter sites of a stack (blocking: plans on first use), for the census. */
    public static com.dwurdy.dawnmine.cave.EncounterSites encounterSites(CaveStack stack, long seed) {
        return marks(stack, seed).sites();
    }

    /** Loot sites of a stack (blocking: plans on first use), for the census. */
    public static com.dwurdy.dawnmine.cave.LootSites lootSites(CaveStack stack, long seed) {
        return marks(stack, seed).loot();
    }

    /** Checkpoint stations of a stack (blocking: plans on first use). */
    public static com.dwurdy.dawnmine.cave.CheckpointSites checkpoints(CaveStack stack, long seed) {
        return marks(stack, seed).checkpoints();
    }

    /** Placed landmarks of a stack, for the census and later systems. */
    public static Landmarks landmarks(CaveStack stack, long seed) {
        return marks(stack, seed).plan();
    }

    private static final java.util.IdentityHashMap<CaveStack, Ores> ORES = new java.util.IdentityHashMap<>();

    /** Ore veins for a stack, built from the active catalogue (layer i uses ore tier i). */
    private static Ores ores(CaveStack stack, long seed) {
        OreCatalog.OreCatalogSnapshot catalog = OreCatalog.active();
        synchronized (ORES) {
            Ores held = ORES.get(stack);
            if (held != null) {
                return held; // pinned for the stack lifetime: a catalogue reload never changes a run's ore
            }
            List<List<OreField.Ore>> tables = new ArrayList<>();
            OreCatalog.Tier[] tiers = OreCatalog.Tier.values();
            // M14a: one real catalog tier per cave layer (upper/middle/chaos/nether) - no more
            // reusing the deepest tier's table for a layer beyond the catalog's own tiers.
            if (tiers.length != CavePlanner.LAYERS) {
                throw new IllegalStateException("OreCatalog.Tier has " + tiers.length
                        + " values but the cave stack has " + CavePlanner.LAYERS + " layers");
            }
            double[] veinsPerCell = new double[CavePlanner.LAYERS];
            for (int layer = 0; layer < CavePlanner.LAYERS; layer++) {
                OreCatalog.Tier tier = tiers[layer];
                List<OreField.Ore> table = new ArrayList<>();
                for (OreCatalog.Entry e : catalog.resourceEntries(tier)) {
                    String blockId = e.blockId().toString();
                    OreRarity.Range size = OreRarity.sizeFor(blockId);
                    int weight = e.weight();
                    int sizeMin = size.min();
                    int sizeMax = size.max();
                    // M14b: an admin's per-block override replaces weight and/or vein size,
                    // leaving whichever half wasn't set at the shipped value.
                    var override = com.dwurdy.dawnmine.config.DawnmineOverrides.ore(tier.id(), blockId);
                    if (override.isPresent()) {
                        var o = override.get();
                        if (o.weight() != null) weight = o.weight();
                        if (o.veinMin() != null) sizeMin = o.veinMin();
                        if (o.veinMax() != null) sizeMax = o.veinMax();
                    }
                    table.add(new OreField.Ore(inLayerRock(layer, blockId, catalog), weight, sizeMin, sizeMax));
                }
                tables.add(table);
                veinsPerCell[layer] = com.dwurdy.dawnmine.config.DawnmineOverrides.density(tier.id())
                        .orElse(OreField.VEINS_PER_CELL[Math.min(layer, OreField.VEINS_PER_CELL.length - 1)]);
            }
            OreField field = new OreField(stack, seed, tables, veinsPerCell);
            int n = field.oreCount();
            BlockState[] states = new BlockState[n];
            for (int i = 0; i < n; i++) {
                states[i] = net.minecraft.core.registries.BuiltInRegistries.BLOCK
                        .get(net.minecraft.resources.ResourceLocation.parse(field.ore(i).id())).defaultBlockState();
            }
            Ores made = new Ores(field, states, catalog.fingerprint());
            if (!catalog.entries().isEmpty()) { // never pin the empty catalogue seen before data loads
                if (ORES.size() >= 2) {
                    ORES.clear(); // each held field pins its stack: keep the current and previous run only
                }
                ORES.put(stack, made);
            }
            return made;
        }
    }

    /** The variant of an ore that fits the rock of a layer: stone ores in the top layer, deepslate ores
     * in the dark rock of the two layers below. Only variants the catalogue knows can be mined. */
    private static String inLayerRock(int layer, String blockId, OreCatalog.OreCatalogSnapshot catalog) {
        String variant = OreRock.variant(layer, blockId);
        return catalog.entries().containsKey(net.minecraft.resources.ResourceLocation.parse(variant))
                ? variant : blockId;
    }

    /** The ore veins the caves of a run were carved with. */
    static OreField oreField(CaveStack stack, long seed) {
        return ores(stack, seed).field();
    }

    /** The cave stack for a run seed inside a shell of the given radius (cached; planning takes seconds). */
    public static CaveStack stack(long seed, int shellRadiusChunks) {
        MineLayout layout = SeedLayouts.of(seed);
        String key = key(seed, shellRadiusChunks, layout);
        CompletableFuture<CaveStack> future;
        boolean planner = false;
        synchronized (CACHE) {
            future = CACHE.get(key);
            if (future == null) {
                future = new CompletableFuture<>();
                CACHE.put(key, future);
                planner = true;
                while (CACHE.size() > CACHE_SIZE) {
                    CACHE.remove(CACHE.keySet().iterator().next()); // least recently used
                }
            }
        }
        if (planner) {
            try {
                future.complete(CaveStack.plan(shellRadiusChunks, seed, layout));
            } catch (Throwable t) {
                // keep the failed future cached: waiters fail at once instead of each re-planning
                LOGGER.error("[dawnmine] cave stack planning failed for seed {} shell {}", seed,
                        shellRadiusChunks, t);
                future.completeExceptionally(t);
            }
        }
        return future.join();
    }

    /** Plans the stack on a background thread so the first chunk or reset step does not wait for it. */
    public static void prepareAsync(long seed, int shellRadiusChunks) {
        CompletableFuture.runAsync(() -> marks(stack(seed, shellRadiusChunks), seed))
                .exceptionally(t -> {
                    LOGGER.error("[dawnmine] background cave planning failed", t);
                    return null;
                });
    }

    /** True once the caves and landmarks of a seed are planned (or their planning failed, which the caller
     * then sees); starts the planning in the background when nobody did yet. Until then every chunk of the
     * mine waits for the plan, so nothing on the server thread may ask for one. */
    public static boolean plannedOrStarted(long seed, int shellRadiusChunks) {
        CompletableFuture<CaveStack> stackFuture;
        synchronized (CACHE) {
            stackFuture = CACHE.get(key(seed, shellRadiusChunks));
        }
        if (stackFuture == null) {
            prepareAsync(seed, shellRadiusChunks);
            return false;
        }
        if (!stackFuture.isDone() || stackFuture.isCompletedExceptionally()) {
            return stackFuture.isDone();
        }
        CompletableFuture<Marks> marksFuture;
        synchronized (MARK_PLANS) {
            marksFuture = MARK_PLANS.get(stackFuture.join());
        }
        if (marksFuture == null) {
            prepareAsync(seed, shellRadiusChunks);
            return false;
        }
        return marksFuture.isDone();
    }

    /** A real stair block for one tread of a staircase descent, facing the direction of travel. */
    private static BlockState stairState(CaveStack.StairTread tread) {
        Direction facing = tread.dx() > 0 ? Direction.EAST : tread.dx() < 0 ? Direction.WEST
                : tread.dz() > 0 ? Direction.SOUTH : Direction.NORTH;
        return Blocks.COBBLESTONE_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, facing)
                .setValue(StairBlock.HALF, Half.BOTTOM);
    }

    private static BlockState rockState(LayerRock.Rock rock) {
        return switch (rock) {
            case STONE -> STONE;
            case ANDESITE -> ANDESITE;
            case GRANITE -> GRANITE;
            case DIRT -> DIRT;
            case COBBLESTONE -> COBBLESTONE;
            case MOSSY_COBBLESTONE -> MOSSY_COBBLESTONE;
            case DEEPSLATE -> DEEPSLATE;
            case TUFF -> TUFF;
            case COBBLED_DEEPSLATE -> COBBLED_DEEPSLATE;
            case BLACKSTONE -> BLACKSTONE;
            case SMOOTH_BASALT -> SMOOTH_BASALT;
            case BASALT -> BASALT;
            case NETHERRACK -> NETHERRACK;
        };
    }

    /** Opens the planned cave cells inside one freshly filled chunk. */
    public static void carve(ChunkAccess chunk, CaveStack stack, long seed) {
        int minX = chunk.getPos().getMinBlockX();
        int minZ = chunk.getPos().getMinBlockZ();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        LayerRock layerRock = new LayerRock(stack, seed);
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                int x = minX + dx;
                int z = minZ + dz;
                LayerRock.Rock[] rocks = layerRock.column(x, z, chunk.getMinBuildHeight(), chunk.getHeight());
                for (int i = 0; i < rocks.length; i++) {
                    // the bedrock shell around the mine is already there and stays
                    if (rocks[i] != null
                            && chunk.getBlockState(pos.set(x, chunk.getMinBuildHeight() + i, z)) == STONE) {
                        chunk.setBlockState(pos, rockState(rocks[i]), false);
                    }
                }
                for (int layer = 0; layer < stack.layers(); layer++) {
                    CaveSheet sheet = stack.sheet(layer);
                    if (!sheet.isOpen(x, z)) {
                        continue;
                    }
                    int floor = sheet.floorAt(x, z);
                    int top = floor + sheet.heightAt(x, z);
                    for (int y = floor + 1; y <= top; y++) {
                        chunk.setBlockState(pos.set(x, y, z), AIR, false);
                    }
                }
                int[] spans = stack.tubeSpans(x, z);
                if (spans != null) {
                    for (int i = 0; i < spans.length; i += 2) {
                        for (int y = spans[i]; y <= spans[i + 1]; y++) {
                            chunk.setBlockState(pos.set(x, y, z), AIR, false);
                        }
                    }
                }
                Integer dropperFloor = stack.dropperLandingFloor(x, z);
                if (dropperFloor != null) {
                    chunk.setBlockState(pos.set(x, dropperFloor + 1, z), WATER, false);
                    chunk.setBlockState(pos.set(x, dropperFloor + 2, z), WATER, false);
                }
                for (CaveStack.StairTread tread : stack.stairTreadsAt(x, z)) {
                    chunk.setBlockState(pos.set(x, tread.floor(), z), stairState(tread), false);
                }
            }
        }
        Ores ores = ores(stack, seed);
        for (var column : ores.field().forChunk(chunk.getPos().x, chunk.getPos().z).byColumn().entrySet()) {
            int x = (int) (column.getKey() >> 32);
            int z = (int) (long) column.getKey();
            int[] ys = column.getValue();
            for (int i = 0; i < ys.length; i += 2) {
                chunk.setBlockState(pos.set(x, ys[i], z), ores.states()[ys[i + 1]], false);
            }
        }
        Marks marks = marks(stack, seed);
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                int x = minX + dx;
                int z = minZ + dz;
                int[] edits = marks.plan().columns().get(CaveStack.key(x, z));
                if (edits != null) {
                    for (int i = 0; i < edits.length; i += 2) {
                        chunk.setBlockState(pos.set(x, edits[i], z), marks.states()[edits[i + 1]], false);
                    }
                }
                for (int layer = 0; layer < stack.layers(); layer++) {
                    com.dwurdy.dawnmine.cave.LootSites.Site loot = marks.loot().atColumn(layer, x, z);
                    if (loot != null) {
                        placeLootContainer(chunk, pos.set(x, loot.y(), z), loot);
                    }
                }
                com.dwurdy.dawnmine.cave.LampTrails.Lamp lamp = marks.lamps().lamps().get(CaveStack.key(x, z));
                if (lamp != null) {
                    BlockState[] blocks = lampBlocks(lamp);
                    for (int i = 0; i < blocks.length; i++) {
                        chunk.setBlockState(pos.set(x, lamp.floor() + 1 + i, z), blocks[i], false);
                    }
                }
                // Checkpoint pads go last so no ore, landmark or loot write can break one.
                int[] station = marks.checkpoints().columns().get(CaveStack.key(x, z));
                if (station != null) {
                    for (int i = 0; i < station.length; i += 2) {
                        chunk.setBlockState(pos.set(x, station[i], z), marks.checkpointStates()[station[i + 1]], false);
                    }
                }
            }
        }
    }

    /** M12d: places a static loot container (never a spawned entity) - "crate" is a chest,
     * "locker" is a barrel. The loot table is deliberately *not* attached here: setting it
     * against a block entity reached through a raw {@code ChunkAccess} during generation does
     * not persist (confirmed live - the saved container carried no {@code LootTable} tag at
     * all), the same reason {@code MineGenerator.finishSegment}'s teleporter sign text is set
     * post-generation against a real {@code ServerLevel} rather than here. See
     * {@link com.dwurdy.dawnmine.encounter.MineLootManager#resolveNearby}, which attaches each
     * site's loot table once a player is near enough for the chunk to be genuinely loaded. */
    private static void placeLootContainer(ChunkAccess chunk, BlockPos pos,
            com.dwurdy.dawnmine.cave.LootSites.Site site) {
        BlockState block = "locker".equals(site.kind())
                ? Blocks.BARREL.defaultBlockState() : Blocks.CHEST.defaultBlockState();
        chunk.setBlockState(pos, block, false);
    }

    /** A solid terrain column with the planned cave cells opened (reset baseline). */
    public static NoiseColumn carveColumn(NoiseColumn solid, int x, int z, int minY, int height,
                                          CaveStack stack, long seed) {
        Ores ores = ores(stack, seed);
        int[] oreYs = ores.field().forChunk(x >> 4, z >> 4).byColumn().get(CaveStack.key(x, z));
        Marks marks = marks(stack, seed);
        int[] markYs = marks.plan().columns().get(CaveStack.key(x, z));
        Integer dropperFloor = stack.dropperLandingFloor(x, z);
        List<CaveStack.StairTread> treads = stack.stairTreadsAt(x, z);
        int[] stationYs = marks.checkpoints().columns().get(CaveStack.key(x, z));
        BlockState[] states = new BlockState[height];
        for (int i = 0; i < height; i++) {
            states[i] = solid.getBlock(minY + i);
        }
        LayerRock.Rock[] rocks = new LayerRock(stack, seed).column(x, z, minY, height);
        for (int i = 0; i < height; i++) {
            if (rocks[i] != null && states[i] == STONE) {
                states[i] = rockState(rocks[i]);
            }
        }
        for (int layer = 0; layer < stack.layers(); layer++) {
            CaveSheet sheet = stack.sheet(layer);
            if (sheet.isOpen(x, z)) {
                int floor = sheet.floorAt(x, z);
                int top = floor + sheet.heightAt(x, z);
                open(states, minY, floor + 1, top);
            }
        }
        int[] spans = stack.tubeSpans(x, z);
        if (spans != null) {
            for (int i = 0; i < spans.length; i += 2) {
                open(states, minY, spans[i], spans[i + 1]);
            }
        }
        if (dropperFloor != null) {
            for (int y = dropperFloor + 1; y <= dropperFloor + 2; y++) {
                if (y >= minY && y < minY + height) {
                    states[y - minY] = WATER;
                }
            }
        }
        for (CaveStack.StairTread tread : treads) {
            if (tread.floor() >= minY && tread.floor() < minY + height) {
                states[tread.floor() - minY] = stairState(tread);
            }
        }
        if (oreYs != null) {
            for (int i = 0; i < oreYs.length; i += 2) {
                if (oreYs[i] >= minY && oreYs[i] < minY + height) {
                    states[oreYs[i] - minY] = ores.states()[oreYs[i + 1]];
                }
            }
        }
        if (markYs != null) {
            for (int i = 0; i < markYs.length; i += 2) {
                if (markYs[i] >= minY && markYs[i] < minY + height) {
                    states[markYs[i] - minY] = marks.states()[markYs[i + 1]];
                }
            }
        }
        com.dwurdy.dawnmine.cave.LampTrails.Lamp lamp = marks.lamps().lamps().get(CaveStack.key(x, z));
        if (lamp != null) {
            BlockState[] blocks = lampBlocks(lamp);
            for (int i = 0; i < blocks.length; i++) {
                states[lamp.floor() + 1 + i - minY] = blocks[i];
            }
        }
        if (stationYs != null) {
            for (int i = 0; i < stationYs.length; i += 2) {
                if (stationYs[i] >= minY && stationYs[i] < minY + height) {
                    states[stationYs[i] - minY] = marks.checkpointStates()[stationYs[i + 1]];
                }
            }
        }
        return new NoiseColumn(minY, states);
    }

    /** The blocks of a trail lamp from the floor up. */
    private static BlockState[] lampBlocks(com.dwurdy.dawnmine.cave.LampTrails.Lamp lamp) {
        return lamp.onPost() ? LAMP_POST : LAMP_TORCH;
    }

    private static void open(BlockState[] states, int minY, int lo, int hi) {
        for (int y = Math.max(minY, lo); y <= Math.min(minY + states.length - 1, hi); y++) {
            states[y - minY] = AIR;
        }
    }
}
