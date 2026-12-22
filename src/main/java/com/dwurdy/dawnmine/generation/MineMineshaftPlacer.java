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
final class MineMineshaftPlacer {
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
     * pregenerated, a few milliseconds per tick. Each attempt picks an open cave column on one layer, lets the structure lay
     * itself out there, then lifts or lowers the whole layout so its lowest floor meets the cave
     * floor. A layout is kept only if it fits inside that layer's rock band (never cutting into
     * another layer), opens onto the cave, and stays clear of the hub, every staircase, every
     * checkpoint pad, every landmark and loot spot, the safe zones and the other structures.
     */
    private final MinecraftServer server;
    private final ServerLevel mine;
    private final MineRunData data;
    private final String runId;
    private final com.dwurdy.dawnmine.cave.CaveStack stack;
    private final RunSeedNoiseLevelSource noise;
    private final int shell;
    private final com.dwurdy.dawnmine.cave.Landmarks landmarks;
    private final com.dwurdy.dawnmine.cave.LootSites loot;
    private final com.dwurdy.dawnmine.cave.CheckpointSites stations;
    private final java.util.Iterator<SiteSpec> specs;
    private final List<BoundingBox> claimedBoxes = new ArrayList<>();
    private int placed;
    private int specIndex;
    private boolean finished;
    private final ShapeSettlingLevel settling;

    // The entry being placed.
    private SiteSpec spec;
    private Structure structure;
    private RandomSource picker;
    private int attempt;
    private int specPlaced;
    private Map<String, Integer> rejected;
    private ShaftPlan bestShaft;
    private int shaftTries;
    /** The accepted structure that is being written, or null. */
    private Writing writing;

    /** An accepted layout and the chunks it still has to be written into. */
    private record Writing(String structureId, StructureStart start, BoundingBox box, int layer, ShaftPlan shaft,
                           RandomSource random, java.util.ArrayDeque<ChunkPos> chunks) { }

    MineMineshaftPlacer(MinecraftServer server, ServerLevel mine, MineRunData data,
                        com.dwurdy.dawnmine.cave.CaveStack stack, RunSeedNoiseLevelSource noise) {
        this.server = server;
        this.mine = mine;
        this.data = data;
        this.runId = data.runId();
        this.stack = stack;
        this.noise = noise;
        this.settling = new ShapeSettlingLevel(mine);
        this.shell = noise.shellRadiusChunks();
        this.landmarks = CaveTerrain.landmarks(stack, data.seed());
        this.loot = CaveTerrain.lootSites(stack, data.seed());
        this.stations = CaveTerrain.checkpoints(stack, data.seed());
        this.specs = configuredSites().iterator();
    }

    /** True while the work belongs to the run it was made for. */
    boolean isFor(MineRunData current) {
        return runId.equals(current.runId());
    }

    int placed() {
        return placed;
    }

    /** Works for about this long; true when every structure is placed. Always moves on by one step. */
    boolean work(long budgetNanos) {
        long until = System.nanoTime() + budgetNanos;
        do {
            if (writing != null) {
                write();
            } else if (spec != null && specPlaced < spec.count() && attempt < ATTEMPTS_PER_SPEC) {
                attempt++;
                tryOneSite();
            } else if (!nextSpec()) {
                finish();
                return true;
            }
        } while (System.nanoTime() < until);
        return false;
    }

    /** Settles the ore records of what was written; also called when the server stops halfway. */
    void finish() {
        if (!finished) {
            finished = true;
            reconcileOreOrigins(mine, data, claimedBoxes);
        }
    }

    private boolean nextSpec() {
        if (spec != null && specPlaced < spec.count()) {
            LOGGER.info("[dawnmine] Only {} of {} {} sites placed for run {}; rejected: {}.",
                    specPlaced, spec.count(), spec.structureId(), data.runId(), rejected);
        }
        spec = null;
        while (specs.hasNext()) {
            SiteSpec next = specs.next();
            if (next.count() <= 0) {
                continue;
            }
            try {
                structure = server.registryAccess().registryOrThrow(Registries.STRUCTURE)
                        .get(ResourceLocation.parse(next.structureId()));
            } catch (RuntimeException e) {
                LOGGER.warn("[dawnmine] Ignoring malformed structure id '{}' for run {}.",
                        next.structureId(), data.runId());
                continue;
            }
            if (structure == null) {
                LOGGER.info("[dawnmine] Skipping structure {} for run {}: not registered "
                        + "(mod not present).", next.structureId(), data.runId());
                continue;
            }
            spec = next;
            picker = RandomSource.create(data.seed() ^ (SITE_SALT + specIndex++));
            attempt = 0;
            specPlaced = 0;
            rejected = new java.util.TreeMap<>();
            bestShaft = null;
            shaftTries = 0;
            return true;
        }
        return false;
    }

    /** Lays the structure out at one random site and accepts or rejects it. */
    private void tryOneSite() {
        int layer = picker.nextInt(stack.layers());
        com.dwurdy.dawnmine.cave.CaveSheet sheet = stack.sheet(layer);
        int[] column = openColumn(sheet, picker);
        if (column == null) {
            rejected.merge("no open cave column", 1, Integer::sum);
            return;
        }
        ChunkPos site = new ChunkPos(column[0] >> 4, column[1] >> 4);
        StructureStart start;
        try {
            start = layOut(noise, site);
            if (!start.isValid()) {
                start = layOut(new LowCaveView(noise), site);
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[dawnmine] Structure {} failed to evaluate at {} for run {}.",
                    spec.structureId(), site, data.runId(), e);
            return;
        }
        if (!start.isValid() || start.getPieces().isEmpty()) {
            rejected.merge("structure declined the site", 1, Integer::sum);
            return;
        }
        CavePlanner.Spec band = CavePlanner.Spec.layer(layer, shell);
        ShaftPlan chosen = null;
        boolean shaft = start.getStructure().type()
                == net.minecraft.world.level.levelgen.structure.StructureType.MINESHAFT;
        if (shaft) {
            // A mineshaft is a sprawling tree of tunnels. Lay it into the rock beside a
            // cave, the way a real working cuts its drifts through stone and breaks into
            // a cavern here and there, and keep only the branches that stay connected to
            // where it opens onto the cave. Several layouts are weighed and the one with
            // the most tunnel in rock wins, so the run gets a real branching network
            // instead of a lone rail track lying on a cavern floor.
            ShaftPlan plan = planShaft(start, site, sheet, mine, layer, band, stack, landmarks, loot,
                    stations, data, claimedBoxes, shell);
            if (plan != null && (bestShaft == null || plan.better(bestShaft))) {
                bestShaft = plan;
            }
            shaftTries++;
            boolean lastTry = shaftTries >= SHAFT_LAYOUTS_PER_SITE || attempt >= ATTEMPTS_PER_SPEC;
            if (!lastTry && (bestShaft == null || bestShaft.tunnels() < GOOD_TUNNEL_PIECES)) {
                if (plan == null) {
                    rejected.merge("no connected tunnel network fits", 1, Integer::sum);
                }
                return;
            }
            chosen = bestShaft;
            bestShaft = null;
            shaftTries = 0;
            if (chosen == null || chosen.tunnels() < MIN_TUNNEL_PIECES) {
                rejected.merge("tunnel network too small", 1, Integer::sum);
                return;
            }
            start = chosen.start();
        } else {
            // Lift or lower the whole layout so its lowest floor is the cave floor here.
            // The start's own box is computed lazily from its pieces, so it is read only after.
            int layoutMinY = Integer.MAX_VALUE;
            for (var piece : start.getPieces()) {
                layoutMinY = Math.min(layoutMinY, piece.getBoundingBox().minY());
            }
            int dy = sheet.floorAt(column[0], column[1]) + 1 - layoutMinY;
            for (var piece : start.getPieces()) {
                piece.move(0, dy, 0);
            }
        }
        BoundingBox box = start.getBoundingBox();
        // A shaft plan is already checked piece by piece and joined to the cave.
        String reason = shaft ? null
                : !insideMine(box, shell) ? "outside the shell"
                : overlapsProtected(box) ? "hub reserve"
                : box.minY() <= band.bandMinY() || box.maxY() >= band.bandMaxY()
                        || box.maxY() > DEEP_CEILING_Y ? "taller than the layer"
                : openColumns(sheet, box) < MIN_OPEN_COLUMNS ? "buried in rock"
                : overlapsKeepouts(mine, box, layer, stack, landmarks, loot, stations, data, claimedBoxes)
                        ? "too close to a route, station, landmark, loot or structure" : null;
        if (reason != null) {
            rejected.merge(reason, 1, Integer::sum);
            return;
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
        java.util.ArrayDeque<ChunkPos> chunks = new java.util.ArrayDeque<>();
        ChunkPos.rangeClosed(new ChunkPos(box.minX() >> 4, box.minZ() >> 4),
                new ChunkPos(box.maxX() >> 4, box.maxZ() >> 4)).forEach(chunks::add);
        writing = new Writing(spec.structureId(), start, box, layer, chosen, picker, chunks);
    }

    private StructureStart layOut(net.minecraft.world.level.chunk.ChunkGenerator generator, ChunkPos site) {
        return structure.generate(
                server.registryAccess(),
                generator, noise.getBiomeSource(),
                noise.runState(mine.getChunkSource().randomState()),
                mine.getStructureManager(), data.seed() + attempt - 1, site, 0, mine,
                biome -> true);
    }

    /** Writes the accepted structure into one more chunk, and settles it after the last one. */
    private void write() {
        ChunkPos chunk = writing.chunks().poll();
        if (chunk != null) {
            try {
                mine.getChunk(chunk.x, chunk.z); // pregenerated: a disk read at most
                writing.start().placeInChunk(
                        settling.view(), mine.structureManager(), noise, writing.random().fork(),
                        new BoundingBox(
                                chunk.getMinBlockX(), mine.getMinBuildHeight(), chunk.getMinBlockZ(),
                                chunk.getMaxBlockX(), mine.getMaxBuildHeight() - 1, chunk.getMaxBlockZ()),
                        chunk);
            } catch (RuntimeException e) {
                LOGGER.warn("[dawnmine] Structure {} failed while writing at {} for run {}.",
                        writing.structureId(), chunk, data.runId(), e);
                writing = null;
            }
            return;
        }
        settling.settle();
        int chests = dressChests(mine, writing.box(), data, writing.layer());
        placed++;
        specPlaced++;
        data.addPlacedStructure(writing.structureId(), writing.box());
        if (writing.shaft() != null) {
            ShaftPlan plan = writing.shaft();
            LOGGER.info("[dawnmine] Placed {} for run {} on layer {} (box {}, {} piece(s), {} of them "
                            + "tunnel in rock, {} walk-in mouth(s), the widest near {} {} {}, {} chest(s) set to the layer's crate loot).",
                    writing.structureId(), data.runId(), writing.layer(), writing.box(), plan.pieces(), plan.tunnels(), plan.mouths(),
                    plan.entrance().getX(), plan.entrance().getY(), plan.entrance().getZ(), chests);
        } else {
            LOGGER.info("[dawnmine] Placed {} for run {} on layer {} (box {}, {} chest(s) set to the layer's crate loot).",
                    writing.structureId(), data.runId(), writing.layer(), writing.box(), chests);
        }
        writing = null;
    }

    /** Mineshaft layouts weighed per placed shaft; the one with the most tunnel in rock wins. */
    private static final int SHAFT_LAYOUTS_PER_SITE = 6;
    /** A layout with this many tunnel pieces is good enough to stop weighing others. */
    private static final int GOOD_TUNNEL_PIECES = 30;
    /** Fewer tunnel pieces than this is not a mine working, just a stub: skip the site. */
    private static final int MIN_TUNNEL_PIECES = 10;
    /** Walk-in cave cells a network must open onto, so players can enter it (mine rock cannot be
     * broken). */
    private static final int MIN_ENTRANCE_CELLS = 4;
    /** Score of one walk-in mouth, counted in tunnel pieces. */
    private static final int DOOR_WEIGHT = 4;
    /** Mouths beyond this many add nothing more to a layout's score. */
    private static final int MAX_SCORED_DOORS = 5;
    /** Vertical offsets tried per layout, spread over the layer's rock band. */
    private static final int MAX_LIFTS = 24;

    /** One weighed mineshaft layout: the kept, connected pieces already moved into place. */
    private record ShaftPlan(StructureStart start, int pieces, int tunnels, int mouths, BlockPos entrance) {
        boolean better(ShaftPlan other) {
            return tunnels != other.tunnels ? tunnels > other.tunnels : pieces > other.pieces;
        }
    }

    /**
     * Fits a vanilla mineshaft into one layer's rock. Every vertical offset that keeps part of the
     * layout inside the layer's band is tried. At each offset a piece is usable when it stays in the
     * band, the shell and clear of every keepout. The usable pieces fall into connected networks
     * (vanilla pieces touch where one tunnel leads into the next), and only a network that opens
     * onto the cave counts, since a network sealed in rock could never be reached. The best network
     * is the one with the most pieces running through rock rather than lying open on a cavern floor,
     * because those are the pieces that carve tunnels with timber supports. Dropping a piece always
     * drops what hangs beyond it, so no orphaned branch is left buried in the rock.
     *
     * @return the chosen network as a new start whose pieces are already moved, or null if no
     *         network of this layout reaches the cave
     */
    private static ShaftPlan planShaft(StructureStart start, ChunkPos site,
                                       com.dwurdy.dawnmine.cave.CaveSheet sheet, ServerLevel mine, int layer,
                                       CavePlanner.Spec band, com.dwurdy.dawnmine.cave.CaveStack stack,
                                       com.dwurdy.dawnmine.cave.Landmarks landmarks,
                                       com.dwurdy.dawnmine.cave.LootSites loot,
                                       com.dwurdy.dawnmine.cave.CheckpointSites stations,
                                       MineRunData data, List<BoundingBox> claimedBoxes, int shell) {
        List<net.minecraft.world.level.levelgen.structure.StructurePiece> pieces = start.getPieces();
        int n = pieces.size();
        BoundingBox[] boxes = new BoundingBox[n];
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (int i = 0; i < n; i++) {
            boxes[i] = pieces.get(i).getBoundingBox();
            minX = Math.min(minX, boxes[i].minX());
            minY = Math.min(minY, boxes[i].minY());
            minZ = Math.min(minZ, boxes[i].minZ());
            maxX = Math.max(maxX, boxes[i].maxX());
            maxY = Math.max(maxY, boxes[i].maxY());
            maxZ = Math.max(maxZ, boxes[i].maxZ());
        }
        // Pieces that touch are joined; a vertical lift moves them all alike, so this holds for every offset.
        List<List<Integer>> links = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            links.add(new ArrayList<>());
        }
        for (int i = 0; i < n; i++) {
            BoundingBox grown = boxes[i].inflatedBy(1);
            for (int j = i + 1; j < n; j++) {
                if (grown.intersects(boxes[j])) {
                    links.get(i).add(j);
                    links.get(j).add(i);
                }
            }
        }
        int lo = band.bandMinY() + 1;
        int hi = Math.min(band.bandMaxY() - 1, DEEP_CEILING_Y);
        if (hi - lo < 4) {
            return null;
        }
        // Every staircase, pad, landmark, loot spot, safe zone and earlier structure near the layout,
        // collected once; the vertical test happens per lifted piece.
        List<BoundingBox> keepouts = keepoutBoxes(mine, new BoundingBox(minX, lo - 1, minZ, maxX, hi + 1, maxZ),
                layer, stack, landmarks, loot, stations, data, claimedBoxes);
        int dyFrom = lo - maxY;
        int dyTo = hi - minY;
        int step = Math.max(1, (dyTo - dyFrom) / MAX_LIFTS);
        boolean[] usable = new boolean[n];
        int[] openCells = new int[n];
        int[] doorCells = new int[n];
        boolean[] tunnel = new boolean[n];
        int[] group = new int[n];
        int bestDy = 0;
        List<Integer> best = null;
        int bestTunnels = 0;
        int bestScore = -1;
        int bestDoors = 0;
        for (int dy = dyFrom; dy <= dyTo; dy += step) {
            for (int i = 0; i < n; i++) {
                BoundingBox b = boxes[i].moved(0, dy, 0);
                usable[i] = b.minY() >= lo && b.maxY() <= hi && insideMine(b, shell) && !overlapsProtected(b)
                        && !hitsAny(b, keepouts);
                if (usable[i]) {
                    openCells[i] = openCells(sheet, b);
                    doorCells[i] = doorCells(sheet, b);
                    tunnel[i] = openCells[i] * 2 <= b.getXSpan() * b.getZSpan();
                }
                group[i] = -1;
            }
            for (int i = 0; i < n; i++) {
                if (!usable[i] || group[i] >= 0) {
                    continue;
                }
                List<Integer> members = new ArrayList<>();
                java.util.ArrayDeque<Integer> queue = new java.util.ArrayDeque<>();
                queue.add(i);
                group[i] = i;
                int entrance = 0;
                int doors = 0;
                int tunnels = 0;
                while (!queue.isEmpty()) {
                    int p = queue.poll();
                    members.add(p);
                    entrance += doorCells[p];
                    if (doorCells[p] >= 2) {
                        doors++;
                    }
                    if (tunnel[p]) {
                        tunnels++;
                    }
                    for (int q : links.get(p)) {
                        if (usable[q] && group[q] < 0) {
                            group[q] = i;
                            queue.add(q);
                        }
                    }
                }
                // Each walk-in mouth is worth a few tunnel pieces: a working that breaks into the
                // cave in several places is one players actually find.
                int score = tunnels + DOOR_WEIGHT * Math.min(doors, MAX_SCORED_DOORS);
                if (entrance >= MIN_ENTRANCE_CELLS && (score > bestScore
                        || (score == bestScore && members.size() > best.size()))) {
                    best = members;
                    bestScore = score;
                    bestTunnels = tunnels;
                    bestDoors = doors;
                    bestDy = dy;
                }
            }
        }
        if (best == null) {
            return null;
        }
        java.util.Collections.sort(best);
        List<net.minecraft.world.level.levelgen.structure.StructurePiece> kept = new ArrayList<>(best.size());
        BlockPos entrance = null;
        int widest = 0;
        for (int i : best) {
            var piece = pieces.get(i);
            piece.move(0, bestDy, 0);
            kept.add(piece);
            int open = doorCells(sheet, piece.getBoundingBox());
            if (open > widest) {
                widest = open;
                entrance = piece.getBoundingBox().getCenter();
            }
        }
        return new ShaftPlan(new StructureStart(start.getStructure(), site, start.getReferences(),
                new net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer(kept)),
                kept.size(), bestTunnels, bestDoors, entrance);
    }

    /** Cave cells (every column) the box opens onto at its own height. */
    private static int openCells(com.dwurdy.dawnmine.cave.CaveSheet sheet, BoundingBox box) {
        int count = 0;
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                if (sheet.isOpen(x, z) && sheet.floorAt(x, z) + 1 <= box.maxY()
                        && sheet.ceilingAt(x, z) - 1 >= box.minY()) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * Cave cells where a player can walk between the cave and the piece: the piece's walking level
     * (its box floor) is within one block of the cave's, so a step or a jump covers it, and the cave
     * has head room there.
     */
    private static int doorCells(com.dwurdy.dawnmine.cave.CaveSheet sheet, BoundingBox box) {
        int count = 0;
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                if (sheet.isOpen(x, z) && Math.abs(box.minY() - (sheet.floorAt(x, z) + 1)) <= 1
                        && sheet.ceilingAt(x, z) - 1 >= box.minY() + 1) {
                    count++;
                }
            }
        }
        return count;
    }

    private static boolean hitsAny(BoundingBox box, List<BoundingBox> boxes) {
        for (BoundingBox other : boxes) {
            if (box.intersects(other)) {
                return true;
            }
        }
        return false;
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
                        e.getValue().setChanged();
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
        return hitsAny(box, keepoutBoxes(mine, box, layer, stack, landmarks, loot, stations, data, claimedBoxes));
    }

    /** Every keepout volume (see {@link #overlapsKeepouts}) that comes near {@code area}. */
    private static List<BoundingBox> keepoutBoxes(ServerLevel mine, BoundingBox area, int layer,
                                                  com.dwurdy.dawnmine.cave.CaveStack stack,
                                                  com.dwurdy.dawnmine.cave.Landmarks landmarks,
                                                  com.dwurdy.dawnmine.cave.LootSites loot,
                                                  com.dwurdy.dawnmine.cave.CheckpointSites stations,
                                                  MineRunData data, List<BoundingBox> claimedBoxes) {
        int m = KEEP_CLEAR;
        List<BoundingBox> out = new ArrayList<>();
        for (com.dwurdy.dawnmine.cave.CaveStack.Descent d : stack.descents()) {
            for (int i = 0; i < d.length(); i++) {
                int x = d.xs()[i];
                int z = d.zs()[i];
                int f = d.floors()[i];
                addIfNear(out, area, x - 1 - m, f - m, z - 1 - m,
                        x + 1 + m, f + com.dwurdy.dawnmine.cave.CaveStack.TUBE_HEIGHT + m, z + 1 + m);
            }
        }
        int half = com.dwurdy.dawnmine.cave.CheckpointSites.HALF;
        for (com.dwurdy.dawnmine.cave.CheckpointSites.Site s : stations.sites()) {
            addIfNear(out, area, s.x() - half - m, s.y() - 1 - m, s.z() - half - m,
                    s.x() + half + m, s.y() + 2 + m, s.z() + half + m);
        }
        for (com.dwurdy.dawnmine.cave.Landmarks.Placement p : landmarks.placements()) {
            if (p.layer() == layer) {
                addIfNear(out, area, p.minX() - m, p.y() - 1 - m, p.minZ() - m,
                        p.maxX() + m, p.y() + 8 + m, p.maxZ() + m);
            }
        }
        int reach = Math.max(area.getXSpan(), area.getZSpan());
        for (com.dwurdy.dawnmine.cave.LootSites.Site site
                : loot.near(area.getCenter().getX(), area.getCenter().getZ(), reach)) {
            if (site.layer() == layer) {
                addIfNear(out, area, site.x() - 1, site.y() - 1, site.z() - 1,
                        site.x() + 1, site.y() + 1, site.z() + 1);
            }
        }
        for (MineRunData.SafeZone zone : data.safeZones()) {
            if (zone.volume().dimension().equals(mine.dimension())) {
                com.dwurdy.dawnmine.run.OwnedVolume v = zone.volume();
                addIfNear(out, area, v.min().getX(), v.min().getY(), v.min().getZ(),
                        v.max().getX(), v.max().getY(), v.max().getZ());
            }
        }
        for (BoundingBox placed : claimedBoxes) {
            if (placed.intersects(area)) {
                out.add(placed);
            }
        }
        return out;
    }

    private static void addIfNear(List<BoundingBox> out, BoundingBox area,
                                  int x0, int y0, int z0, int x1, int y1, int z1) {
        if (overlaps(area, x0, y0, z0, x1, y1, z1)) {
            out.add(new BoundingBox(x0, y0, z0, x1, y1, z1));
        }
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
