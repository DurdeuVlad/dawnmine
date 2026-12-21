package com.dwurdy.dawnmine.generation;

import com.dwurdy.dawnmine.cave.CavePlanner;
import com.dwurdy.dawnmine.config.DawnmineConfig;
import com.dwurdy.dawnmine.run.MineRunData;
import com.dwurdy.dawnmine.topology.HubLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Places the configured optional structures (vanilla mineshafts and any mod's underground
 * structures, see {@code structureSites}) into the run's caves. Sites are drawn from the run seed
 * on open cave floors of each layer, so every run gets a different set and every structure opens
 * onto a cave a player can walk into. Natural placement stays off: the dawnmine biome is in no
 * structure tag, so every structure here is deliberate and bounded. Placement is best-effort
 * scenery: a structure that does not fit is skipped, never fatal, and the daily reset clears it
 * with the rest of the terrain.
 */
public final class MineMineshaftPlacer {
    private static final Logger LOGGER = LoggerFactory.getLogger("dawnmine");
    /** No shaft may overlap this central square; it contains the hub,
     * gateway band, arrival corridor and entrance apron. */
    private static final int PROTECTED_HALF = 48;
    /** Every placed structure must live fully below this Y - the run must
     * feel deep underground; nothing is allowed into the roof band. */
    private static final int DEEP_CEILING_Y = 64;
    private static final long SITE_SALT = 0x4D53484654L; // "MSHFT"

    /** Structures deliberately placed per run: vanilla mineshafts plus
     * underground-capable dungeons shipped by the installed modpack.
     * Natural placement stays off (the dawnmine biome is in no structure
     * tag), so every site here is bounded, seeded and intended.
     * horror_element_mod:labyrinth was tried and anchors above the deep
     * ceiling, so it is deliberately excluded. */
    private record SiteSpec(String structureId, int count) { }

    /** The optional-integration surface: 'modid:structure_id=N' config
     * entries. Entries whose mod is absent log "not registered" and are
     * skipped, so pack owners can enable any mod structure by config. */
    private static List<SiteSpec> configuredSites() {
        List<SiteSpec> specs = new ArrayList<>();
        for (String entry : DawnmineConfig.structureSites()) {
            int sep = entry.lastIndexOf('=');
            try {
                specs.add(new SiteSpec(entry.substring(0, sep).trim(),
                        Math.max(0, Math.min(32, Integer.parseInt(entry.substring(sep + 1).trim())))));
            } catch (RuntimeException e) {
                LOGGER.warn("[dawnmine] Ignoring malformed structureSites entry '{}'.", entry);
            }
        }
        return specs;
    }

    private MineMineshaftPlacer() { }

    /** Placement attempts per configured entry; each is one cheap structure evaluation. */
    private static final int ATTEMPTS_PER_SPEC = 64;
    /** Kept clear around every staircase cell, checkpoint pad and landmark. */
    private static final int KEEP_CLEAR = 3;
    /** Sites start this far (Manhattan, x/z) from the hub so a structure is part of the trip. */
    private static final int HUB_DISTANCE = 120;
    /** A structure must open onto at least this many cave columns, or players never see it:
     * mine rock cannot be broken, so a buried structure would be unreachable. */
    private static final int MIN_OPEN_COLUMNS = 4;

