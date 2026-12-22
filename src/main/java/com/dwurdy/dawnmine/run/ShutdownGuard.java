package com.dwurdy.dawnmine.run;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.util.ObfuscationReflectionHelper;
import org.slf4j.Logger;

/**
 * Finishes the chunk work that is under way before the server closes its worlds. While Minecraft stops, it looks at
 * every loaded chunk in each round and leaves one millisecond for making chunks. With a few hundred half made chunks
 * that time is used up before it starts, and the server hangs in "Saving worlds". The mine asks for many chunks
 * while it is built and reset, and for surface chunks when players leave, so all worlds are covered.
 */
public final class ShutdownGuard {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long WAIT_NANOS = 30_000_000_000L;
    private static final long POLL_NANOS = 100_000L;
    private static final int MIN_VIEW_DISTANCE = 2;
    /** The chunks of a world in any state of completion, and those already given up but not saved; not public. */
    private static final Field CHUNKS = ObfuscationReflectionHelper.findField(ChunkMap.class, "updatingChunkMap");
    private static final Field LEAVING = ObfuscationReflectionHelper.findField(ChunkMap.class, "pendingUnloads");

    private ShutdownGuard() {}

    public static void finishChunkWork(MinecraftServer server) {
        long started = System.nanoTime();
        long deadline = started + WAIT_NANOS;
        for (ServerLevel level : server.getAllLevels()) {
            finishChunkWork(level, deadline);
        }
        LOGGER.info("[dawnmine] Chunk work finished in {} ms, the worlds can close.",
                (System.nanoTime() - started) / 1_000_000L);
    }

    static void finishChunkWork(ServerLevel level, long deadline) {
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
    static int unfinished(ServerLevel level) {
        int count = 0;
        try {
            for (Field map : new Field[] {CHUNKS, LEAVING}) {
                for (Object holder : ((Map<?, ?>) map.get(level.getChunkSource().chunkMap)).values()) {
                    if (!((ChunkHolder) holder).isReadyForSaving()) {
                        count++;
                    }
                }
            }
        } catch (IllegalAccessException e) {
            LOGGER.warn("[dawnmine] The unfinished chunks of {} can't be counted.", level.dimension().location(), e);
        }
        return count;
    }
}
