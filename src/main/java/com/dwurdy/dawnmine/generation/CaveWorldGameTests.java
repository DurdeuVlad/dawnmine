package com.dwurdy.dawnmine.generation;

import com.dwurdy.dawnmine.gametest.GameTestValues;
import com.dwurdy.dawnmine.cave.CaveStack;
import com.dwurdy.dawnmine.cave.OreField;
import com.dwurdy.dawnmine.config.DawnmineConfig;
import com.dwurdy.dawnmine.gametest.PreparedFixture;
import com.dwurdy.dawnmine.run.MineManager;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Checks the finished mine itself, block by block, against the cave plan it was built from. */
@GameTestHolder("dawnmine")
@PrefixGameTestTemplate(false)
public final class CaveWorldGameTests {
    /** Half the side of the box searched around a motherlode centre. */
    private static final int MOTHERLODE_REACH = 24;
    private static final int MIN_MOTHERLODE_ORE = 100;
    /** Structures may cover a few planned ore blocks, never more than this share. */
    private static final double MIN_ORE_SHARE = 0.9;

    private static final int WALK_WIDTH = 3;
    private static final int SAFE_DROP = 3;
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

    @GameTest(template = "empty", timeoutTicks = 6000, batch = "dawnmine_hub_prepared")
    public static void aFinishedMineHoldsOnlyItsOwnPlan(GameTestHelper helper) {
        PreparedFixture.awaitPrepared(helper, CaveWorldGameTests::checkHeldPlans);
    }

    private static void checkHeldPlans(GameTestHelper helper) {
        long seed = MineManager.get(helper.getLevel().getServer()).data().seed();
        int shell = DawnmineConfig.mineRegionRadiusChunks();
        CaveStack today = CaveTerrain.stack(seed, shell);
        CaveTerrain.stack(seed + 1, shell);
        CaveTerrain.keepOnly(seed, shell);
        GameTestValues.assertValueEqual(helper, CaveTerrain.plansHeld(), 1, "cave plans held after the mine is finished");
        helper.assertTrue(CaveTerrain.stack(seed, shell) == today, "the plan of the open mine was dropped");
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
                String problem = whereWalkEnds(mine, descent);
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

    /** Null when a player can walk from the top to the bottom without breaking or placing a block. */
    private static String whereWalkEnds(ServerLevel mine, CaveStack.Descent descent) {
        Set<Long> near = new HashSet<>();
        for (int i = 0; i < descent.length(); i++) {
            for (int dx = -WALK_WIDTH; dx <= WALK_WIDTH; dx++) {
                for (int dz = -WALK_WIDTH; dz <= WALK_WIDTH; dz++) {
                    near.add(CaveStack.key(descent.xs()[i] + dx, descent.zs()[i] + dz));
                }
            }
        }
        BlockPos start = landing(mine, new BlockPos(descent.top().x(), descent.top().y(), descent.top().z()));
        if (start == null) {
            return "has nowhere to stand at the top " + descent.top();
        }
        Deque<BlockPos> open = new ArrayDeque<>(List.of(start));
        Set<BlockPos> seen = new HashSet<>(open);
        BlockPos deepest = start;
        while (!open.isEmpty()) {
            BlockPos at = open.poll();
            deepest = at.getY() < deepest.getY() ? at : deepest;
            if (Math.abs(at.getX() - descent.bottom().x()) <= 1 && Math.abs(at.getZ() - descent.bottom().z()) <= 1
                    && Math.abs(at.getY() - descent.bottom().y()) <= 1) {
                return null;
            }
            boolean canJump = isFree(mine, at.above(2));
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos next = at.relative(side);
                if (!near.contains(CaveStack.key(next.getX(), next.getZ())) || !isFree(mine, next.above())) {
                    continue;
                }
                BlockPos feet = isFree(mine, next) ? landing(mine, next)
                        : canJump && isFree(mine, next.above(2)) ? next.above() : null;
                if (feet != null && seen.add(feet)) {
                    open.add(feet);
                }
            }
        }
        return "ends at " + deepest.toShortString() + ", the bottom is " + descent.bottom();
    }

    /** Where a player stepping into a free cell comes to stand without fall damage, or null. */
    private static BlockPos landing(ServerLevel mine, BlockPos cell) {
        for (int drop = 0; drop <= SAFE_DROP; drop++) {
            if (!isFree(mine, cell.below(drop + 1))) {
                return cell.below(drop);
            }
        }
        return null;
    }

    private static boolean isFree(ServerLevel mine, BlockPos pos) {
        return mine.getBlockState(pos).getCollisionShape(mine, pos).isEmpty();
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

    /** Valhelsia Structures scans down for a cave of one to eight blocks and declines the site without one. */
    @GameTest(template = "empty", batch = "low_cave_view")
    public static void structuresThatNeedALowCaveAreShownOne(GameTestHelper helper) {
        ServerLevel mine = mine(helper);
        RunSeedNoiseLevelSource generator = (RunSeedNoiseLevelSource) mine.getChunkSource().getGenerator();
        var column = new LowCaveView(generator).getBaseColumn(0, 0, mine,
                generator.runState(mine.getChunkSource().randomState()));
        int height = 0;
        int caves = 0;
        for (int y = 0; y > mine.getMinBuildHeight(); y--) {
            if (column.getBlock(y).isAir()) {
                height++;
            } else if (height > 0) {
                helper.assertTrue(height <= 8, "the cave above y " + y + " is " + height + " blocks high");
                caves++;
                height = 0;
            }
        }
        helper.assertTrue(caves > 0, "no cave in the column");
        helper.succeed();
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