    /**
     * Places the configured structures into the run's caves, once per run, after the region is
     * pregenerated. Each attempt picks an open cave column on one layer, lets the structure lay
     * itself out there, then lifts or lowers the whole layout so its lowest floor meets the cave
     * floor. A layout is kept only if it fits inside that layer's rock band (never cutting into
     * another layer), opens onto the cave, and stays clear of the hub, every staircase, every
     * checkpoint pad, every landmark and loot spot, the safe zones and the other structures.
     */
    public static int place(MinecraftServer server, ServerLevel mine, MineRunData data,
                            com.dwurdy.dawnmine.cave.CaveStack stack) {
        if (!(mine.getChunkSource().getGenerator() instanceof RunSeedNoiseLevelSource noise)) {
            return 0;
        }
        for (MineRunData.PlacedStructure receipt : data.placedStructures()) {
            if (receipt.runId().equals(data.runId())) {
                LOGGER.info("[dawnmine] Optional structures already placed for run {} ({} receipt(s)); skipping.",
                        data.runId(), data.placedStructures().size());
                return 0;
            }
        }
        int shell = noise.shellRadiusChunks();
        com.dwurdy.dawnmine.cave.Landmarks landmarks = CaveTerrain.landmarks(stack, data.seed());
        com.dwurdy.dawnmine.cave.LootSites loot = CaveTerrain.lootSites(stack, data.seed());
        com.dwurdy.dawnmine.cave.CheckpointSites stations = com.dwurdy.dawnmine.cave.CheckpointSites.plan(stack);
        net.minecraft.core.Registry<Structure> structures = server.registryAccess()
                .registryOrThrow(Registries.STRUCTURE);
        List<BoundingBox> claimedBoxes = new ArrayList<>();
        int placed = 0;
        int specIndex = 0;
        try {
        for (SiteSpec spec : configuredSites()) {
            if (spec.count() <= 0) {
                continue;
            }
            Structure structure;
            try {
                structure = structures.get(ResourceLocation.parse(spec.structureId()));
            } catch (RuntimeException e) {
                LOGGER.warn("[dawnmine] Ignoring malformed structure id '{}' for run {}.",
                        spec.structureId(), data.runId());
                continue;
            }
            if (structure == null) {
                LOGGER.info("[dawnmine] Skipping structure {} for run {}: not registered "
                        + "(mod not present).", spec.structureId(), data.runId());
                continue;
            }
            RandomSource picker = RandomSource.create(data.seed() ^ (SITE_SALT + specIndex++));
            int specPlaced = 0;
            Map<String, Integer> rejected = new java.util.TreeMap<>();
            for (int attempt = 0; attempt < ATTEMPTS_PER_SPEC && specPlaced < spec.count(); attempt++) {
                int layer = picker.nextInt(stack.layers());
                com.dwurdy.dawnmine.cave.CaveSheet sheet = stack.sheet(layer);
                int[] column = openColumn(sheet, picker);
                if (column == null) {
                    rejected.merge("no open cave column", 1, Integer::sum);
                    continue;
                }
                ChunkPos site = new ChunkPos(column[0] >> 4, column[1] >> 4);
                StructureStart start;
                try {
                    start = structure.generate(
                            server.registryAccess(),
                            noise, noise.getBiomeSource(),
                            noise.runState(mine.getChunkSource().randomState()),
                            mine.getStructureManager(), data.seed() + attempt, site, 0, mine,
                            biome -> true);
                } catch (RuntimeException e) {
                    LOGGER.warn("[dawnmine] Structure {} failed to evaluate at {} for run {}.",
                            spec.structureId(), site, data.runId(), e);
                    continue;
                }
                if (!start.isValid() || start.getPieces().isEmpty()) {
                    rejected.merge("structure declined the site", 1, Integer::sum);
                    continue;
                }
                // Lift or lower the whole layout so its lowest floor is the cave floor here. The
                // start's own box is computed lazily from its pieces, so it is read only after.
                int layoutMinY = Integer.MAX_VALUE;
                for (var piece : start.getPieces()) {
                    layoutMinY = Math.min(layoutMinY, piece.getBoundingBox().minY());
                }
                int dy = sheet.floorAt(column[0], column[1]) + 1 - layoutMinY;
                for (var piece : start.getPieces()) {
                    piece.move(0, dy, 0);
                }
                CavePlanner.Spec band = CavePlanner.Spec.layer(layer, shell);
                boolean shaft = start.getStructure().type()
                        == net.minecraft.world.level.levelgen.structure.StructureType.MINESHAFT;
                if (shaft) {
                    // A mineshaft is a sprawling tree of tunnels: rather than lose the whole thing
                    // when one branch reaches a staircase or leaves the layer, drop that branch,
                    // the way vanilla shafts break off where they meet a cave. Other structures
                    // are whole buildings and are kept or skipped as one.
                    start = clipped(start, site, mine, layer, band, stack, landmarks, loot, stations, data,
                            claimedBoxes, shell);
                    if (start == null) {
                        rejected.merge("no tunnel of it fits", 1, Integer::sum);
                        continue;
                    }
                }
                BoundingBox box = start.getBoundingBox();
                int open = 0;
                for (var piece : start.getPieces()) {
                    open += openColumns(sheet, piece.getBoundingBox());
                }
                String reason = shaft ? (open < MIN_OPEN_COLUMNS ? "buried in rock" : null)
                        : !insideMine(box, shell) ? "outside the shell"
                        : overlapsProtected(box) ? "hub reserve"
                        : box.minY() <= band.bandMinY() || box.maxY() >= band.bandMaxY()
                                || box.maxY() > DEEP_CEILING_Y ? "taller than the layer"
                        : openColumns(sheet, box) < MIN_OPEN_COLUMNS ? "buried in rock"
                        : overlapsKeepouts(mine, box, layer, stack, landmarks, loot, stations, data, claimedBoxes)
                                ? "too close to a route, station, landmark, loot or structure" : null;
                if (reason != null) {
                    rejected.merge(reason, 1, Integer::sum);
                    continue;
                }
                // Claim the volume before writing: a half-written structure must still block
                // later candidates.
                if (shaft) {
                    for (var piece : start.getPieces()) {
                        claimedBoxes.add(piece.getBoundingBox());
                    }
                } else {
                    claimedBoxes.add(box);
                }
                StructureStart placing = start;
                ChunkPos min = new ChunkPos(box.minX() >> 4, box.minZ() >> 4);
                ChunkPos max = new ChunkPos(box.maxX() >> 4, box.maxZ() >> 4);
                try {
                    ChunkPos.rangeClosed(min, max).forEach(chunk -> {
                        mine.getChunk(chunk.x, chunk.z); // pregenerated: a disk read at most
                        placing.placeInChunk(
                                mine, mine.structureManager(), noise, picker.fork(),
                                new BoundingBox(
                                        chunk.getMinBlockX(), mine.getMinBuildHeight(), chunk.getMinBlockZ(),
                                        chunk.getMaxBlockX(), mine.getMaxBuildHeight() - 1, chunk.getMaxBlockZ()),
                                chunk);
                    });
                } catch (RuntimeException e) {
                    LOGGER.warn("[dawnmine] Structure {} failed while writing at {} for run {}.",
                            spec.structureId(), site, data.runId(), e);
                    continue;
                }
                int chests = dressChests(mine, box, data, layer);
                placed++;
                specPlaced++;
                data.addPlacedStructure(spec.structureId(), box);
                LOGGER.info("[dawnmine] Placed {} for run {} on layer {} (box {}, {} chest(s) set to the layer's crate loot).",
                        spec.structureId(), data.runId(), layer, box, chests);
            }
            if (specPlaced < spec.count()) {
                LOGGER.info("[dawnmine] Only {} of {} {} sites placed for run {}; rejected: {}.",
                        specPlaced, spec.count(), spec.structureId(), data.runId(), rejected);
            }
        }
        } finally {
            reconcileOreOrigins(mine, data, claimedBoxes);
        }
        return placed;
    }

