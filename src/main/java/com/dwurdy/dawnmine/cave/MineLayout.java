package com.dwurdy.dawnmine.cave;

/**
 * What a server owner may change about the shape of the mine. A run keeps the layout it was planned
 * with (it is saved with the run), so a changed setting only shows in the next run.
 *
 * <p>{@link #DEFAULT} plans exactly the mine that was fixed in the code before 1.1.0.
 *
 * @param staircases      staircases down from every layer, spread evenly around the hub
 * @param cavePercent     how much of the rock is open cavern, 100 = normal; tunnels stay as they are
 * @param landmarkPercent side chambers (geodes, ruins, camps), 100 = normal
 * @param cratePercent    loot crates, 100 = normal
 * @param patrolPercent   places where mobs wait, 100 = normal
 * @param lampTrails      lamps from the hub to every staircase of the first layer
 */
public record MineLayout(int staircases, int cavePercent, int landmarkPercent, int cratePercent,
                         int patrolPercent, boolean lampTrails) {
    public static final int STAIRCASES_MIN = 2;
    public static final int STAIRCASES_MAX = 12;
    public static final int CAVE_PERCENT_MIN = 50;
    public static final int CAVE_PERCENT_MAX = 150;
    /** Sites are drawn once per grid cell, so more than this would not add any. */
    public static final int LANDMARK_PERCENT_MAX = 110;
    public static final int CRATE_PERCENT_MAX = 140;
    public static final int PATROL_PERCENT_MAX = 130;

    public static final MineLayout DEFAULT = new MineLayout(CaveStack.DESCENTS_PER_PAIR, 100, 100, 100, 100, true);

    /** Every value is brought into its range, so that a broken save or config never stops a mine. */
    public MineLayout {
        staircases = clamp(staircases, STAIRCASES_MIN, STAIRCASES_MAX);
        cavePercent = clamp(cavePercent, CAVE_PERCENT_MIN, CAVE_PERCENT_MAX);
        landmarkPercent = clamp(landmarkPercent, 0, LANDMARK_PERCENT_MAX);
        cratePercent = clamp(cratePercent, 0, CRATE_PERCENT_MAX);
        patrolPercent = clamp(patrolPercent, 0, PATROL_PERCENT_MAX);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** The chance of a grid cell after this layout's share of the normal amount. */
    static double scaled(double chance, int percent) {
        return percent == 100 ? chance : chance * percent / 100.0;
    }

    /** One line that {@link #parse} reads back; also the layout's identity. */
    public String save() {
        return staircases + "," + cavePercent + "," + landmarkPercent + "," + cratePercent + ","
                + patrolPercent + "," + (lampTrails ? 1 : 0);
    }

    /** The layout of a saved run; a run from before layouts were saved has the default one. */
    public static MineLayout parse(String saved) {
        String[] parts = saved == null ? new String[0] : saved.split(",");
        if (parts.length != 6) {
            return DEFAULT;
        }
        try {
            return new MineLayout(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]),
                    Integer.parseInt(parts[3]), Integer.parseInt(parts[4]), parts[5].equals("1"));
        } catch (NumberFormatException e) {
            return DEFAULT;
        }
    }
}
