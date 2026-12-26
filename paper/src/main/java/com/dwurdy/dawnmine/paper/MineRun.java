package com.dwurdy.dawnmine.paper;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;

/**
 * The current run: its seed, its terrain, and the work that changes the world. A reset gives the mine a new
 * seed and rewrites the chunks that exist; chunks nobody generated yet simply come out of the new seed.
 */
final class MineRun {
    static final NamespacedKey MINE = new NamespacedKey("dawnmine", "mine");
    static final int RADIUS = 64;
    private static final int CHUNKS = 4 * RADIUS * RADIUS;
    /** Chunks being loaded or compared in the background at once. */
    private static final int WINDOW = 24;
    private static final long TICK_BUDGET_NANOS = 15_000_000L;

    enum Work { NONE, GENERATE, RESET, VERIFY }

    /** The changes a chunk needs, worked out off the server thread. */
    private record Restored(Chunk chunk, int[] at, BlockData[] to, int mismatches) { }

    private final DawnminePlugin plugin;
    private final File file;
    private long seed;
    private volatile CompletableFuture<MineTerrain> terrain;

    private Work work = Work.NONE;
    private int cursor;
    private int finished;
    private final ArrayDeque<CompletableFuture<Restored>> window = new ArrayDeque<>();
    private Restored applying;
    private int applied;
    private long startedNanos;
    private long blocksChanged;
    private long mismatches;
    private long busiestNanos;

