package com.dwurdy.dawnmine.run;

import com.dwurdy.dawnmine.gametest.GameTestValues;
import com.dwurdy.dawnmine.gametest.MockServerPlayers;
import com.dwurdy.dawnmine.topology.HubLayout;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Players come back from the mine to the spot they entered from, not into the cave below it. */
@GameTestHolder("dawnmine")
@PrefixGameTestTemplate(false)
public final class SurfaceLandingGameTests {
    private static final String BATCH = "surface_landing";
    private static final int HALF = 6;
    private static final int CAVE_DEPTH = 21;

    private SurfaceLandingGameTests() {}

    /** An open platform high in the air with a second floor, the cave, below it. */
    private static final class Ground implements AutoCloseable {
        private final ServerLevel level;
        /** The block a player's feet are in when they stand on the platform. */
        private final BlockPos feet;

        Ground(GameTestHelper helper) {
            level = helper.getLevel();
            feet = helper.absolutePos(BlockPos.ZERO).atY(200);
            floor(feet.below(), Blocks.STONE);
            floor(feet.below(CAVE_DEPTH + 1), Blocks.STONE);
        }

        private void floor(BlockPos center, Block block) {
            for (BlockPos pos : BlockPos.betweenClosed(center.offset(-HALF, 0, -HALF), center.offset(HALF, 0, HALF))) {
                set(pos, block.defaultBlockState());
            }
        }

        void set(BlockPos pos, BlockState state) {
            level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }

        Vec3 at(double height) {
            return new Vec3(feet.getX() + 0.3, feet.getY() + height, feet.getZ() + 0.7);
        }

        Vec3 find(double height) {
            return SurfaceLanding.find(level, at(height));
        }

