package com.dwurdy.dawnmine.generation;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;

/**
 * The finished world, seen by structure pieces the way they expect it during world generation.
 * Pieces ask the chunk to connect fences, torches and rails later. A finished chunk cannot do
 * that: it logs a warning for each block and leaves the fence unconnected. This view remembers
 * those blocks and {@link #settle} connects them once the structure is complete.
 */
final class ShapeSettlingLevel {
    private final ServerLevel level;
    private final Set<BlockPos> marked = new LinkedHashSet<>();
    private final WorldGenLevel view;

    ShapeSettlingLevel(ServerLevel level) {
        this.level = level;
        this.view = (WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),
                new Class<?>[] {WorldGenLevel.class}, (proxy, method, args) -> {
                    // Told apart by its types: a released server does not call this method "getChunk".
                    if (method.getReturnType() == ChunkAccess.class && args.length == 1
                            && args[0] instanceof BlockPos pos) {
                        return chunkAt(pos);
                    }
                    try {
                        return method.invoke(level, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    WorldGenLevel view() {
        return view;
    }

    private ChunkAccess chunkAt(BlockPos pos) {
        return new ImposterProtoChunk(level.getChunkAt(pos), true) {
            @Override
            public void markPosForPostprocessing(BlockPos marking) {
                marked.add(marking.immutable());
            }
        };
    }

    void settle() {
        for (BlockPos pos : marked) {
            BlockState state = level.getBlockState(pos);
            BlockState connected = Block.updateFromNeighbourShapes(state, level, pos);
            if (connected != state) {
                level.setBlock(pos, connected, Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_CLIENTS);
            }
        }
        marked.clear();
    }
}
