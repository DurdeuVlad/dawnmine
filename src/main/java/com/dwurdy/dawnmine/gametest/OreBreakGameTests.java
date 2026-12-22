package com.dwurdy.dawnmine.gametest;

import com.dwurdy.dawnmine.generation.OreBreakAudit;
import com.dwurdy.dawnmine.generation.OreCatalog;
import com.dwurdy.dawnmine.run.MineManager;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Server-side GameTest coverage for native ore mining and player-break hooks. */
@GameTestHolder("dawnmine")
@PrefixGameTestTemplate(false)
public final class OreBreakGameTests {
    /** The first caves a player sees: this many blocks around the hub, floor to ceiling of the top layer. */
    private static final int WALL_AUDIT_REACH = 112;
    private static final int WALL_AUDIT_MIN_Y = 20;
    private static final int WALL_AUDIT_MAX_Y = 100;
    private static final int MIN_EXPOSED_ORES = 300;
    private static final int MIN_ORE_KINDS = 3;

    private OreBreakGameTests() { }

    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void everyCatalogOreUsesNativePlayerBreakBehavior(GameTestHelper helper) {
        BlockPos position = helper.absolutePos(new BlockPos(1, 2, 1));
        // The pack world spawns mobs that can wander into the fixture volume;
        // the audit precondition requires an empty, entity-free position, so
        // evict non-player entities and guarantee air before running. The
        // audit is synchronous, so nothing can re-enter before it finishes.
        helper.getLevel().getEntitiesOfClass(Entity.class, new AABB(position).inflate(6)).stream()
                .filter(entity -> !(entity instanceof Player))
                .forEach(Entity::discard);
        helper.getLevel().setBlock(position, Blocks.AIR.defaultBlockState(), 3);
        OreBreakAudit.Result result = OreBreakAudit.run(helper.getLevel(), position);
        helper.assertTrue(result.passed(), "ore break audit failed: " + result.failed());
        helper.assertTrue(result.tested() > 0, "ore break audit did not test any block/tool cases");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 6000, batch = "dawnmine_hub_prepared")
    public static void generatedOresArePresentAndExposedOnWalls(GameTestHelper helper) {
        PreparedFixture.awaitPrepared(helper,
                OreBreakGameTests::runGeneratedOresArePresentAndExposedOnWalls);
    }

    private static void runGeneratedOresArePresentAndExposedOnWalls(GameTestHelper helper) {
        // Runtime wall audit on the finished world around the hub: ore is there, in several kinds, and
        // most of it has a face open to the cave, so a player walking by sees it.
        ServerLevel mine = helper.getLevel().getServer().getLevel(MineManager.MINE_DIMENSION);
        helper.assertTrue(mine != null, "mine dimension not loaded");
        int buried = 0;
        int exposed = 0;
        Map<String, Integer> exposedById = new TreeMap<>();
        for (int x = -WALL_AUDIT_REACH; x <= WALL_AUDIT_REACH; x++) {
            for (int z = -WALL_AUDIT_REACH; z <= WALL_AUDIT_REACH; z++) {
                for (int y = WALL_AUDIT_MIN_Y; y <= WALL_AUDIT_MAX_Y; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    ResourceLocation id = BuiltInRegistries.BLOCK.getKey(mine.getBlockState(pos).getBlock());
                    if (!OreCatalog.active().entries().containsKey(id)) continue;
                    if (Arrays.stream(Direction.values()).anyMatch(face -> mine.getBlockState(pos.relative(face)).isAir())) {
                        exposed++;
                        exposedById.merge(id.toString(), 1, Integer::sum);
                    } else {
                        buried++;
                    }
                }
            }
        }
        helper.assertTrue(exposed >= MIN_EXPOSED_ORES, "only " + exposed + " ore blocks in sight around the hub: "
                + exposedById);
        helper.assertTrue(exposed > buried, "only " + exposed + " ore blocks open to air, " + buried + " buried: "
                + exposedById);
        helper.assertTrue(exposedById.size() >= MIN_ORE_KINDS, "too few kinds of ore in sight: " + exposedById);
        helper.succeed();
    }
}
