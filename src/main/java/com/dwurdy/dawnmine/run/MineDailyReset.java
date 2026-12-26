package com.dwurdy.dawnmine.run;

import com.mojang.logging.LogUtils;
import com.dwurdy.dawnmine.command.MineMessages;
import com.dwurdy.dawnmine.config.DawnmineConfig;
import com.dwurdy.dawnmine.generation.BoundedFlatLevelSource;
import com.dwurdy.dawnmine.generation.MineShellGeometry;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LightEngine;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

/**
 * Scheduled daily reset of the shared Dawnmine (M7).
 *
 * <p>At {@code resetHour:resetMinute} in {@code resetTimeZone} the scheduler
 * warns only mine occupants at the configured offsets, locks entry with
 * {@link RunStatus#RESETTING}, evacuates every occupant to a safe surface
 * position, restores every recorded mine-owned chunk column to the generated
 * flat baseline (bounded columns per tick), discards non-player entities and
 * loose drops inside owned volumes, and then creates exactly one new shared
 * run through the normal initialization path.
 *
 * <p>Idempotency is driven by two persisted fields: {@code resetPhase} (the
 * in-flight transaction) and {@code lastResetDue} (the last completed
 * scheduled occurrence). A restart or downtime always converges to exactly one
 * reset per scheduled occurrence: nothing happens while the phase is consumed,
 * and an in-flight phase resumes instead of restarting.
 */
public final class MineDailyReset {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Schedule evaluation frequency; cleanup work runs every tick. */
    private static final int SCHEDULE_CHECK_TICKS = 20;
    /** Maximum on-disk existence probes in flight at once. */
    private static final int EXISTENCE_PROBE_WINDOW = 256;
    /** Bounded chunk-column restore work per cleanup tick. */
    private static final int RESTORES_PER_TICK = 4;
    /** Chunk columns whose new terrain is computed ahead of the cursor, on the background threads. */
    private static final int BASELINE_WINDOW = 24;
    private static final long CLEANUP_BUDGET_NANOS = 15_000_000L;
    /** The next columns are read from disk in the background. A server without any spare time never gets
     * to finish that; after this long on one column it is read directly. Real time, not ticks: a server that
     * is behind runs its ticks back to back, without a moment for chunk loading in between. */
    private static final long COLUMN_LOAD_PATIENCE_NANOS = 30_000_000_000L;
    /** The same for the place a player is moved to; shorter, because the mine is already locked. */
    private static final long ARRIVAL_PATIENCE_NANOS = 10_000_000_000L;
    /** Asked for again every tick while a column is next; runs out two seconds after it is restored. */
    private static final TicketType<ChunkPos> RESET_TICKET = TicketType.create(
            "dawnmine_reset", java.util.Comparator.comparingLong(ChunkPos::toLong), 40);
    /** Ticks spent discarding late-loading entity sections before finalize. */
    private static final int SETTLE_TICKS = 15;
    /** Automatic cleanup/finalize retries before the reset halts for staff. */
    private static final int MAX_RESET_ATTEMPTS = 3;
    private static final long FAILURE_BACKOFF_TICKS = 100;

    private static MineDailyReset instance;

    private final MinecraftServer server;
    private final MineManager manager;

    /** Session-only cleanup bookkeeping. Resume rebuilds all of it from the
     * persisted phase/cursor, so nothing here needs to be saved. */
    private List<OwnedVolume> mineVolumes = List.of();
    private List<Long> resetColumns = List.of();
    private boolean columnsBuilt;
    /** M14d: last 10%-bucket of cleanup progress already announced to admins, so a reset that
     * takes a while says something while it runs instead of only on completion. -1 means nothing
     * announced yet this reset. */
    private int lastCleanupProgressBucket = -1;
    private int probesIssued;
    private final TreeMap<Integer, CompletableFuture<Optional<CompoundTag>>> probes = new TreeMap<>();
    /** The new terrain of the next columns, by column index: 256 block columns, x first. */
    private final Map<Integer, CompletableFuture<NoiseColumn[]>> baselines = new HashMap<>();
    /** The column the cleanup waits for and since when. */
    private int waitingColumn = -1;
    private long waitingSinceNanos;
    /** When the reset began to wait for arrivals to load; 0 while it does not wait. */
    private long arrivalsAwaitedSinceNanos;
    private int settleTicks;
    private long retryNotBeforeTick = Long.MIN_VALUE;
    private List<BlockState> flatLayers;
    private com.dwurdy.dawnmine.generation.RunSeedNoiseLevelSource noiseGenerator;
    private int shellRadius;
    private String warnedForInstant = "";
    private final Set<Integer> warningsSent = new HashSet<>();
    private long resetStartedNanos;
    private int blocksRestored;
    private int blockEntitiesRemoved;
    private int entitiesDiscarded;
    private int columnsMissing;
    private int evacuees;

