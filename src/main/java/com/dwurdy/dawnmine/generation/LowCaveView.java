package com.dwurdy.dawnmine.generation;

import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * The mine as structures see it that only accept a low cave. Some structures (Valhelsia's spawner rooms) look for
 * a cave at most eight blocks high in the generator's own column. The mine's caves are carved afterwards, so that
 * column is solid rock and they would decline every site. The height they pick here does not matter: the placer
 * moves every layout onto the real cave floor and checks it there.
 */
final class LowCaveView extends NoiseBasedChunkGenerator {
    private static final int SPACING = 16;
    private static final int CAVE_HEIGHT = 6;

    LowCaveView(NoiseBasedChunkGenerator mine) {
        super(mine.getBiomeSource(), mine.generatorSettings());
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        NoiseColumn solid = super.getBaseColumn(x, z, level, random);
        BlockState[] states = new BlockState[level.getHeight()];
        for (int i = 0; i < states.length; i++) {
            int y = level.getMinBuildHeight() + i;
            states[i] = inCave(y) ? Blocks.CAVE_AIR.defaultBlockState() : solid.getBlock(y);
        }
        return new NoiseColumn(level.getMinBuildHeight(), states);
    }

    private static boolean inCave(int y) {
        return Math.floorMod(y, SPACING) >= SPACING - CAVE_HEIGHT;
    }
}