    MineRun(DawnminePlugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "run.yml");
        YamlConfiguration saved = YamlConfiguration.loadConfiguration(file);
        seed = saved.contains("seed") ? saved.getLong("seed") : new Random().nextLong();
        if (saved.getBoolean("resetting")) {
            work = Work.RESET;
            cursor = finished = saved.getInt("cursor");
            startedNanos = System.nanoTime();
        }
        plan();
        save();
    }

    private void plan() {
        long planned = seed;
        terrain = CompletableFuture.supplyAsync(() -> new MineTerrain(planned, RADIUS));
        terrain.exceptionally(t -> {
            plugin.getSLF4JLogger().error("Planning the mine of seed {} failed", planned, t);
            return null;
        });
    }

    private void save() {
        YamlConfiguration out = new YamlConfiguration();
        out.set("seed", seed);
        out.set("resetting", work == Work.RESET);
        out.set("cursor", finished);
        try {
            out.save(file);
        } catch (IOException e) {
            plugin.getSLF4JLogger().error("The mine's state could not be saved to {}", file, e);
        }
    }

    World world() {
        return Bukkit.getWorld(MINE);
    }

    boolean busy() {
        return work != Work.NONE;
    }

    boolean open() {
        return work != Work.RESET && terrain.isDone() && !terrain.isCompletedExceptionally();
    }

    MineTerrain terrain() {
        return terrain.join();
    }

    String describe() {
        return "seed " + seed + ", " + (terrain.isDone() ? "planned" : "planning") + ", work " + work
                + (busy() ? " " + finished + "/" + CHUNKS : "");
    }

    /** Fills chunks as the server generates them, on the server's own worker threads. */
    BlockPopulator populator() {
        return new BlockPopulator() {
            @Override
            public void populate(WorldInfo info, Random random, int chunkX, int chunkZ, LimitedRegion region) {
                MineTerrain mine = terrain.join();
                if (!mine.contains(chunkX, chunkZ)) {
                    return;
                }
                BlockData[] blocks = mine.chunk(chunkX, chunkZ);
                for (int dz = 0; dz < 16; dz++) {
                    for (int dx = 0; dx < 16; dx++) {
                        int x = (chunkX << 4) + dx;
                        int z = (chunkZ << 4) + dz;
                        for (int y = MineTerrain.MIN_Y; y < MineTerrain.MIN_Y + MineTerrain.HEIGHT; y++) {
                            BlockData block = blocks[MineTerrain.index(dx, y, dz)];
                            if (block.getMaterial() != org.bukkit.Material.STONE) {
                                region.setBlockData(x, y, z, block);
                            }
                        }
                    }
                }
            }
        };
    }

    void start(Work next) {
        if (next == Work.RESET) {
            Collection<Player> inside = world().getPlayers();
            for (Player player : inside) {
                player.teleportAsync(plugin.surface(player));
            }
            seed = new Random().nextLong();
            plan();
        }
        work = next;
        cursor = finished = 0;
        blocksChanged = mismatches = busiestNanos = 0;
        startedNanos = System.nanoTime();
        save();
    }

    void tick() {
        if (work == Work.NONE || !terrain.isDone()) {
            return;
        }
        if (terrain.isCompletedExceptionally()) {
            return; // stays locked; the failure is in the log
        }
        long began = System.nanoTime();
        while (window.size() < WINDOW && cursor < CHUNKS) {
            window.add(read(cursor++));
        }
        while (System.nanoTime() - began < TICK_BUDGET_NANOS) {
            if (applying == null) {
                if (window.isEmpty() || !window.peek().isDone()) {
                    break;
                }
                applying = window.poll().join();
                applied = 0;
                if (work == Work.RESET && applying.chunk() != null) {
                    empty(applying.chunk());
                }
                mismatches += applying.mismatches();
            }
            if (work == Work.RESET && !apply(began)) {
                break;
            }
            applying = null;
            finished++;
        }
        busiestNanos = Math.max(busiestNanos, System.nanoTime() - began);
        if (finished == CHUNKS) {
            plugin.getSLF4JLogger().info(
                    "{} done: {} chunks in {} s, {} blocks changed, {} mismatches, busiest tick {} ms", work, CHUNKS,
                    (System.nanoTime() - startedNanos) / 1_000_000_000L, blocksChanged, mismatches,
                    busiestNanos / 1_000_000L);
            work = Work.NONE;
            save();
        } else if (work == Work.RESET && Bukkit.getCurrentTick() % 100 == 0) {
            save();
        }
    }

    /** Things players left behind, and what is inside containers, belong to the old run. */
    private static void empty(Chunk chunk) {
        for (Entity entity : chunk.getEntities()) {
            if (!(entity instanceof Player)) {
                entity.remove();
            }
        }
        for (BlockState state : chunk.getTileEntities(false)) {
            BlockData same = state.getBlockData();
            state.getBlock().setType(org.bukkit.Material.AIR, false);
            state.getBlock().setBlockData(same, false);
        }
    }

    private boolean apply(long began) {
        int[] at = applying.at();
        while (applied < at.length) {
            int packed = at[applied];
            Block block = applying.chunk().getBlock(packed & 15, (packed >> 8) + MineTerrain.MIN_Y, packed >> 4 & 15);
            block.setBlockData(applying.to()[applied++], false);
            blocksChanged++;
            if ((applied & 255) == 0 && System.nanoTime() - began > TICK_BUDGET_NANOS) {
                return false;
            }
        }
        return true;
    }

    private CompletableFuture<Restored> read(int index) {
        int chunkX = index % (2 * RADIUS) - RADIUS;
        int chunkZ = index / (2 * RADIUS) - RADIUS;
        boolean generate = work == Work.GENERATE;
        MineTerrain mine = terrain.join();
        return world().getChunkAtAsync(chunkX, chunkZ, generate).thenCompose(chunk -> {
            if (chunk == null || generate) {
                return CompletableFuture.completedFuture(new Restored(null, new int[0], null, 0));
            }
            ChunkSnapshot before = chunk.getChunkSnapshot(false, false, false);
            return CompletableFuture.supplyAsync(() -> compare(mine, chunk, before));
        });
    }

    private static Restored compare(MineTerrain mine, Chunk chunk, ChunkSnapshot before) {
        BlockData[] wanted = mine.chunk(before.getX(), before.getZ());
        int[] at = new int[1024];
        BlockData[] to = new BlockData[1024];
        int n = 0;
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                for (int i = 0; i < MineTerrain.HEIGHT; i++) {
                    int y = MineTerrain.MIN_Y + i;
                    BlockData want = wanted[MineTerrain.index(dx, y, dz)];
                    if (!before.getBlockData(dx, y, dz).equals(want)) {
                        if (n == at.length) {
                            at = java.util.Arrays.copyOf(at, n * 2);
                            to = java.util.Arrays.copyOf(to, n * 2);
                        }
                        at[n] = i << 8 | dz << 4 | dx;
                        to[n++] = want;
                    }
                }
            }
        }
        return new Restored(chunk, java.util.Arrays.copyOf(at, n), java.util.Arrays.copyOf(to, n), n);
    }
}