    private MineDailyReset(MinecraftServer server) {
        this.server = server;
        this.manager = MineManager.get(server);
    }

    public static synchronized MineDailyReset get(MinecraftServer server) {
        if (instance == null || instance.server != server) {
            instance = new MineDailyReset(server);
        }
        return instance;
    }

    public static synchronized void clear() {
        instance = null;
    }

    /** Called once the saved run has been loaded by the server. */
    public synchronized void onServerStarted() {
        MineRunData data = manager.data();
        if (data.resetInProgress()) {
            // The wall-clock start is session-only; a resumed transaction
            // measures elapsed time from this resume instead of the raw
            // nanoTime epoch.
            resetStartedNanos = System.nanoTime();
            LOGGER.info("[dawnmine] Resuming daily reset phase {} for occurrence {} at column {}.",
                    data.resetPhase(), data.resetDue(), data.resetCursor());
        }
    }

    public void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer() == server) {
            tick();
        }
    }

    /** One scheduler tick. Visible for tests so phases can be driven
     * deterministically without waiting on the wall clock. */
    public synchronized void tick() {
        MineRunData data = manager.data();
        if (data.hasUnsupportedSchema()) {
            return;
        }
        if (data.resetInProgress()) {
            if (server.getTickCount() >= retryNotBeforeTick) {
                driveReset(data);
            }
            return;
        }
        if (server.getTickCount() % SCHEDULE_CHECK_TICKS != 0) {
            return;
        }
        evaluate(ZonedDateTime.now(DawnmineConfig.resetZoneId()));
    }

    /**
     * One scheduling evaluation at the given instant: deliver any due advance
     * warnings to mine occupants, then start the reset when the most recent
     * scheduled occurrence has not been consumed yet. Calling this with a
     * fixed instant is how tests exercise just-before/at/after behaviour.
     */
    public synchronized void evaluate(ZonedDateTime now) {
        MineRunData data = manager.data();
        if (data.hasUnsupportedSchema() || data.resetInProgress()) {
            return;
        }
        evaluate(now, DawnmineConfig.resetHour(), DawnmineConfig.resetMinute(), DawnmineConfig.resetDays());
    }

    /** {@link #evaluate(ZonedDateTime)} with an explicit schedule, so tests can
     * change the schedule between evaluations without touching the config. */
    public synchronized void evaluate(ZonedDateTime now, int hour, int minute) {
        evaluate(now, hour, minute, ResetDays.EVERY);
    }

    /** {@link #evaluate(ZonedDateTime, int, int)} on these weekdays only. */
    public synchronized void evaluate(ZonedDateTime now, int hour, int minute, ResetDays days) {
        MineRunData data = manager.data();
        if (data.hasUnsupportedSchema() || data.resetInProgress()) {
            return;
        }
        String schedule = ResetSchedule.signature(hour, minute, now.getZone(), days);
        if (days.isNever()) {
            data.noteResetSchedule(schedule);
            return;
        }
        maybeWarn(now, ResetSchedule.nextOccurrence(now, hour, minute, days));
        ZonedDateTime due = ResetSchedule.lastOccurrence(now, hour, minute, days);
        String dueKey = ResetSchedule.key(due);
        String previousSchedule = data.resetSchedule();
        data.noteResetSchedule(schedule);
        if (dueKey.equals(data.lastResetDue())) {
            return;
        }
        if (!previousSchedule.isEmpty() && !previousSchedule.equals(schedule)) {
            // The admin moved the reset time. The occurrence the new schedule
            // puts in the past was never announced and nobody was warned, so
            // it is consumed; the next reset is the next real occurrence,
            // with its normal warnings.
            data.noteResetDueConsumed(dueKey);
            MineMessages.notifyAdmins(server,
                    "Reset schedule changed to " + schedule + "; the next reset is "
                            + ResetSchedule.key(ResetSchedule.nextOccurrence(now, hour, minute, days))
                            + " (no reset now).");
            LOGGER.info("[dawnmine] Reset schedule changed {} -> {}; consumed {} instead of resetting now.",
                    previousSchedule, schedule, dueKey);
            return;
        }
        switch (data.status()) {
            case UNINITIALIZED -> {
                // No run exists to reset; consume the occurrence so a later
                // initialization is never surprised by a stale catch-up.
                data.noteResetDueConsumed(dueKey);
            }
            case READY, FAILED, RESETTING -> beginReset(dueKey);
            case INITIALIZING -> { /* setup in flight; evaluated again next tick */ }
        }
    }

    // ------------------------------------------------------------------
    // Advance warnings (mine occupants only)
    // ------------------------------------------------------------------

    private void maybeWarn(ZonedDateTime now, ZonedDateTime next) {
        String nextKey = ResetSchedule.key(next);
        if (!nextKey.equals(warnedForInstant)) {
            warnedForInstant = nextKey;
            warningsSent.clear();
        }
        List<Integer> due = ResetSchedule.warningsDue(
                DawnmineConfig.resetWarningMinutes(), warningsSent::contains, now, next);
        if (due.isEmpty()) {
            return;
        }
        warningsSent.addAll(due);
        long minutes = Math.max(1, ResetSchedule.minutesRemaining(now, next));
        MineMessages.notifyMineOccupants(server,
                "The Dawnmine resets in about " + minutes + " minute" + (minutes == 1 ? "" : "s")
                        + " - use '/dawnmine leave' to bank what you are carrying.");
        LOGGER.info("[dawnmine] Warned {} mine occupant(s) about the {} reset ({} minute(s) remaining).",
                manager.occupants().size(), nextKey, minutes);
    }

    // ------------------------------------------------------------------
    // Reset transaction
    // ------------------------------------------------------------------

    private void beginReset(String dueKey) {
        MineRunData data = manager.data();
        resetSessionState();
        resetStartedNanos = System.nanoTime();
        data.markStatus(RunStatus.RESETTING); // lock entry before any cleanup
        // Arm the incoming run's seed, size and layout now so cleanup restores terrain for
        // the run being created, not the run being torn down; beginNewRun
        // records and consumes it during FINALIZING.
        data.armPendingRun(data.computeNextSeed(server.getWorldData().worldGenOptions().seed()),
                DawnmineConfig.layout(), DawnmineConfig.mineRegionRadiusChunks());
        data.beginDailyReset(dueKey);
        int inside = manager.livingOccupants().size();
        // The incoming caves are planned once everybody is out (driveCleaning): planning keeps the threads
        // busy that load the chunks the players arrive in.
        if (arrivalsLoaded()) {
            evacuees += evacuateOccupants();
        }
        MineMessages.notifyAdmins(server,
                "Daily mine reset " + dueKey + " started; entry is locked until the new run is ready.");
        LOGGER.info("[dawnmine] Daily reset {} started (players inside: {}).", dueKey, inside);
    }

    private void resetSessionState() {
        mineVolumes = List.of();
        resetColumns = List.of();
        columnsBuilt = false;
        lastCleanupProgressBucket = -1;
        probesIssued = 0;
        probes.clear();
        baselines.clear();
        waitingColumn = -1;
        settleTicks = 0;
        retryNotBeforeTick = Long.MIN_VALUE;
        flatLayers = null;
        noiseGenerator = null;
        shellRadius = -1;
        resetStartedNanos = 0L;
        blocksRestored = 0;
        blockEntitiesRemoved = 0;
        entitiesDiscarded = 0;
        columnsMissing = 0;
        evacuees = 0;
        arrivalsAwaitedSinceNanos = 0L;
    }

    private void ensureCleanupState(MineRunData data) {
        if (columnsBuilt) {
            return;
        }
        List<OwnedVolume> volumes = new ArrayList<>();
        for (OwnedVolume volume : data.ownedVolumes()) {
            if (volume.dimension().equals(MineManager.MINE_DIMENSION)) {
                volumes.add(volume);
            }
        }
        // A larger mine takes in ground that this run never owned: chunks saved there earlier, at the edge
        // of view or by a larger run before, have to become part of the new mine as well.
        int radius = data.generatedRadiusChunks();
        if (radius > data.radiusChunks()) {
            volumes.add(new OwnedVolume("next_region", MineManager.MINE_DIMENSION,
                    new BlockPos(-radius * 16, manager.mineLevel().getMinBuildHeight(), -radius * 16),
                    new BlockPos(radius * 16 - 1, manager.mineLevel().getMaxBuildHeight() - 1, radius * 16 - 1)));
        }
        mineVolumes = volumes;
        LinkedHashSet<Long> columns = new LinkedHashSet<>();
        for (OwnedVolume volume : volumes) {
            int minChunkX = volume.min().getX() >> 4;
            int maxChunkX = volume.max().getX() >> 4;
            int minChunkZ = volume.min().getZ() >> 4;
            int maxChunkZ = volume.max().getZ() >> 4;
            for (int cx = minChunkX; cx <= maxChunkX; cx++) {
                for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                    columns.add(ChunkPos.asLong(cx, cz));
                }
            }
        }
        resetColumns = List.copyOf(columns);
        // The persisted cursor counts completed columns in this same order;
        // issue probes only for the columns still ahead of it.
        probesIssued = data.resetCursor();
        columnsBuilt = true;
    }

    private void driveReset(MineRunData data) {
        if (resetStartedNanos == 0L) {
            resetStartedNanos = System.nanoTime();
        }
        if (data.status() == RunStatus.FAILED && data.resetAttempts() >= MAX_RESET_ATTEMPTS) {
            // Halted for staff: '/dawnmine reset retry' re-arms the attempts.
            // Checked here for BOTH phases so driveCleaning cannot re-mark the
            // run RESETTING and silently resume a cleanup staff halted.
            return;
        }
        switch (data.resetPhase()) {
            case CLEANING -> driveCleaning(data);
            case FINALIZING -> driveFinalizing(data);
            case NONE -> { /* raced with completion; nothing to do */ }
        }
    }

    private void driveCleaning(MineRunData data) {
        ServerLevel mine = manager.mineLevel();
        if (mine == null) {
            // The dimension cannot normally disappear; if it does, the phase
            // stays CLEANING and '/dawnmine reset status' shows the stall.
            if (server.getTickCount() % 1200 == 0) {
                LOGGER.warn("[dawnmine] Daily reset cleanup is waiting for dimension {} to load.",
                        MineManager.MINE_DIMENSION.location());
            }
            return;
        }
        // A reset owns the mine no matter which status a crash left behind.
        if (data.status() != RunStatus.RESETTING) {
            data.markStatus(RunStatus.RESETTING);
        }
        if (!arrivalsLoaded()) {
            return;
        }
        evacuees += evacuateOccupants();
        if (!manager.livingOccupants().isEmpty()) {
            failReset(data, "evacuation blocked; occupants remain in the mine");
            return;
        }
        ensureCleanupState(data);
        if (!baselineResolved(mine)) {
            failReset(data, "the mine dimension does not use a supported bounded generator; "
                    + "cleanup cannot restore the baseline");
            return;
        }
        if (noiseGenerator != null && data.pendingSeed() != 0
                && !com.dwurdy.dawnmine.generation.CaveTerrain.plannedOrStarted(data.pendingSeed(), shellRadius)) {
            return; // the new caves are still being planned in the background: the server must not wait for them
        }
        long deadline = System.nanoTime() + CLEANUP_BUDGET_NANOS;
        int restores = 0;
        int cursor = data.resetCursor();
        requestColumns(mine, cursor);
        while (cursor < resetColumns.size() && restores < RESTORES_PER_TICK
                && System.nanoTime() < deadline) {
            issueProbes(mine, cursor);
            ColumnState state = resolveColumnState(mine, cursor);
            if (state == ColumnState.PENDING) {
                break;
            }
            if (state == ColumnState.EXISTS) {
                CompletableFuture<NoiseColumn[]> baseline = baselines.get(cursor);
                if (noiseGenerator != null && (baseline == null || !baseline.isDone())
                        || !columnLoaded(mine, cursor)) {
                    probes.put(cursor, CompletableFuture.completedFuture(Optional.of(new CompoundTag())));
                    break; // it is still being read, or its new terrain computed, in the background
                }
                baselines.remove(cursor);
                try {
                    restoreColumn(mine, cursor, baseline == null ? null : baseline.join());
                    restores++;
                } catch (RuntimeException e) {
                    failReset(data, "chunk column " + describeColumn(cursor)
                            + " could not be restored: " + e.getMessage());
                    LOGGER.warn("[dawnmine] Daily reset cleanup failed on column {}.",
                            describeColumn(cursor), e);
                    return;
                }
            } else {
                baselines.remove(cursor);
                columnsMissing++;
            }
            cursor++;
            data.setResetCursor(cursor);
        }
        issueProbes(mine, cursor);
        entitiesDiscarded += discardOwnedEntities(mine);
        // M14d: a reset can take minutes on a large shell; say something every 10% instead of
        // leaving admins to poll '/dawnmine reset status' themselves or hear nothing until it's
        // done. Never fires at 0% (nothing to report yet) or past completion (the finish log
        // below already covers that).
        if (!resetColumns.isEmpty() && cursor < resetColumns.size()) {
            int percent = (int) (100L * cursor / resetColumns.size());
            int bucket = percent / 10;
            if (bucket > lastCleanupProgressBucket && bucket > 0) {
                lastCleanupProgressBucket = bucket;
                MineMessages.notifyAdmins(server,
                        "Daily mine reset: cleanup " + (bucket * 10) + "% done (" + cursor + "/"
                                + resetColumns.size() + " columns).");
            }
        }
        if (cursor >= resetColumns.size()) {
            settleTicks++;
            if (settleTicks >= SETTLE_TICKS) {
                entitiesDiscarded += discardOwnedEntities(mine);
                data.markResetFinalizing();
                LOGGER.info("[dawnmine] Daily reset {} finished cleanup: {} columns checked ({} skipped, "
                                + "{} blocks restored, {} block entities removed, {} entities discarded).",
                        data.resetDue(), cursor, columnsMissing, blocksRestored,
                        blockEntitiesRemoved, entitiesDiscarded);
            }
        }
    }

    private void driveFinalizing(MineRunData data) {
        ServerLevel mine = manager.mineLevel();
        if (mine == null) {
            if (server.getTickCount() % 1200 == 0) {
                LOGGER.warn("[dawnmine] Daily reset finalize is waiting for dimension {} to load.",
                        MineManager.MINE_DIMENSION.location());
            }
            return;
        }
        // Rebuild the session bookkeeping even though the cleanup loop is
        // done: after a restart into FINALIZING the owned-volume list is
        // empty, which would silently disable the entity purge below and
        // misreport the checked-column count in the completion summary.
        ensureCleanupState(data);
        entitiesDiscarded += discardOwnedEntities(mine);
        if (!arrivalsLoaded()) {
            return;
        }
        evacuees += evacuateOccupants();
        List<MineManager.Step> steps = manager.initialize();
        if (steps.stream().allMatch(MineManager.Step::ok)) {
            String consumed = data.resetDue();
            data.completeDailyReset(consumed);
            long elapsedMs = (System.nanoTime() - resetStartedNanos) / 1_000_000L;
            String summary = "daily reset " + consumed + " complete: new run " + data.runId()
                    + " (day " + data.dayId() + "), " + resetColumns.size() + " columns checked, "
                    + blocksRestored + " blocks restored, " + blockEntitiesRemoved + " block entities removed, "
                    + entitiesDiscarded + " entities discarded, " + evacuees + " player(s) evacuated, "
                    + elapsedMs + " ms";
            LOGGER.info("[dawnmine] {}", summary);
            MineMessages.notifyAdmins(server,
                    "Daily mine reset: the old mine is cleared, run " + data.runId()
                            + " is being prepared. Everyone is told when it opens.");
            resetSessionState();
        } else {
            int attempts = data.noteResetAttempt();
            String detail = steps.stream().filter(step -> !step.ok())
                    .map(step -> step.name() + ": " + step.detail())
                    .findFirst().orElse("unknown failure");
            if (attempts >= MAX_RESET_ATTEMPTS) {
                data.markFailed("daily reset finalize failed " + attempts + " times; last step: " + detail
                        + "; inspect '/dawnmine reset status' then '/dawnmine reset retry'");
                LOGGER.error("[dawnmine] Daily reset halted after {} finalize attempts: {}",
                        attempts, detail);
                MineMessages.notifyAdmins(server,
                        "Daily mine reset is halted: " + detail
                                + " - see '/dawnmine reset status' and retry with '/dawnmine reset retry'.");
            } else {
                retryNotBeforeTick = server.getTickCount() + FAILURE_BACKOFF_TICKS;
                LOGGER.warn("[dawnmine] Daily reset finalize attempt {} failed ({}); retrying.",
                        attempts, detail);
            }
        }
    }

    private void failReset(MineRunData data, String detail) {
        int attempts = data.noteResetAttempt();
        data.markFailed("daily reset " + data.resetPhase().name().toLowerCase()
                + " failed (attempt " + attempts + "): " + detail);
        if (attempts >= MAX_RESET_ATTEMPTS) {
            MineMessages.notifyAdmins(server,
                    "Daily mine reset is halted after " + attempts + " attempts: " + detail
                            + " - see '/dawnmine reset status' and retry with '/dawnmine reset retry'.");
        } else {
            retryNotBeforeTick = server.getTickCount() + FAILURE_BACKOFF_TICKS;
        }
    }

    // ------------------------------------------------------------------
    // Bounded owned-volume cleanup
    // ------------------------------------------------------------------

    private enum ColumnState { PENDING, EXISTS, MISSING }

    /** Issues on-disk existence probes ahead of the cleanup cursor. Chunk
     * regions are only checked, never generated: a column that does not exist
     * is already at baseline and is skipped for free. */
    private void issueProbes(ServerLevel mine, int fromCursor) {
        if (noiseGenerator != null) {
            var random = mine.getChunkSource().randomState();
            for (int index = fromCursor; index < Math.min(resetColumns.size(), fromCursor + BASELINE_WINDOW); index++) {
                baselines.computeIfAbsent(index, wanted -> {
                    ChunkPos chunk = new ChunkPos(resetColumns.get(wanted));
                    var generator = noiseGenerator;
                    return CompletableFuture.supplyAsync(() -> {
                        NoiseColumn[] columns = new NoiseColumn[256];
                        for (int i = 0; i < columns.length; i++) {
                            columns[i] = generator.baselineColumn(chunk.getMinBlockX() + (i >> 4),
                                    chunk.getMinBlockZ() + (i & 15), mine, random);
                        }
                        return columns;
                    }, net.minecraft.Util.backgroundExecutor());
                });
            }
        }
        while (probesIssued < resetColumns.size()
                && probesIssued < fromCursor + EXISTENCE_PROBE_WINDOW
                && probes.size() < EXISTENCE_PROBE_WINDOW) {
            int index = probesIssued++;
            long packed = resetColumns.get(index);
            int cx = ChunkPos.getX(packed);
            int cz = ChunkPos.getZ(packed);
            if (mine.getChunkSource().hasChunk(cx, cz)) {
                probes.put(index, CompletableFuture.completedFuture(Optional.of(new CompoundTag())));
            } else {
                probes.put(index, mine.getChunkSource().chunkMap.read(new ChunkPos(cx, cz)));
            }
        }
    }

    /** Loads the next columns that exist on disk, so that the server does not wait for each one. */
    private void requestColumns(ServerLevel mine, int fromCursor) {
        for (int index = fromCursor; index < Math.min(resetColumns.size(), fromCursor + BASELINE_WINDOW); index++) {
            CompletableFuture<Optional<CompoundTag>> probe = probes.get(index);
            if (probe != null && probe.isDone()
                    && (probe.isCompletedExceptionally() || probe.join().isPresent())) {
                ChunkPos pos = new ChunkPos(resetColumns.get(index));
                mine.getChunkSource().addRegionTicket(RESET_TICKET, pos, 0, pos);
            }
        }
    }

    private boolean columnLoaded(ServerLevel mine, int cursor) {
        ChunkPos pos = new ChunkPos(resetColumns.get(cursor));
        if (cursor != waitingColumn) {
            waitingColumn = cursor;
            waitingSinceNanos = System.nanoTime();
        }
        return mine.getChunkSource().getChunkNow(pos.x, pos.z) != null
                || System.nanoTime() - waitingSinceNanos > COLUMN_LOAD_PATIENCE_NANOS;
    }

    private ColumnState resolveColumnState(ServerLevel mine, int cursor) {
        CompletableFuture<Optional<CompoundTag>> probe = probes.get(cursor);
        if (probe == null) {
            return ColumnState.PENDING;
        }
        if (!probe.isDone()) {
            return ColumnState.PENDING;
        }
        probes.remove(cursor);
        Optional<CompoundTag> result;
        try {
            result = probe.join();
        } catch (RuntimeException e) {
            // An unreadable region entry is treated as existing so the column
            // still gets a real load+restore attempt below.
            LOGGER.warn("[dawnmine] Existence probe for {} failed; attempting restore anyway.",
                    describeColumn(cursor), e);
            return ColumnState.EXISTS;
        }
        return result.isPresent() ? ColumnState.EXISTS : ColumnState.MISSING;
    }

    private String describeColumn(int cursor) {
        if (cursor < 0 || cursor >= resetColumns.size()) {
            return "column index " + cursor;
        }
        long packed = resetColumns.get(cursor);
        return "[" + ChunkPos.getX(packed) + ", " + ChunkPos.getZ(packed) + "]";
    }

    /** Restores every block inside the recorded owned volumes of this chunk
     * column to the generator baseline, and removes block entities there.
     * For the run-seeded noise generator the baseline is the fresh terrain
     * the new run's seed produces; nothing outside the volumes is touched. */
    private void restoreColumn(ServerLevel mine, int cursor, NoiseColumn[] noiseColumns) {
        long packed = resetColumns.get(cursor);
        int cx = ChunkPos.getX(packed);
        int cz = ChunkPos.getZ(packed);
        LevelChunk chunk = mine.getChunk(cx, cz);
        int minY = chunk.getMinBuildHeight();
        int topY = minY + chunk.getHeight() - 1;
        int changed = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (OwnedVolume volume : mineVolumes) {
            int x0 = Math.max(volume.min().getX(), cx * 16);
            int x1 = Math.min(volume.max().getX(), cx * 16 + 15);
            int y0 = Math.max(volume.min().getY(), minY);
            int y1 = Math.min(volume.max().getY(), topY);
            int z0 = Math.max(volume.min().getZ(), cz * 16);
            int z1 = Math.min(volume.max().getZ(), cz * 16 + 15);
            if (x0 > x1 || y0 > y1 || z0 > z1) {
                continue;
            }
            for (int y = y0; y <= y1; y++) {
                LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
                if (section == null) {
                    continue;
                }
                for (int x = x0; x <= x1; x++) {
                    for (int z = z0; z <= z1; z++) {
                        BlockState baseline = baselineAt(mine, noiseColumns, cx, cz, x, y, z, minY, topY);
                        BlockState before = section.getBlockState(x & 15, y & 15, z & 15);
                        if (before.equals(baseline)) {
                            continue;
                        }
                        section.setBlockState(x & 15, y & 15, z & 15, baseline);
                        pos.set(x, y, z);
                        // Rock for other rock is most of a column and changes no light.
                        if (LightEngine.hasDifferentLightProperties(chunk, pos, before, baseline)) {
                            mine.getChunkSource().getLightEngine().checkBlock(pos);
                        }
                        changed++;
                    }
                }
            }
        }
        int removedEntities = 0;
        for (BlockPos blockEntityPos : List.copyOf(chunk.getBlockEntities().keySet())) {
            if (insideMineVolumes(blockEntityPos)) {
                chunk.removeBlockEntity(blockEntityPos);
                removedEntities++;
            }
        }
        if (changed > 0 || removedEntities > 0) {
            chunk.setUnsaved(true);
            Set<Heightmap.Types> heightmapTypes = new HashSet<>();
            for (Map.Entry<Heightmap.Types, Heightmap> entry : chunk.getHeightmaps()) {
                heightmapTypes.add(entry.getKey());
            }
            if (!heightmapTypes.isEmpty()) {
                Heightmap.primeHeightmaps(chunk, heightmapTypes);
            }
        }
        blocksRestored += changed;
        blockEntitiesRemoved += removedEntities;
    }

    /** The block the configured generator produces at this position:
     * the full-height bedrock shell and roof inside the shell boundary,
     * then the run-seeded noise terrain column (or the flat layers when
     * the legacy flat generator is installed). */
    private BlockState baselineAt(ServerLevel mine, NoiseColumn[] columns,
                                  int cx, int cz, int x, int y, int z, int minY, int topY) {
        if (MineShellGeometry.inside(cx, cz, shellRadius)) {
            boolean side = (MineShellGeometry.isWestWall(cx, shellRadius) && x == cx * 16)
                    || (MineShellGeometry.isEastWall(cx, shellRadius) && x == cx * 16 + 15)
                    || (MineShellGeometry.isNorthWall(cz, shellRadius) && z == cz * 16)
                    || (MineShellGeometry.isSouthWall(cz, shellRadius) && z == cz * 16 + 15);
            if (side || y == topY) {
                return Blocks.BEDROCK.defaultBlockState();
            }
        }
        if (noiseGenerator != null) {
            BlockState state = columns[(x & 15) << 4 | z & 15].getBlock(y);
            return state != null ? state : Blocks.AIR.defaultBlockState();
        }
        int layer = y - minY;
        if (layer >= 0 && layer < flatLayers.size()) {
            BlockState state = flatLayers.get(layer);
            if (state != null) {
                return state;
            }
        }
        return Blocks.AIR.defaultBlockState();
    }

    private boolean baselineResolved(ServerLevel mine) {
        if (flatLayers != null || noiseGenerator != null) {
            return true;
        }
        ChunkGenerator generator = mine.getChunkSource().getGenerator();
        if (generator instanceof com.dwurdy.dawnmine.generation.RunSeedNoiseLevelSource noise) {
            noiseGenerator = noise;
            shellRadius = noise.shellRadiusChunks();
            return true;
        }
        if (!(generator instanceof BoundedFlatLevelSource bounded)) {
            return false;
        }
        // getLayers() is the generator's own expanded per-height block list:
        // index (y - minBuildHeight) is exactly what the chunk generator
        // writes for that layer, with air above the last layer.
        flatLayers = List.copyOf(bounded.settings().getLayers());
        shellRadius = bounded.shellRadiusChunks();
        return true;
    }

    private boolean insideMineVolumes(BlockPos pos) {
        for (OwnedVolume volume : mineVolumes) {
            if (volume.contains(pos)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Evacuation and entity/drop purge
    // ------------------------------------------------------------------

    /** Whether everybody inside can be moved without the server waiting for chunks; true after a few seconds anyway. */
    private boolean arrivalsLoaded() {
        boolean loaded = true;
        for (ServerPlayer player : manager.livingOccupants()) {
            loaded &= manager.arrivalLoaded(player);
        }
        if (loaded) {
            arrivalsAwaitedSinceNanos = 0L;
            return true;
        }
        if (arrivalsAwaitedSinceNanos == 0L) {
            arrivalsAwaitedSinceNanos = System.nanoTime();
        }
        return System.nanoTime() - arrivalsAwaitedSinceNanos > ARRIVAL_PATIENCE_NANOS;
    }

    /** Moves every player inside the mine to their safe surface position.
     * Runs every cleanup tick so nobody can stand inside while terrain or
     * entities are being cleared. */
    private int evacuateOccupants() {
        int moved = 0;
        for (ServerPlayer player : manager.livingOccupants()) {
            MineManager.LeaveResult result = manager.leave(player);
            if (result == MineManager.LeaveResult.LEFT) {
                moved++;
                player.sendSystemMessage(Component.literal(
                        "The Dawnmine is resetting for a new run - you were moved to the surface "
                                + "with everything you carried."));
            } else {
                MineMessages.notifyAdmins(server,
                        "Could not evacuate " + player.getGameProfile().getName()
                                + " from the resetting mine (" + result + "); the reset continues "
                                + "and they must not re-enter.");
                LOGGER.warn("[dawnmine] Evacuation of {} during daily reset returned {}.",
                        player.getGameProfile().getName(), result);
            }
        }
        return moved;
    }

    /** Discards every non-player entity inside the recorded mine-owned
     * volumes: tracked encounter mobs, loose drops, experience orbs, and any
     * other mine-owned entity. Runs every cleanup tick and during the settle
     * window so entities from just-loaded sections are caught too. */
    private int discardOwnedEntities(ServerLevel mine) {
        int discarded = 0;
        List<Entity> targets = new ArrayList<>();
        for (Entity entity : mine.getAllEntities()) {
            if (entity instanceof Player) {
                continue;
            }
            if (insideMineVolumes(entity.blockPosition())) {
                targets.add(entity);
            }
        }
        for (Entity entity : targets) {
            entity.discard();
            discarded++;
        }
        return discarded;
    }

    // ------------------------------------------------------------------
    // Admin surface
    // ------------------------------------------------------------------

    public enum RequestResult { STARTED, ALREADY_RUNNING, REJECTED }

    /** Operator-triggered reset. Uses a synthetic occurrence key so a manual
     * reset never consumes or collides with a real scheduled occurrence. */
    public synchronized RequestResult requestManualReset() {
        MineRunData data = manager.data();
        if (data.resetInProgress() || data.hasUnsupportedSchema()) {
            return data.resetInProgress() ? RequestResult.ALREADY_RUNNING : RequestResult.REJECTED;
        }
        if (data.status() == RunStatus.UNINITIALIZED || data.status() == RunStatus.INITIALIZING) {
            return RequestResult.REJECTED;
        }
        String manualKey = "manual:" + LocalDateTime.now(DawnmineConfig.resetZoneId());
        beginReset(manualKey);
        return RequestResult.STARTED;
    }

    /** Re-arms a halted reset; the scheduler continues on the next ticks. */
    public synchronized boolean retryReset() {
        MineRunData data = manager.data();
        if (!data.resetInProgress()) {
            return false;
        }
        data.clearResetAttempts();
        retryNotBeforeTick = Long.MIN_VALUE;
        LOGGER.info("[dawnmine] Daily reset {} re-armed by staff at column {}/{}.",
                data.resetDue(), data.resetCursor(), resetColumns.size());
        return true;
    }

    /** Human-readable next reset for status output. */
    public String nextResetDescription() {
        ZonedDateTime now = ZonedDateTime.now(DawnmineConfig.resetZoneId());
        ZonedDateTime next = ResetSchedule.nextOccurrence(
                now, DawnmineConfig.resetHour(), DawnmineConfig.resetMinute(), DawnmineConfig.resetDays());
        if (next == null) {
            return "when an operator runs '/dawnmine reset now'";
        }
        long minutes = ResetSchedule.minutesRemaining(now, next);
        return next.toLocalDate() + " " + String.format("%02d:%02d",
                DawnmineConfig.resetHour(), DawnmineConfig.resetMinute())
                + " " + DawnmineConfig.resetZoneId()
                + " (in " + (minutes >= 48 * 60 ? minutes / (24 * 60) + " days)"
                        : minutes / 60 + "h " + minutes % 60 + "m)");
    }

    public List<String> statusLines() {
        MineRunData data = manager.data();
        List<String> lines = new ArrayList<>();
        lines.add("=== Daily reset status ===");
        lines.add("Schedule: " + manager.effectiveResetDescription()
                + " (next: " + nextResetDescription() + ")");
        List<Integer> warnings = DawnmineConfig.resetWarningMinutes();
        lines.add("Warnings: " + (warnings.isEmpty() ? "disabled"
                : warnings + " minute(s) before, mine occupants only"));
        lines.add("Last finished reset: " + data.lastResetFinished(DawnmineConfig.resetZoneId()));
        lines.add("Transaction: " + (data.resetInProgress()
                ? data.resetPhase() + " '" + data.resetDue() + "' - " + data.resetCursor()
                        + (columnsBuilt ? "/" + resetColumns.size() : "") + " columns, "
                        + data.resetAttempts() + " attempt(s), " + blocksRestored
                        + " blocks restored, " + entitiesDiscarded + " entities discarded"
                : "none"));
        if (data.status() == RunStatus.FAILED) {
            lines.add("Run state: FAILED - " + data.lastError());
        }
        return lines;
    }

    /** Effective schedule description reused by '/dawnmine status'. */
    public String effectiveScheduleSummary() {
        return manager.effectiveResetDescription();
    }
}