    /** A copy of a mineshaft keeping only the pieces that fit on their own, or null if none do. */
    private static StructureStart clipped(StructureStart start, ChunkPos site, ServerLevel mine, int layer,
                                          CavePlanner.Spec band, com.dwurdy.dawnmine.cave.CaveStack stack,
                                          com.dwurdy.dawnmine.cave.Landmarks landmarks,
                                          com.dwurdy.dawnmine.cave.LootSites loot,
                                          com.dwurdy.dawnmine.cave.CheckpointSites stations,
                                          MineRunData data, List<BoundingBox> claimedBoxes, int shell) {
        List<net.minecraft.world.level.levelgen.structure.StructurePiece> kept = new ArrayList<>();
        for (var piece : start.getPieces()) {
            BoundingBox b = piece.getBoundingBox();
            if (insideMine(b, shell) && !overlapsProtected(b)
                    && b.minY() > band.bandMinY() && b.maxY() < band.bandMaxY() && b.maxY() <= DEEP_CEILING_Y
                    && !overlapsKeepouts(mine, b, layer, stack, landmarks, loot, stations, data, claimedBoxes)) {
                kept.add(piece);
            }
        }
        if (kept.isEmpty()) {
            return null;
        }
        return new StructureStart(start.getStructure(), site, start.getReferences(),
                new net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer(kept));
    }

    /** A random open cave column of a layer, far enough from the hub, or null. */
    private static int[] openColumn(com.dwurdy.dawnmine.cave.CaveSheet sheet, RandomSource picker) {
        for (int tries = 0; tries < 60; tries++) {
            int x = sheet.minX() + picker.nextInt(sheet.sizeX());
            int z = sheet.minZ() + picker.nextInt(sheet.sizeZ());
            if (sheet.isOpen(x, z) && sheet.heightAt(x, z) >= 4
                    && Math.abs(x) + Math.abs(z) >= HUB_DISTANCE
                    && !com.dwurdy.dawnmine.cave.Rock.protectedColumn(x, z)) {
                return new int[] {x, z};
            }
        }
        return null;
    }

