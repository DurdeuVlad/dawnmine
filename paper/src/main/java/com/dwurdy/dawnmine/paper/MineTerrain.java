package com.dwurdy.dawnmine.paper;

import com.dwurdy.dawnmine.cave.CavePlanner;
import com.dwurdy.dawnmine.cave.CaveSheet;
import com.dwurdy.dawnmine.cave.CaveStack;
import com.dwurdy.dawnmine.cave.CheckpointSites;
import com.dwurdy.dawnmine.cave.Landmarks;
import com.dwurdy.dawnmine.cave.LampTrails;
import com.dwurdy.dawnmine.cave.LayerRock;
import com.dwurdy.dawnmine.cave.LootSites;
import com.dwurdy.dawnmine.cave.OreField;
import com.dwurdy.dawnmine.cave.OreRock;
import com.dwurdy.dawnmine.generation.HubBuilder;
import com.dwurdy.dawnmine.generation.OreRarity;
import com.dwurdy.dawnmine.generation.SegmentGeometry;
import com.dwurdy.dawnmine.topology.TopoBounds;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.block.data.BlockData;

/**
 * Every block of one run's mine, as a pure function of its seed. World generation and the daily reset both
 * ask this class, so a restored chunk is the same as a freshly generated one. The order of the steps is the
 * mod's ({@code CaveTerrain.carve}): rock, caves, water, stairs, ore, landmarks, loot, lamps, checkpoints, hub.
 */
final class MineTerrain {
    static final int MIN_Y = -160;
    static final int HEIGHT = 480;
    private static final List<String> TIERS = List.of("upper", "middle", "chaos", "nether");

    private static final BlockData AIR = Material.AIR.createBlockData();
    private static final BlockData CAVE_AIR = Material.CAVE_AIR.createBlockData();
    private static final BlockData BEDROCK = Material.BEDROCK.createBlockData();
    private static final BlockData STONE = Material.STONE.createBlockData();
    private static final BlockData WATER = Material.WATER.createBlockData();
    private static final BlockData CHEST = Material.CHEST.createBlockData();
    private static final BlockData BARREL = Material.BARREL.createBlockData();
    private static final BlockData[] LAMP_POST = {Material.SPRUCE_FENCE.createBlockData(),
            Material.LANTERN.createBlockData()};
    private static final BlockData[] LAMP_TORCH = {Material.TORCH.createBlockData()};
    private static final BlockData[] ROCKS = rocks();

    final long seed;
    final int radiusChunks;
    final CaveStack stack;
    final CheckpointSites checkpoints;
    private final LayerRock layerRock;
    private final OreField ore;
    private final BlockData[] oreBlocks;
    private final Set<Material> ores = EnumSet.noneOf(Material.class);
    private final Landmarks landmarks;
    private final BlockData[] landmarkBlocks;
    private final LootSites loot;
    private final LampTrails lamps;
    private final BlockData[] checkpointBlocks;
    private final Map<Long, List<HubBlock>> hub = new HashMap<>();

    private record HubBlock(int y, BlockData block) { }

    /** Plans the whole mine; takes seconds, so never call it on the server thread. */
    MineTerrain(long seed, int radiusChunks) {
        this.seed = seed;
        this.radiusChunks = radiusChunks;
        stack = CaveStack.plan(radiusChunks, seed);
        layerRock = new LayerRock(stack, seed);
        ore = new OreField(stack, seed, oreTables());
        oreBlocks = new BlockData[ore.oreCount()];
        for (int i = 0; i < oreBlocks.length; i++) {
            oreBlocks[i] = Bukkit.createBlockData(ore.ore(i).id());
            ores.add(oreBlocks[i].getMaterial());
        }
        landmarks = Landmarks.plan(stack, seed);
        landmarkBlocks = parse(landmarks.palette());
        checkpoints = CheckpointSites.plan(stack);
        checkpointBlocks = parse(checkpoints.palette());
        loot = LootSites.plan(stack, landmarks, seed);
        lamps = LampTrails.plan(stack, landmarks, loot, checkpoints);
        for (var step : HubBuilder.build(bounds()).operations()) {
            BlockData block = step.kind() == SegmentGeometry.BlockKind.OPEN ? CAVE_AIR : block(step.blockId());
            hub.computeIfAbsent(CaveStack.key(step.position().x(), step.position().z()), k -> new ArrayList<>())
                    .add(new HubBlock(step.position().y(), block));
        }
    }

