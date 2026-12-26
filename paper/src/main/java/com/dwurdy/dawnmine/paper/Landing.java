package com.dwurdy.dawnmine.paper;

import java.util.EnumSet;
import java.util.Set;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.util.BoundingBox;

/**
 * Where a player who leaves the mine is put down: exactly where they stood when they entered, whatever the
 * ground is made of. Only when that spot is blocked, dangerous or has lost its ground is another one searched:
 * first a few blocks around it, then the top of the ground there. The same rules as the mod's SurfaceLanding.
 */
final class Landing {
    /** How far a player may drop onto the ground: covers jumping while entering, and costs no health. */
    private static final int MAX_DROP = 3;
    private static final int NEARBY = 4;
    /** Search depth below and above in worlds with a roof, where the top of the ground is the roof. */
    private static final int ROOFED_SEARCH = 32;
    private static final double HALF_WIDTH = 0.3;
    private static final double HEIGHT = 1.8;
    /** Someone who crouched below a slab still fits there. */
    private static final double CROUCHING_HEIGHT = 1.5;
    private static final Set<Material> DANGEROUS = EnumSet.of(Material.LAVA, Material.FIRE, Material.SOUL_FIRE,
            Material.MAGMA_BLOCK, Material.CACTUS, Material.POWDER_SNOW, Material.CAMPFIRE, Material.SOUL_CAMPFIRE,
            Material.SWEET_BERRY_BUSH, Material.WITHER_ROSE, Material.POINTED_DRIPSTONE, Material.LAVA_CAULDRON);

    private Landing() { }

    /** The place to put the player, or null when nobody can stand anywhere near {@code wanted}. */
    static Location find(Location wanted) {
        if (canReturnTo(wanted)) {
            return wanted;
        }
        World world = wanted.getWorld();
        Block origin = wanted.getBlock();
        boolean roofed = world.hasCeiling();
        boolean openSky = !roofed && seesSky(origin);
        Location best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -NEARBY; dx <= NEARBY; dx++) {
            for (int dy = -NEARBY; dy <= NEARBY; dy++) {
                for (int dz = -NEARBY; dz <= NEARBY; dz++) {
                    double distance = dx * dx + dy * dy + dz * dz;
                    Block feet = origin.getRelative(dx, dy, dz);
                    if (distance >= bestDistance || openSky && !seesSky(feet)) {
                        continue;
                    }
                    Location stand = standOn(feet);
                    if (stand != null) {
                        best = stand;
                        bestDistance = distance;
                    }
                }
            }
        }
        if (best == null) {
            best = roofed ? sameColumn(origin) : topOfTheGround(origin);
        }
        if (best != null) {
            best.setRotation(wanted.getYaw(), wanted.getPitch());
        }
        return best;
    }

    private static boolean canReturnTo(Location at) {
        World world = at.getWorld();
        BoundingBox body = body(at, CROUCHING_HEIGHT);
        Block feet = at.getBlock();
        if (world.hasCollisionsIn(body) || !world.getWorldBorder().isInside(at)
                || dangerous(feet) || dangerous(feet.getRelative(0, 1, 0))) {
            return false;
        }
        for (int down = 0; down <= MAX_DROP; down++) {
            Block below = feet.getRelative(0, -down, 0);
            if (dangerous(below)) {
                return false;
            }
            BoundingBox drop = body.clone().union(at.getX(), below.getY() - 0.001, at.getZ());
            if (wet(below) || down == 0 && Tag.CLIMBABLE.isTagged(below.getType()) || world.hasCollisionsIn(drop)) {
                return true;
            }
        }
        return false;
    }

    private static Location sameColumn(Block origin) {
        for (int distance = 1; distance <= ROOFED_SEARCH; distance++) {
            for (int dy : new int[] {distance, -distance}) {
                Location stand = standOn(origin.getRelative(0, dy, 0));
                if (stand != null) {
                    return stand;
                }
            }
        }
        return null;
    }

    private static Location topOfTheGround(Block origin) {
        Location best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -NEARBY; dx <= NEARBY; dx++) {
            for (int dz = -NEARBY; dz <= NEARBY; dz++) {
                double distance = dx * dx + dz * dz;
                if (distance >= bestDistance) {
                    continue;
                }
                Block feet = origin.getWorld().getHighestBlockAt(origin.getX() + dx, origin.getZ() + dz,
                        HeightMap.MOTION_BLOCKING_NO_LEAVES).getRelative(0, 1, 0);
                Location stand = standOn(feet);
                if (stand == null && wet(feet.getRelative(0, -1, 0))) {
                    Location swim = feet.getLocation().add(0.5, 0, 0.5);
                    stand = canReturnTo(swim) ? swim : null;
                }
                if (stand != null) {
                    best = stand;
                    bestDistance = distance;
                }
            }
        }
        return best;
    }

    /** The middle of a block at the height of its floor, when a whole player fits there on dry, safe ground. */
    static Location standOn(Block feet) {
        World world = feet.getWorld();
        Block ground = feet.getRelative(0, -1, 0);
        if (ground.getY() < world.getMinHeight() || feet.getY() + 1 >= world.getMaxHeight()
                || feet.isLiquid() || wet(feet) || wet(feet.getRelative(0, 1, 0))
                || dangerous(ground) || dangerous(feet) || dangerous(feet.getRelative(0, 1, 0))) {
            return null;
        }
        double floor = top(feet);
        if (floor == 0) {
            floor = top(ground) - 1;
            if (floor < 0) {
                return null;
            }
        } else if (floor >= 1) {
            return null;
        }
        Location at = feet.getLocation().add(0.5, floor, 0.5);
        return world.hasCollisionsIn(body(at, HEIGHT)) || !world.getWorldBorder().isInside(at) ? null : at;
    }

    private static double top(Block block) {
        return block.getCollisionShape().getBoundingBoxes().stream().mapToDouble(BoundingBox::getMaxY).max().orElse(0);
    }

    private static BoundingBox body(Location at, double height) {
        return new BoundingBox(at.getX() - HALF_WIDTH, at.getY(), at.getZ() - HALF_WIDTH,
                at.getX() + HALF_WIDTH, at.getY() + height, at.getZ() + HALF_WIDTH).expand(-1.0E-4);
    }

    private static boolean seesSky(Block block) {
        return block.getWorld().getHighestBlockYAt(block.getX(), block.getZ(), HeightMap.MOTION_BLOCKING_NO_LEAVES)
                <= block.getY();
    }

    private static boolean wet(Block block) {
        return switch (block.getType()) {
            case WATER, BUBBLE_COLUMN, KELP, KELP_PLANT, SEAGRASS, TALL_SEAGRASS -> true;
            default -> block.getBlockData() instanceof Waterlogged data && data.isWaterlogged();
        };
    }

    private static boolean dangerous(Block block) {
        return DANGEROUS.contains(block.getType());
    }
}
