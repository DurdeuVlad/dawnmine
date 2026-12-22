package com.dwurdy.dawnmine.cave;

/**
 * Where the run's boss waits: the widest level cavern of the deepest layer, a pure function of the
 * cave stack. It keeps away from the hub column and from checkpoint pads, whose safe zones remove
 * hostile mobs. {@code x, y, z} is the standing cell in the middle.
 */
public record ForemanLair(int x, int y, int z) {
    /** Half width of the floor the fight needs. */
    public static final int RADIUS = 12;
    /** The boss is taller than two blocks and slams from above. */
    public static final int HEADROOM = 5;
    public static final int HUB_CLEARANCE = 200;
    public static final int CHECKPOINT_CLEARANCE = 40;
    private static final int STEP = 8;
    /** Share of the sampled floor that must be open and level, in percent. */
    private static final int MIN_OPEN_PERCENT = 45;

    /** The best cavern, or null when this layer has none wide enough. */
    public static ForemanLair plan(CaveStack stack, CheckpointSites checkpoints) {
        int layer = stack.layers() - 1;
        CaveSheet sheet = stack.sheet(layer);
        ForemanLair best = null;
        int bestScore = 0;
        for (int z = sheet.minZ() + RADIUS; z <= sheet.maxZ() - RADIUS; z += STEP) {
            for (int x = sheet.minX() + RADIUS; x <= sheet.maxX() - RADIUS; x += STEP) {
                if (Math.abs(x) + Math.abs(z) < HUB_CLEARANCE || !sheet.isOpen(x, z)
                        || sheet.heightAt(x, z) < HEADROOM || Rock.protectedColumn(x, z)
                        || checkpoints.near(layer, x, z, CHECKPOINT_CLEARANCE)) {
                    continue;
                }
                int score = openness(sheet, x, z);
                if (score > bestScore) {
                    bestScore = score;
                    best = new ForemanLair(x, sheet.floorAt(x, z) + 1, z);
                }
            }
        }
        return bestScore >= MIN_OPEN_PERCENT ? best : null;
    }

    /** Percent of the sampled columns around a point that are open, roomy and near its floor level. */
    static int openness(CaveSheet sheet, int x, int z) {
        int floor = sheet.floorAt(x, z);
        int open = 0;
        int all = 0;
        for (int dz = -RADIUS; dz <= RADIUS; dz += 2) {
            for (int dx = -RADIUS; dx <= RADIUS; dx += 2) {
                all++;
                if (sheet.isOpen(x + dx, z + dz) && sheet.heightAt(x + dx, z + dz) >= CaveSheet.MIN_HEIGHT
                        && Math.abs(sheet.floorAt(x + dx, z + dz) - floor) <= 3) {
                    open++;
                }
            }
        }
        return 100 * open / all;
    }
}
