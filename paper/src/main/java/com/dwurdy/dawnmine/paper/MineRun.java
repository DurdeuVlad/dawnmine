package com.dwurdy.dawnmine.paper;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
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
 * The current run: its seed, its terrain, what happened in it, and the work that changes the world. A reset
 * gives the mine a new seed and rewrites every chunk. All of it is in {@code run.yml}, so a server that stops
 * halfway goes on where it was.
 */
final class MineRun {
    static final NamespacedKey MINE = new NamespacedKey("dawnmine", "mine");
    /** Chunks being loaded or compared in the background at once. */
    private static final int WINDOW = 24;
    private static final long TICK_BUDGET_NANOS = 15_000_000L;

    enum Work { NONE, GENERATE, RESET, VERIFY }

    enum Status { UNINITIALIZED, PREPARING, RESETTING, READY }

    /** The changes a chunk needs, worked out off the server thread. */
    private record Restored(Chunk chunk, int[] at, BlockData[] to, int mismatches) { }

    private final DawnminePlugin plugin;
    private final File file;
    private Status status;
    private long seed;
    private int radius;
    /** What the current work covers: also the outer chunks of a wider mine that a smaller one replaces. */
    private int sweep;
    /** The owner's ore changes this run was made with. */
    private String changes;
    private int failedPlans;
    private String lastDue;
    private String schedule;
    /** Checkpoints somebody reached in this run; everybody can travel to them. */
    private final Set<String> found = new LinkedHashSet<>();
    /** Things that happen once per run, by name. */
    private final Set<String> claims = new HashSet<>();
    private boolean dirty;
    private volatile CompletableFuture<MineTerrain> terrain;

