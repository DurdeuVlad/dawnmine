package com.dwurdy.dawnmine.run;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Where a player who leaves the mine is put down: exactly where they stood when they entered, whatever the
 * ground is made of (slab, path, carpet, water, ladder). Only when that spot is blocked, dangerous or has lost
 * its ground is another one searched: first a few blocks around it, then the top of the ground there. A player
 * who entered under the open sky is never put into a cave.
 */
final class SurfaceLanding {
    /** How far a player may drop onto the ground: covers jumping while entering, and costs no health. */
    private static final int MAX_DROP = 3;
    private static final int NEARBY = 4;
    /** Search depth below and above in dimensions with a roof, where the top of the ground is the roof. */
    private static final int ROOFED_SEARCH = 32;
    /** Someone who crouched below a slab still fits there. */
    private static final double CROUCHING_HEIGHT = 1.5;

    private SurfaceLanding() {}

    /** The place to put the player, or null when nobody can stand anywhere near {@code wanted}. */
    static Vec3 find(ServerLevel level, Vec3 wanted) {
        loadAround(level, BlockPos.containing(wanted));
        if (canReturnTo(level, wanted)) {
            return wanted;
        }
        BlockPos origin = BlockPos.containing(wanted);
        boolean roofed = level.dimensionType().hasCeiling();
        boolean openSky = !roofed && seesSky(level, origin);
        Vec3 nearby = nearby(level, origin, openSky);
        if (nearby != null) {
            return nearby;
        }
        return roofed ? sameColumn(level, origin) : topOfTheGround(level, origin);
    }

    /** The game's collision check takes a chunk that is not loaded for empty: a filled-in spot would look free. */
    private static void loadAround(ServerLevel level, BlockPos origin) {
        int reach = NEARBY + 1;
        ChunkPos.rangeClosed(new ChunkPos(origin.offset(-reach, 0, -reach)), new ChunkPos(origin.offset(reach, 0, reach)))
                .forEach(chunk -> level.getChunk(chunk.x, chunk.z));
    }

    /** True when a player fits at this exact spot, nothing there hurts them, and something carries them. */
    private static boolean canReturnTo(ServerLevel level, Vec3 at) {
        double half = EntityType.PLAYER.getWidth() / 2.0;
        AABB body = new AABB(at.x - half, at.y, at.z - half, at.x + half, at.y + CROUCHING_HEIGHT, at.z + half)
                .deflate(1.0E-4);
        BlockPos feet = BlockPos.containing(at);
        if (collides(level, body) || !level.getWorldBorder().isWithinBounds(feet)
                || dangerous(level, feet) || dangerous(level, feet.above())) {
            return false;
        }
        for (int down = 0; down <= MAX_DROP; down++) {
            BlockPos below = feet.below(down);
            BlockState state = level.getBlockState(below);
            if (dangerous(level, below)) {
                return false;
            }
            if (state.getFluidState().is(FluidTags.WATER) || down == 0 && state.is(BlockTags.CLIMBABLE)
                    || collides(level, body.expandTowards(0.0, below.getY() - at.y - 1.0E-3, 0.0))) {
                return true;
            }
        }
        return false;
    }

    private static Vec3 nearby(ServerLevel level, BlockPos origin, boolean openSky) {
        Vec3 best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-NEARBY, -NEARBY, -NEARBY),
                origin.offset(NEARBY, NEARBY, NEARBY))) {
            double distance = pos.distSqr(origin);
            if (distance >= bestDistance || openSky && !seesSky(level, pos)) {
                continue;
            }
            Vec3 stand = standOn(level, pos);
            if (stand != null) {
                best = stand;
                bestDistance = distance;
            }
        }
        return best;
    }

    private static Vec3 sameColumn(ServerLevel level, BlockPos origin) {
        for (int distance = 1; distance <= ROOFED_SEARCH; distance++) {
            for (int dy : new int[] {distance, -distance}) {
                Vec3 stand = standOn(level, origin.above(dy));
                if (stand != null) {
                    return stand;
                }
            }
        }
        return null;
    }

    private static Vec3 topOfTheGround(ServerLevel level, BlockPos origin) {
        Vec3 best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos column : BlockPos.betweenClosed(origin.offset(-NEARBY, 0, -NEARBY),
                origin.offset(NEARBY, 0, NEARBY))) {
            BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column);
            double distance = column.distSqr(origin);
            if (distance >= bestDistance) {
                continue;
            }
            Vec3 stand = standOn(level, top);
            if (stand == null && level.getFluidState(top.below()).is(FluidTags.WATER)
                    && canReturnTo(level, Vec3.atBottomCenterOf(top))) {
                stand = Vec3.atBottomCenterOf(top);
            }
            if (stand != null) {
                best = stand;
                bestDistance = distance;
            }
        }
        return best;
    }

    /** Vanilla's own answer (beds, boats) to where a player stands in this block, but never under water. */
    private static Vec3 standOn(ServerLevel level, BlockPos pos) {
        if (!level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.above()).isEmpty()
                || level.isOutsideBuildHeight(pos.below())) {
            return null;
        }
        return DismountHelper.findSafeDismountLocation(EntityType.PLAYER, level, pos, true);
    }

    private static boolean seesSky(ServerLevel level, BlockPos pos) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ()) <= pos.getY() + 1;
    }

    private static boolean dangerous(ServerLevel level, BlockPos pos) {
        return EntityType.PLAYER.isBlockDangerous(level.getBlockState(pos));
    }

    private static boolean collides(ServerLevel level, AABB box) {
        for (VoxelShape shape : level.getBlockCollisions(null, box)) {
            if (!shape.isEmpty()) {
                return true;
            }
        }
        return false;
    }
}