    /** One of the ores this mine is made with, so players may mine it. */
    boolean isOre(Material block) {
        return ores.contains(block);
    }

    boolean contains(int chunkX, int chunkZ) {
        return chunkX >= -radiusChunks && chunkX < radiusChunks && chunkZ >= -radiusChunks && chunkZ < radiusChunks;
    }

    /** The blocks of a chunk, indexed by {@link #index}; plain stone outside the mine. */
    BlockData[] chunk(int chunkX, int chunkZ) {
        BlockData[] blocks = new BlockData[256 * HEIGHT];
        if (!contains(chunkX, chunkZ)) {
            for (int i = 0; i < blocks.length; i++) {
                int y = i % HEIGHT;
                blocks[i] = y == 0 || y == HEIGHT - 1 ? BEDROCK : STONE;
            }
            return blocks;
        }
        Map<Long, int[]> oreColumns = ore.forChunk(chunkX, chunkZ).byColumn();
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                column(blocks, index(dx, MIN_Y, dz), (chunkX << 4) + dx, (chunkZ << 4) + dz, oreColumns);
            }
        }
        return blocks;
    }

    static int index(int dx, int y, int dz) {
        return ((dz << 4) + dx) * HEIGHT + y - MIN_Y;
    }

    private void column(BlockData[] out, int base, int x, int z, Map<Long, int[]> oreColumns) {
        long key = CaveStack.key(x, z);
        LayerRock.Rock[] rocks = layerRock.column(x, z, MIN_Y, HEIGHT);
        for (int i = 0; i < HEIGHT; i++) {
            out[base + i] = rocks[i] == null ? STONE : ROCKS[rocks[i].ordinal()];
        }
        for (int layer = 0; layer < stack.layers(); layer++) {
            CaveSheet sheet = stack.sheet(layer);
            if (sheet.isOpen(x, z)) {
                int floor = sheet.floorAt(x, z);
                open(out, base, floor + 1, floor + sheet.heightAt(x, z));
            }
        }
        int[] spans = stack.tubeSpans(x, z);
        if (spans != null) {
            for (int i = 0; i < spans.length; i += 2) {
                open(out, base, spans[i], spans[i + 1]);
            }
        }
        Integer landing = stack.dropperLandingFloor(x, z);
        if (landing != null) {
            set(out, base, landing + 1, WATER);
            set(out, base, landing + 2, WATER);
        }
        for (CaveStack.StairTread tread : stack.stairTreadsAt(x, z)) {
            set(out, base, tread.floor(), stair(tread));
        }
        edits(out, base, oreColumns.get(key), oreBlocks);
        edits(out, base, landmarks.columns().get(key), landmarkBlocks);
        for (int layer = 0; layer < stack.layers(); layer++) {
            LootSites.Site site = loot.atColumn(layer, x, z);
            if (site != null) {
                set(out, base, site.y(), "locker".equals(site.kind()) ? BARREL : CHEST);
            }
        }
        LampTrails.Lamp lamp = lamps.lamps().get(key);
        if (lamp != null) {
            BlockData[] post = lamp.onPost() ? LAMP_POST : LAMP_TORCH;
            for (int i = 0; i < post.length; i++) {
                set(out, base, lamp.floor() + 1 + i, post[i]);
            }
        }
        // Checkpoint pads go last so nothing above can break one.
        edits(out, base, checkpoints.columns().get(key), checkpointBlocks);
        for (HubBlock block : hub.getOrDefault(key, List.of())) {
            set(out, base, block.y(), block.block());
        }
        int edge = radiusChunks * 16;
        if (x == -edge || x == edge - 1 || z == -edge || z == edge - 1) {
            java.util.Arrays.fill(out, base, base + HEIGHT, BEDROCK);
        }
        out[base] = BEDROCK;
        out[base + HEIGHT - 1] = BEDROCK;
    }

    private static void open(BlockData[] out, int base, int low, int high) {
        for (int y = low; y <= high; y++) {
            set(out, base, y, AIR);
        }
    }

    private static void edits(BlockData[] out, int base, int[] edits, BlockData[] palette) {
        if (edits != null) {
            for (int i = 0; i < edits.length; i += 2) {
                set(out, base, edits[i], palette[edits[i + 1]]);
            }
        }
    }

    private static void set(BlockData[] out, int base, int y, BlockData block) {
        if (y >= MIN_Y && y < MIN_Y + HEIGHT) {
            out[base + y - MIN_Y] = block;
        }
    }

    private static final Map<String, BlockData> STAIRS = Map.of(
            "east", Bukkit.createBlockData("minecraft:cobblestone_stairs[facing=east]"),
            "west", Bukkit.createBlockData("minecraft:cobblestone_stairs[facing=west]"),
            "south", Bukkit.createBlockData("minecraft:cobblestone_stairs[facing=south]"),
            "north", Bukkit.createBlockData("minecraft:cobblestone_stairs[facing=north]"));

    private static BlockData stair(CaveStack.StairTread tread) {
        return STAIRS.get(tread.dx() > 0 ? "east" : tread.dx() < 0 ? "west" : tread.dz() > 0 ? "south" : "north");
    }

    private static BlockData[] rocks() {
        LayerRock.Rock[] rocks = LayerRock.Rock.values();
        BlockData[] blocks = new BlockData[rocks.length];
        for (LayerRock.Rock rock : rocks) {
            blocks[rock.ordinal()] = Bukkit.createBlockData("minecraft:" + rock.name().toLowerCase(Locale.ROOT));
        }
        return blocks;
    }

    private TopoBounds bounds() {
        int edge = radiusChunks * 16;
        return new TopoBounds(-edge, MIN_Y, -edge, edge - 1, MIN_Y + HEIGHT - 1, edge - 1);
    }

    /** The mod is written for 1.21.1; Minecraft 1.21.9 renamed the chain. */
    private static BlockData block(String state) {
        return Bukkit.createBlockData(state.replace("minecraft:chain[", "minecraft:iron_chain["));
    }

    private static BlockData[] parse(List<String> palette) {
        return palette.stream().map(MineTerrain::block).toArray(BlockData[]::new);
    }

    /** One weighted ore table per layer from the mod's own catalogue, without ores this server doesn't have. */
    private static List<List<OreField.Ore>> oreTables() {
        JsonObject root;
        try (var in = new InputStreamReader(
                MineTerrain.class.getResourceAsStream("/ore_catalog/standard.json"), StandardCharsets.UTF_8)) {
            root = JsonParser.parseReader(in).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<JsonObject> ores = new ArrayList<>();
        java.util.Set<String> known = new java.util.HashSet<>();
        for (JsonElement element : root.getAsJsonArray("ores")) {
            JsonObject entry = element.getAsJsonObject();
            String id = entry.get("block").getAsString();
            boolean resource = !entry.has("kind") || entry.get("kind").getAsString().equals("resource");
            if (resource && Registry.MATERIAL.get(NamespacedKey.fromString(id)) != null) {
                ores.add(entry);
                known.add(id);
            }
        }
        List<List<OreField.Ore>> tables = new ArrayList<>();
        for (int layer = 0; layer < CavePlanner.LAYERS; layer++) {
            List<OreField.Ore> table = new ArrayList<>();
            for (JsonObject entry : ores) {
                if (entry.get("tier").getAsString().equalsIgnoreCase(TIERS.get(layer))) {
                    String id = entry.get("block").getAsString();
                    OreRarity.Range size = OreRarity.sizeFor(id);
                    String variant = OreRock.variant(layer, id);
                    table.add(new OreField.Ore(known.contains(variant) ? variant : id,
                            entry.get("weight").getAsInt(), size.min(), size.max()));
                }
            }
            tables.add(table);
        }
        return tables;
    }
}