    private Work work = Work.NONE;
    private int cursor;
    private int finished;
    private int told;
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
        status = Status.valueOf(saved.getString("status", "UNINITIALIZED"));
        seed = saved.contains("seed") ? saved.getLong("seed") : new Random().nextLong();
        radius = saved.getInt("radius", plugin.settings().number("mineRegionRadiusChunks"));
        sweep = saved.getInt("sweep", radius);
        changes = saved.getString("changes", "");
        lastDue = saved.getString("lastDue", "");
        schedule = saved.getString("schedule", "");
        found.addAll(saved.getStringList("checkpoints"));
        claims.addAll(saved.getStringList("claims"));
        if (status == Status.PREPARING || status == Status.RESETTING) {
            work = status == Status.RESETTING ? Work.RESET : Work.GENERATE;
            cursor = finished = saved.getInt("cursor");
            startedNanos = System.nanoTime();
        }
        plan();
    }

    private void plan() {
        long planned = seed;
        int size = radius;
        var ores = Tuning.parse(changes);
        terrain = CompletableFuture.supplyAsync(() -> new MineTerrain(planned, size, ores));
        terrain.exceptionally(t -> {
            plugin.getSLF4JLogger().error("Planning the mine of seed {} failed", planned, t);
            return null;
        });
    }

    void save() {
        dirty = false;
        YamlConfiguration out = new YamlConfiguration();
        out.set("status", status.name());
        out.set("seed", seed);
        out.set("radius", radius);
        out.set("sweep", sweep);
        out.set("cursor", work == Work.VERIFY ? 0 : finished);
        out.set("changes", changes);
        out.set("lastDue", lastDue);
        out.set("schedule", schedule);
        out.set("checkpoints", List.copyOf(found));
        out.set("claims", List.copyOf(claims));
        try {
            out.save(file);
        } catch (IOException e) {
            plugin.getSLF4JLogger().error("The mine's state could not be saved to {}", file, e);
        }
    }

    World world() {
        return Bukkit.getWorld(MINE);
    }

    long seed() {
        return seed;
    }

    Status status() {
        return status;
    }

    boolean busy() {
        return work != Work.NONE;
    }

    /** Players may be inside: the run is finished and its plan is in memory. */
    boolean open() {
        return status == Status.READY && planned();
    }

    boolean planned() {
        return terrain.isDone() && !terrain.isCompletedExceptionally();
    }

    /** Only when {@link #planned}: otherwise this waits for the plan. */
    MineTerrain terrain() {
        return terrain.join();
    }

    int percent() {
        return (int) (100L * finished / chunks());
    }

    private int chunks() {
        return 4 * sweep * sweep;
    }

    String describe() {
        return "Run: seed " + seed + ", radius " + radius + " chunks, " + status
                + (busy() ? ", " + work + " " + finished + "/" + chunks() + " chunks" : "");
    }

    /** The last scheduled reset that was used, as local time, or "" before the first. */
    String lastDue() {
        return lastDue;
    }

    String schedule() {
        return schedule;
    }

    void noteDue(String due, String at) {
        lastDue = due;
        schedule = at;
        save();
    }

    Set<String> found() {
        return found;
    }

    /** True the first time in this run. */
    boolean find(String checkpoint) {
        boolean first = found.add(checkpoint);
        dirty |= first;
        return first;
    }

    boolean claimed(String what) {
        return claims.contains(what);
    }

    /** True the first time in this run. */
    boolean claim(String what) {
        boolean first = claims.add(what);
        dirty |= first;
        return first;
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

    /** Begins the first mine, or a check of the current one against its plan. */
    void start(Work next) {
        if (next == Work.GENERATE) {
            status = Status.PREPARING;
            radius = plugin.settings().number("mineRegionRadiusChunks");
            changes = plugin.tuning().changes();
            plan();
        }
        work = next;
        sweep = radius;
        begin();
    }

    /** Replaces the mine by a new one, or by itself as it was planned. The caller has sent the players away. */
    void reset(boolean repair) {
        status = Status.RESETTING;
        work = Work.RESET;
        sweep = radius;
        if (!repair) {
            seed = new Random().nextLong();
            radius = plugin.settings().number("mineRegionRadiusChunks");
            sweep = Math.max(sweep, radius);
            changes = plugin.tuning().changes();
        }
        found.clear();
        claims.clear();
        plan();
        begin();
    }

    private void begin() {
        window.clear();
        applying = null;
        cursor = finished = told = 0;
        blocksChanged = mismatches = busiestNanos = 0;
        startedNanos = System.nanoTime();
        save();
    }

    void tick() {
        if (dirty && Bukkit.getCurrentTick() % 100 == 0) {
            save();
        }
        if (work == Work.NONE || !terrain.isDone()) {
            return;
        }
        if (terrain.isCompletedExceptionally()) {
            // Nothing is built yet, so another seed can take over. If that fails too, the mine stays locked.
            if (cursor == 0 && work != Work.VERIFY && failedPlans++ < 5) {
                seed = new Random().nextLong();
                plan();
                save();
            }
            return;
        }
        failedPlans = 0;
        if (work == Work.RESET && someoneInside()) {
            return;
        }
        long began = System.nanoTime();
        while (window.size() < WINDOW && cursor < chunks()) {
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
        if (finished == chunks()) {
            finish();
            return;
        }
        if (work != Work.VERIFY && percent() >= told + 25) {
            told = percent() / 25 * 25;
            plugin.tellStaff((work == Work.RESET ? "The reset" : "The first mine") + " is " + told + "% done.");
        }
        if (status != Status.READY && Bukkit.getCurrentTick() % 100 == 0) {
            save();
        }
    }

    private void finish() {
        long seconds = (System.nanoTime() - startedNanos) / 1_000_000_000L;
        plugin.getSLF4JLogger().info(
                "{} done: {} chunks in {} s, {} blocks changed, {} mismatches, busiest tick {} ms", work, chunks(),
                seconds, blocksChanged, mismatches, busiestNanos / 1_000_000L);
        if (work == Work.VERIFY) {
            plugin.tellStaff("Check done: " + (mismatches == 0 ? "every block is as planned."
                    : mismatches + " blocks differ from the plan. Blocks that players mined count too."));
        }
        boolean opened = status != Status.READY;
        work = Work.NONE;
        status = Status.READY;
        save();
        if (opened) {
            plugin.opened(seconds);
        }
    }

    /** A new mine is built only when the old one is empty. Somebody on the death screen is not in the way. */
    private boolean someoneInside() {
        List<Player> inside = world().getPlayers().stream().filter(player -> !player.isDead()).toList();
        if (inside.isEmpty()) {
            return false;
        }
        if (Bukkit.getCurrentTick() % 20 == 0) {
            inside.forEach(plugin.travel()::leave);
        }
        if (Bukkit.getCurrentTick() % 1200 == 0) {
            plugin.tellStaff("The reset waits: these players could not be moved out of the mine: "
                    + String.join(", ", inside.stream().map(Player::getName).toList()) + ".");
        }
        return true;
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
        int chunkX = index % (2 * sweep) - sweep;
        int chunkZ = index / (2 * sweep) - sweep;
        MineTerrain mine = terrain.join();
        boolean onlyGenerate = work == Work.GENERATE;
        // A reset also makes the chunks that are missing, for example after the mine got wider.
        boolean mayGenerate = onlyGenerate || work == Work.RESET && mine.contains(chunkX, chunkZ);
        return world().getChunkAtAsync(chunkX, chunkZ, mayGenerate).thenCompose(chunk -> {
            if (chunk == null || onlyGenerate) {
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