    /** How many cave columns (sampled every 2 blocks) the box opens onto at its own height. */
    private static int openColumns(com.dwurdy.dawnmine.cave.CaveSheet sheet, BoundingBox box) {
        int count = 0;
        for (int x = box.minX(); x <= box.maxX(); x += 2) {
            for (int z = box.minZ(); z <= box.maxZ(); z += 2) {
                if (sheet.isOpen(x, z) && sheet.floorAt(x, z) + 1 <= box.maxY()
                        && sheet.ceilingAt(x, z) - 1 >= box.minY()) {
                    count++;
                }
            }
        }
        return count;
    }

    /** The mine's own crate loot table per cave layer (the same tables as the cave crates),
     * so a structure chest pays like any other chest of its layer instead of its mod's loot. */
    private static final ResourceLocation[] LAYER_CRATES = {
            ResourceLocation.fromNamespaceAndPath("dawnmine", "chests/upper_crate"),
            ResourceLocation.fromNamespaceAndPath("dawnmine", "chests/middle_crate"),
            ResourceLocation.fromNamespaceAndPath("dawnmine", "chests/chaos_crate"),
            ResourceLocation.fromNamespaceAndPath("dawnmine", "chests/nether_crate"),
    };

    /** Points every chest and chest minecart inside a placed structure at its layer's crate
     * loot table, rolled when a player first opens it. Deterministic per (run seed, position). */
    private static int dressChests(ServerLevel mine, BoundingBox box, MineRunData data, int layer) {
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.storage.loot.LootTable> table =
                net.minecraft.resources.ResourceKey.create(Registries.LOOT_TABLE,
                        LAYER_CRATES[Math.min(layer, LAYER_CRATES.length - 1)]);
        int dressed = 0;
        for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) {
            for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
                for (Map.Entry<BlockPos, net.minecraft.world.level.block.entity.BlockEntity> e
                        : mine.getChunk(cx, cz).getBlockEntities().entrySet()) {
                    if (box.isInside(e.getKey())
                            && e.getValue() instanceof net.minecraft.world.RandomizableContainer container) {
                        ((net.minecraft.world.Container) container).clearContent();
                        container.setLootTable(table, data.seed() ^ e.getKey().asLong());
                        dressed++;
                    }
                }
            }
        }
        // Mineshaft loot lives in chest minecarts - entities, not blocks.
        net.minecraft.world.phys.AABB area = new net.minecraft.world.phys.AABB(
                box.minX(), box.minY(), box.minZ(),
                box.maxX() + 1.0, box.maxY() + 1.0, box.maxZ() + 1.0);
        for (var minecart : mine.getEntitiesOfClass(
                net.minecraft.world.entity.vehicle.AbstractMinecartContainer.class, area)) {
            minecart.clearContent();
            minecart.setLootTable(table, data.seed() ^ minecart.blockPosition().asLong());
            dressed++;
        }
        return dressed;
    }

    /** Shaft carving runs after ore placement and can hollow planned ore
     * blocks to cave_air. Drop the provenance record when the block no
     * longer holds its recorded ore so audits stay truthful. */
    private static void reconcileOreOrigins(ServerLevel mine, MineRunData data,
                                            List<BoundingBox> placedBoxes) {
        if (placedBoxes.isEmpty()) {
            return;
        }
        int pruned = 0;
        for (MineRunData.MineOreOrigin origin : data.mineOreOrigins()) {
            if (!origin.dimension().equals(mine.dimension())
                    || !origin.runId().equals(data.runId())) {
                continue;
            }
            BlockPos p = origin.pos();
            boolean inside = false;
            for (BoundingBox box : placedBoxes) {
                if (box.isInside(p)) {
                    inside = true;
                    break;
                }
            }
            if (!inside) {
                continue;
            }
            if (!net.minecraft.core.registries.BuiltInRegistries.BLOCK
                    .getKey(mine.getBlockState(p).getBlock()).equals(origin.blockId())
                    && data.removeMineOre(mine.dimension(), p)) {
                pruned++;
            }
        }
        if (pruned > 0) {
            LOGGER.info("[dawnmine] Pruned {} ore origin record(s) carved away by mineshafts in run {}.",
                    pruned, data.runId());
        }
    }

    private static boolean insideMine(BoundingBox box, int shellRadiusChunks) {
        int bound = MineShellGeometry.maxBlock(shellRadiusChunks) - 16;
        int min = MineShellGeometry.minBlock(shellRadiusChunks) + 16;
        return box.minX() >= min && box.maxX() <= bound
                && box.minZ() >= min && box.maxZ() <= bound;
    }

    /** "No generation cut": a placement is rejected if it comes within {@link #KEEP_CLEAR}
     * blocks of any staircase cell (any layer: a tunnel crosses the rock between layers), a
     * checkpoint pad or a landmark of its layer, holds a loot spot, or touches a safe zone or
     * another placed structure. */
    private static boolean overlapsKeepouts(ServerLevel mine, BoundingBox box, int layer,
                                            com.dwurdy.dawnmine.cave.CaveStack stack,
                                            com.dwurdy.dawnmine.cave.Landmarks landmarks,
                                            com.dwurdy.dawnmine.cave.LootSites loot,
                                            com.dwurdy.dawnmine.cave.CheckpointSites stations,
                                            MineRunData data, List<BoundingBox> claimedBoxes) {
        int m = KEEP_CLEAR;
        for (com.dwurdy.dawnmine.cave.CaveStack.Descent d : stack.descents()) {
            for (int i = 0; i < d.length(); i++) {
                int x = d.xs()[i];
                int z = d.zs()[i];
                int f = d.floors()[i];
                if (overlaps(box, x - 1 - m, f - m, z - 1 - m,
                        x + 1 + m, f + com.dwurdy.dawnmine.cave.CaveStack.TUBE_HEIGHT + m, z + 1 + m)) {
                    return true;
                }
            }
        }
        int half = com.dwurdy.dawnmine.cave.CheckpointSites.HALF;
        for (com.dwurdy.dawnmine.cave.CheckpointSites.Site s : stations.sites()) {
            if (overlaps(box, s.x() - half - m, s.y() - 1 - m, s.z() - half - m,
                    s.x() + half + m, s.y() + 2 + m, s.z() + half + m)) {
                return true;
            }
        }
        for (com.dwurdy.dawnmine.cave.Landmarks.Placement p : landmarks.placements()) {
            if (p.layer() == layer && overlaps(box, p.minX() - m, p.y() - 1 - m, p.minZ() - m,
                    p.maxX() + m, p.y() + 8 + m, p.maxZ() + m)) {
                return true;
            }
        }
        int reach = Math.max(box.getXSpan(), box.getZSpan());
        for (com.dwurdy.dawnmine.cave.LootSites.Site site
                : loot.near(box.getCenter().getX(), box.getCenter().getZ(), reach)) {
            if (site.layer() == layer && overlaps(box, site.x() - 1, site.y() - 1, site.z() - 1,
                    site.x() + 1, site.y() + 1, site.z() + 1)) {
                return true;
            }
        }
        for (MineRunData.SafeZone zone : data.safeZones()) {
            if (zone.volume().dimension().equals(mine.dimension())
                    && overlapsVolume(box, zone.volume())) {
                return true;
            }
        }
        for (BoundingBox placed : claimedBoxes) {
            if (box.intersects(placed)) {
                return true;
            }
        }
        return false;
    }

    private static boolean overlapsVolume(BoundingBox box,
                                          com.dwurdy.dawnmine.run.OwnedVolume volume) {
        return overlaps(box, volume.min().getX(), volume.min().getY(), volume.min().getZ(),
                volume.max().getX(), volume.max().getY(), volume.max().getZ());
    }

    private static boolean overlaps(BoundingBox box, int x0, int y0, int z0,
                                    int x1, int y1, int z1) {
        return box.minX() <= x1 && box.maxX() >= x0
                && box.minY() <= y1 && box.maxY() >= y0
                && box.minZ() <= z1 && box.maxZ() >= z0;
    }

    private static boolean overlapsProtected(BoundingBox box) {
        return box.minX() <= PROTECTED_HALF && box.maxX() >= -PROTECTED_HALF
                && box.minZ() <= PROTECTED_HALF && box.maxZ() >= -PROTECTED_HALF
                && box.minY() <= HubLayout.ROOF_TOP_Y + 1
                && box.maxY() >= HubLayout.INTERIOR_MIN_Y - 1;
    }
}
