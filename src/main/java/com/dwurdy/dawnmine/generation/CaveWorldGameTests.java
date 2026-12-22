package com.dwurdy.dawnmine.generation;

import com.dwurdy.dawnmine.cave.CaveStack;
import com.dwurdy.dawnmine.cave.OreField;
import com.dwurdy.dawnmine.config.DawnmineConfig;
import com.dwurdy.dawnmine.gametest.PreparedFixture;
import com.dwurdy.dawnmine.run.MineManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Checks the finished mine itself, block by block, against the cave plan it was built from. */
@GameTestHolder("dawnmine")
@PrefixGameTestTemplate(false)
public final class CaveWorldGameTests {
    /** Half the side of the box searched around a motherlode centre. */
    private static final int MOTHERLODE_REACH = 24;
    private static final int MIN_MOTHERLODE_ORE = 100;
    /** Structures may cover a few planned ore blocks, never more than this share. */
    private static final double MIN_ORE_SHARE = 0.9;

    private static final int ROCK_SAMPLE_REACH = 900;
    private static final int ROCK_SAMPLE_STEP = 150;
    private static final int ROCK_SAMPLE_MIN_Y = -150;
    private static final int ROCK_SAMPLE_MAX_Y = 110;
    /** Structures and the hub are placed after the terrain and cover a few of the sampled columns. */
    private static final double MIN_SAME_ROCK = 0.98;

    private CaveWorldGameTests() { }

    @GameTest(template = "empty", timeoutTicks = 6000, batch = "dawnmine_hub_prepared")
    public static void everyLayerHasAWalkableWayDown(GameTestHelper helper) {
        PreparedFixture.awaitPrepared(helper, CaveWorldGameTests::checkWaysDown);
    }

    @GameTest(template = "empty", timeoutTicks = 6000, batch = "dawnmine_hub_prepared")
    public static void motherlodesHoldTheirOre(GameTestHelper helper) {
        PreparedFixture.awaitPrepared(helper, CaveWorldGameTests::checkMotherlodes);
    }

    @GameTest(template = "empty", timeoutTicks = 6000, batch = "dawnmine_hub_prepared")
    public static void aResetRestoresTheRockThatWasGenerated(GameTestHelper helper) {
        PreparedFixture.awaitPrepared(helper, CaveWorldGameTests::checkResetRock);
    }

    /** The generator and the daily reset build the rock on two paths; they must agree. */
    private static void checkResetRock(GameTestHelper helper) {
        ServerLevel mine = mine(helper);
        RunSeedNoiseLevelSource generator = (RunSeedNoiseLevelSource) mine.getChunkSource().getGenerator();
        int same = 0;
        int all = 0;
        String firstOther = "";
        for (int x = -ROCK_SAMPLE_REACH; x <= ROCK_SAMPLE_REACH; x += ROCK_SAMPLE_STEP) {
            for (int z = -ROCK_SAMPLE_REACH; z <= ROCK_SAMPLE_REACH; z += ROCK_SAMPLE_STEP) {
                var column = generator.baselineColumn(x, z, mine, mine.getChunkSource().randomState());
                for (int y = ROCK_SAMPLE_MIN_Y; y <= ROCK_SAMPLE_MAX_Y; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    all++;
                    if (mine.getBlockState(pos) == column.getBlock(y)) {
                        same++;
                    } else if (firstOther.isEmpty()) {
                        firstOther = pos.toShortString() + " is " + mine.getBlockState(pos)
                                + ", a reset would make it " + column.getBlock(y);
                    }
                }
            }
        }
        helper.assertTrue(same >= all * MIN_SAME_ROCK, same + " of " + all + " blocks match; " + firstOther);
    }

    private static void checkWaysDown(GameTestHelper helper) {
        ServerLevel mine = mine(helper);
        CaveStack stack = stack(helper);
        for (int layer = 0; layer < stack.layers() - 1; layer++) {
            List<String> blocked = new ArrayList<>();
            int open = 0;
            for (CaveStack.Descent descent : stack.descents()) {
                if (descent.fromLayer() != layer || descent.name().equals("dropper")) {
                    continue;
                }
                String problem = firstBlockedStep(mine, descent);
                if (problem == null) {
                    open++;
                } else {
                    blocked.add(descent.name() + " " + problem);
                }
            }
            helper.assertTrue(open > 0, "no staircase leads down from layer " + layer + ": " + blocked);
            helper.assertTrue(blocked.isEmpty(), "blocked staircase on layer " + layer + ": " + blocked);
        }
    }

    /** Null when a player can walk every step of the descent. */
    private static String firstBlockedStep(ServerLevel mine, CaveStack.Descent descent) {
        for (int i = 0; i < descent.length(); i++) {
            BlockPos floor = new BlockPos(descent.xs()[i], descent.floors()[i], descent.zs()[i]);
            if (mine.getBlockState(floor).getCollisionShape(mine, floor).isEmpty()) {
                return "has no floor at " + floor.toShortString();
            }
            for (BlockPos body : List.of(floor.above(), floor.above(2))) {
                if (!mine.getBlockState(body).getCollisionShape(mine, body).isEmpty()) {
                    return "is closed at " + body.toShortString() + " by " + mine.getBlockState(body);
                }
            }
        }
        return null;
    }

    private static void checkMotherlodes(GameTestHelper helper) {
        ServerLevel mine = mine(helper);
        CaveStack stack = stack(helper);
        OreField field = CaveTerrain.oreField(stack, MineManager.get(mine.getServer()).data().seed());
        for (int layer = 0; layer < stack.layers(); layer++) {
            for (int[] centre : field.motherlodeCentres(layer)) {
                int planned = 0;
                int present = 0;
                for (Map.Entry<Long, int[]> column : field.forBox(centre[0] - MOTHERLODE_REACH,
                        centre[1] - MOTHERLODE_REACH, centre[0] + MOTHERLODE_REACH,
                        centre[1] + MOTHERLODE_REACH).byColumn().entrySet()) {
                    int x = (int) (column.getKey() >> 32);
                    int z = (int) (long) column.getKey();
                    int[] ores = column.getValue();
                    for (int i = 0; i < ores.length; i += 2) {
                        planned++;
                        String found = BuiltInRegistries.BLOCK.getKey(
                                mine.getBlockState(new BlockPos(x, ores[i], z)).getBlock()).toString();
                        if (found.equals(field.ore(ores[i + 1]).id())) {
                            present++;
                        }
                    }
                }
                String where = "motherlode of layer " + layer + " at " + centre[0] + ", " + centre[1];
                helper.assertTrue(present >= MIN_MOTHERLODE_ORE, where + " holds only " + present + " ore blocks");
                helper.assertTrue(present >= planned * MIN_ORE_SHARE,
                        where + " holds " + present + " of " + planned + " planned ore blocks");
            }
        }
    }

    private static ServerLevel mine(GameTestHelper helper) {
        ServerLevel mine = helper.getLevel().getServer().getLevel(MineManager.MINE_DIMENSION);
        helper.assertTrue(mine != null, "mine dimension not loaded");
        return mine;
    }

    private static CaveStack stack(GameTestHelper helper) {
        return CaveTerrain.stack(MineManager.get(helper.getLevel().getServer()).data().seed(),
                DawnmineConfig.mineRegionRadiusChunks());
    }
}