        @Override
        public void close() {
            for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-HALF, -CAVE_DEPTH - 1, -HALF),
                    feet.offset(HALF, 4, HALF))) {
                set(pos, Blocks.AIR.defaultBlockState());
            }
        }
    }

    private record Stand(BlockState ground, BlockState feet, double height) {
        Stand(Block ground, double height) {
            this(ground.defaultBlockState(), Blocks.AIR.defaultBlockState(), height);
        }

        Stand(Block feet) {
            this(Blocks.STONE.defaultBlockState(), feet.defaultBlockState(), 0.0);
        }
    }

    private static Map<String, Stand> stands() {
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        Map<String, Stand> stands = new LinkedHashMap<>();
        stands.put("stone", new Stand(Blocks.STONE, 0.0));
        stands.put("jumping on stone", new Stand(Blocks.STONE, 1.2));
        stands.put("short grass", new Stand(Blocks.GRASS));
        stands.put("one snow layer", new Stand(Blocks.SNOW));
        stands.put("torch", new Stand(Blocks.TORCH));
        stands.put("carpet", new Stand(stone, Blocks.RED_CARPET.defaultBlockState(), 0.0625));
        stands.put("bed", new Stand(stone, Blocks.RED_BED.defaultBlockState(), 0.5625));
        stands.put("dirt path", new Stand(Blocks.DIRT_PATH, -0.0625));
        stands.put("farmland", new Stand(Blocks.FARMLAND, -0.0625));
        stands.put("soul sand", new Stand(Blocks.SOUL_SAND, -0.125));
        stands.put("slab", new Stand(Blocks.OAK_SLAB, -0.5));
        stands.put("stairs", new Stand(Blocks.OAK_STAIRS, 0.0));
        stands.put("fence", new Stand(Blocks.OAK_FENCE, 0.5));
        stands.put("glass", new Stand(Blocks.GLASS, 0.0));
        stands.put("leaves", new Stand(Blocks.OAK_LEAVES.defaultBlockState()
                .setValue(LeavesBlock.PERSISTENT, true), air, 0.0));
        stands.put("floating in water", new Stand(Blocks.WATER, -0.6));
        stands.put("ladder", new Stand(air, Blocks.LADDER.defaultBlockState()
                .setValue(LadderBlock.FACING, Direction.WEST), 0.0));
        return stands;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void everyKindOfGroundBringsThePlayerBackToTheSameSpot(GameTestHelper helper) {
        for (Map.Entry<String, Stand> entry : stands().entrySet()) {
            Stand stand = entry.getValue();
            try (Ground ground = new Ground(helper)) {
                ground.set(ground.feet.below(), stand.ground());
                ground.set(ground.feet, stand.feet());
                GameTestValues.assertValueEqual(helper, ground.find(stand.height()), ground.at(stand.height()),
                        "landing on " + entry.getKey());
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aLostOrBlockedSpotMovesThePlayerAFewBlocksNotIntoTheCave(GameTestHelper helper) {
        BlockState air = Blocks.AIR.defaultBlockState();
        try (Ground ground = new Ground(helper)) {
            for (BlockPos pos : BlockPos.betweenClosed(ground.feet.offset(-1, -1, -1), ground.feet.offset(1, -1, 1))) {
                ground.set(pos, air);
            }
            assertOnThePlatform(helper, ground, "the ground was dug away");
        }
        try (Ground ground = new Ground(helper)) {
            for (BlockPos pos : BlockPos.betweenClosed(ground.feet.offset(-1, 0, -1), ground.feet.offset(1, 3, 1))) {
                ground.set(pos, Blocks.STONE.defaultBlockState());
            }
            assertOnThePlatform(helper, ground, "a wall was built there");
        }
        for (Block hazard : new Block[] {Blocks.LAVA, Blocks.FIRE, Blocks.SWEET_BERRY_BUSH, Blocks.POWDER_SNOW}) {
            try (Ground ground = new Ground(helper)) {
                ground.set(ground.feet, hazard.defaultBlockState());
                assertOnThePlatform(helper, ground, hazard.getDescriptionId() + " is there now");
            }
        }
        helper.succeed();
    }

    /** Nobody is near a player's spot while they are in the mine, so its chunk is usually not loaded. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 2400)
    public static void aFilledSpotInAnUnloadedChunkIsNoticed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos feet = new BlockPos(helper.absolutePos(BlockPos.ZERO).getX() + 4000 & ~15, 200,
                helper.absolutePos(BlockPos.ZERO).getZ() + 4000 & ~15);
        Vec3 spot = Vec3.atBottomCenterOf(feet);
        for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-2, -1, -2), feet.offset(2, 3, 2))) {
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(
                level.getChunkSource().getChunkNow(feet.getX() >> 4, feet.getZ() >> 4) == null,
                "the chunk is still loaded")).thenExecute(() -> {
            Vec3 landing = SurfaceLanding.find(level, spot);
            helper.assertTrue(landing != null && level.noCollision(
                            EntityType.PLAYER.getDimensions().makeBoundingBox(landing).deflate(1.0E-4)),
                    "landing inside the stone: " + landing);
        }).thenSucceed();
    }

    private static void assertOnThePlatform(GameTestHelper helper, Ground ground, String reason) {
        Vec3 landing = ground.find(0.0);
        helper.assertTrue(landing != null && landing.y >= ground.feet.getY()
                        && landing.distanceTo(ground.at(0.0)) < 6.0 && !landing.equals(ground.at(0.0)),
                "landing when " + reason + ": " + landing + " instead of near " + ground.at(0.0));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlayerWhoEnteredFromACaveComesBackToThatCave(GameTestHelper helper) {
        try (Ground ground = new Ground(helper)) {
            GameTestValues.assertValueEqual(helper, ground.find(-CAVE_DEPTH), ground.at(-CAVE_DEPTH), "landing in the cave");
            // Their floor is gone and nothing else is near: the top of the ground above, not world spawn.
            ground.floor(ground.feet.below(CAVE_DEPTH + 1), Blocks.AIR);
            assertOnTop(helper, ground);
        }
        helper.succeed();
    }

    private static void assertOnTop(GameTestHelper helper, Ground ground) {
        Vec3 landing = ground.find(-CAVE_DEPTH);
        helper.assertTrue(landing != null && landing.y == ground.feet.getY(),
                "landing after the cave floor is gone: " + landing);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void leavingPutsThePlayerBackOnTheSlabTheyEnteredFrom(GameTestHelper helper) {
        MineManager manager = MineManager.get(helper.getLevel().getServer());
        ServerLevel mine = manager.mineLevel();
        helper.assertTrue(mine != null, "mine dimension not loaded");
        ServerPlayer player = MockServerPlayers.inLevel(helper, helper.getLevel());
        try (Ground ground = new Ground(helper)) {
            ground.set(ground.feet.below(), Blocks.OAK_SLAB.defaultBlockState());
            Vec3 stood = ground.at(-0.5);
            player.teleportTo(mine, HubLayout.INTERIOR_HALF - 1.5, HubLayout.FEET_Y, 0.5, 0.0F, 0.0F);
            manager.data().setReturnPoint(player.getUUID(), new MineRunData.ReturnPoint(
                    Level.OVERWORLD, stood.x, stood.y, stood.z, 45.0F, 10.0F));
            GameTestValues.assertValueEqual(helper, manager.leave(player), MineManager.LeaveResult.LEFT, "leaving the mine");
            GameTestValues.assertValueEqual(helper, player.position(), stood, "position after leaving");
            helper.assertTrue(manager.data().returnPoint(player.getUUID()) == null, "return point is still stored");
        } finally {
            manager.data().clearReturnPoint(player.getUUID());
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }
}
