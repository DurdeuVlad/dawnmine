package com.dwurdy.dawnmine.run;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import org.slf4j.Logger;

/**
 * Finishes the chunk work that is under way before the server closes its worlds. While Minecraft stops, it looks at
 * every loaded chunk in each round and leaves one millisecond for making chunks. With a few hundred half made chunks
 * that time is used up before it starts, and the server hangs in "Saving worlds". The mine asks for many chunks
 * while it is built and reset, and for surface chunks when players leave, so all worlds are covered.
 *
 * <p>Mods such as Moonrise replace the whole chunk system and stop it in their own way. Then there is nothing to do
 * here. Whatever goes wrong in this class, the server must go on to save and close its worlds.
 */
public final class ShutdownGuard {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long WAIT_NANOS = 30_000_000_000L;
    private static final long POLL_NANOS = 100_000L;
    private static final int MIN_VIEW_DISTANCE = 2;
    /** The chunks of a world in any state of completion, and those already given up but not saved; not public.
     * SRG names of updatingChunkMap and pendingUnloads: Forge 1.20.1 runs on those, and translates them in development. */
    private static final Field CHUNKS = ObfuscationReflectionHelper.findField(ChunkMap.class, "f_140129_");
    private static final Field LEAVING = ObfuscationReflectionHelper.findField(ChunkMap.class, "f_140131_");

    private ShutdownGuard() {}

    public static void finishChunkWork(MinecraftServer server) {
        long started = System.nanoTime();
        long deadline = started + WAIT_NANOS;
        try {
            for (ServerLevel level : server.getAllLevels()) {
                if (!usesMinecraftsChunkSystem(level)) {
                    LOGGER.info("[dawnmine] Another mod manages the chunks, so it also finishes them.");
                    return;
                }
                finishChunkWork(level, deadline);
            }
        } catch (IllegalAccessException | RuntimeException e) {
            LOGGER.warn("[dawnmine] The chunk work could not be finished early; the server stops as usual.", e);
            return;
        }
        LOGGER.info("[dawnmine] Chunk work finished in {} ms, the worlds can close.",
                (System.nanoTime() - started) / 1_000_000L);
    }

    /** Moonrise leaves both maps null. */
    private static boolean usesMinecraftsChunkSystem(ServerLevel level) throws IllegalAccessException {
        ChunkMap chunks = level.getChunkSource().chunkMap;
        return CHUNKS.get(chunks) != null && LEAVING.get(chunks) != null;
    }

    private static void finishChunkWork(ServerLevel level, long deadline) throws IllegalAccessException {
        int unfinished = unfinished(level);
        if (unfinished > 0) {
            // Players are still online and keep asking for the land around them, which nobody will see any more.
            level.getChunkSource().setViewDistance(MIN_VIEW_DISTANCE);
        }
        while (unfinished > 0 && System.nanoTime() < deadline) {
            // As Minecraft does a moment later: without tickets no new work starts.
            level.getChunkSource().removeTicketsOnClosing();
            // Many small steps between two counts: counting looks at every loaded chunk.
            for (int step = 0; step < 50; step++) {
                if (!level.getChunkSource().pollTask()) {
                    LockSupport.parkNanos(POLL_NANOS);
                }
            }
            unfinished = unfinished(level);
        }
        if (unfinished > 0) {
            LOGGER.warn("[dawnmine] {} chunks of {} were still being made when the server stopped.",
                    unfinished, level.dimension().location());
        }
    }

    /** Chunks that are being made, or that others being made still need. */
    private static int unfinished(ServerLevel level) throws IllegalAccessException {
        int count = 0;
        for (Field map : new Field[] {CHUNKS, LEAVING}) {
            for (Object holder : ((Map<?, ?>) map.get(level.getChunkSource().chunkMap)).values()) {
                if (!((ChunkHolder) holder).getChunkToSave().isDone()) {
                    count++;
                }
            }
        }
        return count;
    }
}
