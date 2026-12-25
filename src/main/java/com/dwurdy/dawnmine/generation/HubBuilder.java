package com.dwurdy.dawnmine.generation;

import com.dwurdy.dawnmine.generation.SegmentGeometry.BlockKind;
import com.dwurdy.dawnmine.generation.SegmentGeometry.BlockOperation;
import com.dwurdy.dawnmine.generation.SegmentGeometry.SegmentPlan;
import com.dwurdy.dawnmine.topology.HubLayout;
import com.dwurdy.dawnmine.topology.TopoBounds;
import com.dwurdy.dawnmine.topology.TopoPos;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The generated expedition hub, dressed as a timbered mining camp inside a
 * carved cavern (docs/concept-art/public-mines/surface-entrance-hub.png).
 *
 * <p>Layout (north is -z, the player arrives on the pad facing east):
 * <ul>
 *   <li>East: the Mine Gate, a heavy timber portal over the real gateway,
 *       with a rail line leading into it and a rising-sun crest above it -
 *       the one landmark the arrival view is built around.</li>
 *   <li>North: the Surface Lift, a timber headframe and iron cage around the
 *       return lodestone, its hoist chains vanishing into a shaft in the roof.</li>
 *   <li>West: the Foreman's Dispatch booth, a roofed counter around the
 *       Dispatch barrel with a locker wall behind it.</li>
 *   <li>Centre/south: the arrival plaza (the 5x5 pad ringed by lantern posts),
 *       a paved junction with a signpost, and a collapsed old drift.</li>
 *   <li>Around the walls: rock walls with spruce support frames on stone
 *       footings, a ring beam, roof trusses and hanging lanterns.</li>
 * </ul>
 *
 * <p>Pure and deterministic: the same output for every run, so restart replay
 * and the cursor-sliced placement stay idempotent. Positions the rest of the
 * mod depends on are fixed by {@link HubLayout}: the return lodestone, the
 * Dispatch barrel, the 5x5 arrival pad and its clear headroom, and the east
 * gateway opening. Decoration is kept off the walking lanes between them.
 * Only non-container decorative blocks are used, so the hub offers no shared
 * storage besides the two consoles.
 */
public final class HubBuilder {
    private HubBuilder() { }

    /** A sign the generator writes text onto once the hub segment completes. */
    public record HubSign(TopoPos pos, List<String> lines) { }

    private static final int HI = HubLayout.OUTER_HALF;      // 22, the shell
    private static final int II = HubLayout.INTERIOR_HALF;   // 21
    private static final int FY = HubLayout.FLOOR_Y;         // 41
    private static final int CEIL = HubLayout.ROOF_TOP_Y - 1; // 58, roof cap
    /** Height of the ring beam and the roof trusses. */
    private static final int BEAM_Y = 50;
    /** Roof trusses run east-west at these z lines. */
    private static final int[] TRUSS_Z = {-9, 9};

    // Lift (north) footprint around the return lodestone at (0, 42, -14).
    private static final int LIFT_Z0 = -17;
    private static final int LIFT_Z1 = -11;
    private static final int LIFT_TOP = 53;
    // Dispatch booth (west) around the barrel at (-12, 42, 0).
    private static final int BOOTH_X0 = -19;
    private static final int BOOTH_X1 = -12;
    private static final int BOOTH_HALF = 4;
    // Depth board (north side of the rail line).
    private static final int BOARD_Z = -5;
    private static final int BOARD_X0 = 11;
    private static final int BOARD_X1 = 17;
    // Rising-sun crest on the east wall, centred above the gateway.
    private static final int CREST_HORIZON_Y = 47;

    private static final String SPRUCE_LOG = "minecraft:spruce_log";
    private static final String BEAM = "minecraft:stripped_spruce_log";
    private static final String FOOTING = "minecraft:stone_bricks";
    private static final String HANGING_LANTERN = "minecraft:lantern[hanging=true]";
    private static final String LANTERN = "minecraft:lantern[hanging=false]";

    public static final TopoPos LIFT_SIGN = new TopoPos(0, 46, LIFT_Z1);
    public static final TopoPos DISPATCH_SIGN = new TopoPos(BOOTH_X1, 47, 0);
    public static final TopoPos GATE_SIGN = new TopoPos(19, 47, 0);
    public static final TopoPos DRIFT_SIGN = new TopoPos(0, 45, II);
    public static final TopoPos POST_SIGN_SOUTH = new TopoPos(6, 44, 4);
    public static final TopoPos POST_SIGN_WEST = new TopoPos(5, 44, 3);
    public static final TopoPos BOARD_TITLE_SIGN = new TopoPos(14, 49, BOARD_Z + 1);

    /** Sign text, applied by the generator after the hub segment completes.
     * Hanging signs get the same text on both faces and fit about 10
     * characters a line; wall signs fit about 15. */
    public static final List<HubSign> SIGNS = List.of(
            new HubSign(LIFT_SIGN, List.of("SURFACE", "LIFT", "Click the", "lodestone")),
            new HubSign(DISPATCH_SIGN, List.of("FOREMAN'S", "DISPATCH", "Private", "storage")),
            new HubSign(GATE_SIGN, List.of("THE DAWNMINE", "", "Upper Galleries", "lie ahead")),
            new HubSign(DRIFT_SIGN, List.of("OLD SOUTH", "DRIFT", "Collapsed", "Keep out")),
            new HubSign(POST_SIGN_SOUTH, List.of("\u2192 To the Mine", "\u2191 Surface Lift", "\u2190 Dispatch", "")),
            new HubSign(POST_SIGN_WEST, List.of("\u2191 To the Mine", "\u2190 Surface Lift", "\u2193 Dispatch", "")),
            new HubSign(BOARD_TITLE_SIGN, List.of("DEPTH BOARD", "", "Deeper: richer", "and deadlier")),
            new HubSign(new TopoPos(14, 48, BOARD_Z + 1), List.of("", "Layer 1", "Upper Galleries", "")),
            new HubSign(new TopoPos(14, 47, BOARD_Z + 1), List.of("", "Layer 2", "Middle Descent", "")),
            new HubSign(new TopoPos(14, 46, BOARD_Z + 1), List.of("", "Layer 3", "Chaos Depths", "")),
            new HubSign(new TopoPos(14, 45, BOARD_Z + 1), List.of("", "Layer 4", "Nether Layer", "")));

    public static SegmentPlan build(TopoBounds bounds) {
        Builder b = new Builder(bounds);
        shell(b);
        floor(b);
        wallFrames(b);
        trusses(b);
        chandelier(b);
        surfaceLift(b);
        dispatchBooth(b);
        mineGate(b);
        crest(b);
        depthBoard(b);
        arrivalPlaza(b);
        signpost(b);
        oldDrift(b);
        cornerProps(b);
        return b.plan();
    }

    // ------------------------------------------------------------------
    // Shell: rock walls, a rock vault and ceiling, the open interior.

    private static void shell(Builder b) {
        for (int x = -II; x <= II; x++) {
            for (int z = -II; z <= II; z++) {
                for (int y = FY + 1; y <= CEIL - 1; y++) {
                    b.open(x, y, z);
                }
            }
        }
        for (int x = -HI; x <= HI; x++) {
            for (int z = -HI; z <= HI; z++) {
                b.set(x, CEIL, z, rock(x, CEIL, z));
                if (Math.abs(x) == HI || Math.abs(z) == HI) {
                    b.set(x, CEIL + 1, z, rock(x, CEIL + 1, z));
                }
            }
        }
        for (int y = FY + 1; y <= CEIL - 1; y++) {
            for (int v = -HI; v <= HI; v++) {
                for (int[] w : new int[][] {{HI, v}, {-HI, v}, {v, HI}, {v, -HI}}) {
                    if (isGatewayOpening(w[0], y, w[1])) {
                        continue;
                    }
                    b.set(w[0], y, w[1], rock(w[0], y, w[1]));
                }
            }
        }
        // Vault: the upper walls lean inward so the roof reads as a carved
        // cavern rather than a flat box lid.
        for (int v = -II; v <= II; v++) {
            for (int[] w : new int[][] {{II, v}, {-II, v}, {v, II}, {v, -II}}) {
                for (int y = 55; y <= CEIL - 1; y++) {
                    b.set(w[0], y, w[1], rock(w[0], y, w[1]));
                }
            }
        }
        for (int v = -II + 1; v <= II - 1; v++) {
            for (int[] w : new int[][] {{II - 1, v}, {-II + 1, v}, {v, II - 1}, {v, -II + 1}}) {
                b.set(w[0], CEIL - 1, w[1], rock(w[0], CEIL - 1, w[1]));
            }
        }
        // Uneven ceiling: rock bumps and a few short stalactites, kept clear
        // of the lift shaft and the central chandelier.
        for (int x = -II + 2; x <= II - 2; x++) {
            for (int z = -II + 2; z <= II - 2; z++) {
                if (inLiftShaft(x, z) || (Math.abs(x) <= 2 && Math.abs(z) <= 2)) {
                    continue;
                }
                int h = hash(x, 0, z, 7) % 100;
                if (h < 30) {
                    b.set(x, CEIL - 1, z, rock(x, CEIL - 1, z));
                    if (h < 4) {
                        b.set(x, CEIL - 2, z, "minecraft:pointed_dripstone[vertical_direction=down,thickness=tip]");
                    } else if (h < 6) {
                        b.set(x, CEIL - 2, z, "minecraft:pointed_dripstone[vertical_direction=down,thickness=frustum]");
                        b.set(x, CEIL - 3, z, "minecraft:pointed_dripstone[vertical_direction=down,thickness=tip]");
                    }
                }
            }
        }
        // The lift shaft climbs out through the roof.
        for (int x = -2; x <= 2; x++) {
            for (int z = LIFT_Z0 + 1; z <= LIFT_Z1 - 1; z++) {
                b.open(x, CEIL - 1, z);
            }
        }
    }

    private static boolean inLiftShaft(int x, int z) {
        return Math.abs(x) <= 3 && z >= LIFT_Z0 && z <= LIFT_Z1;
    }

    /** The real east gateway through the shell: 5 wide, 4 high. */
    private static boolean isGatewayOpening(int x, int y, int z) {
        return x == HI && Math.abs(z) <= 2 && y >= FY + 1 && y <= FY + 4;
    }

    // ------------------------------------------------------------------
    // Floor: cave floor, paved lanes between the destinations, rail bed.

    private static void floor(Builder b) {
        for (int x = -HI; x <= HI; x++) {
            for (int z = -HI; z <= HI; z++) {
                String block;
                if (Math.abs(x) == HI || Math.abs(z) == HI) {
                    block = rock(x, FY, z);
                } else if (onJunction(x, z)) {
                    block = junctionBlock(x, z);
                } else if (onPath(x, z)) {
                    block = pathBlock(x, z);
                } else {
                    block = caveFloor(x, z);
                }
                b.set(x, FY, z, block);
            }
        }
        // Rail bed: spruce sleepers under the line into the gate.
        for (int x = 5; x <= II; x++) {
            b.set(x, FY, 0, Math.floorMod(x, 2) == 0 ? "minecraft:stripped_spruce_log[axis=z]" : "minecraft:andesite");
            b.set(x, FY + 1, 0, "minecraft:rail[shape=east_west]");
        }
        // Gateway threshold (hub-owned cells of the tunnel mouth).
        for (int x = HI; x <= HubLayout.RESERVE_HALF; x++) {
            for (int z = -2; z <= 2; z++) {
                b.set(x, FY, z, pathBlock(x, z));
            }
        }
    }

    private static boolean onJunction(int x, int z) {
        return x * x + z * z <= 20;
    }

    private static boolean onPath(int x, int z) {
        boolean north = Math.abs(x) <= 2 && z >= LIFT_Z1 + 1 && z <= 0;
        boolean west = x >= BOOTH_X1 + 1 && x <= 0 && Math.abs(z) <= 2;
        boolean east = x >= 0 && x <= II && Math.abs(z) <= 2;
        boolean south = Math.abs(x) <= 2 && z >= 0 && z <= II;
        boolean plaza = Math.abs(x) <= 4 && z >= 4 && z <= 12;
        return north || west || east || south || plaza;
    }

    private static String junctionBlock(int x, int z) {
        if (x == 0 && z == 0) {
            return "minecraft:chiseled_deepslate";
        }
        if (x == 0 || z == 0) {
            return "minecraft:polished_deepslate";
        }
        return "minecraft:polished_andesite";
    }

    private static String pathBlock(int x, int z) {
        int h = hash(x, 1, z, 11) % 100;
        if (h < 34) return "minecraft:cobblestone";
        if (h < 62) return "minecraft:stone_bricks";
        if (h < 74) return "minecraft:andesite";
        if (h < 86) return "minecraft:cracked_stone_bricks";
        return "minecraft:mossy_cobblestone";
    }

    private static String caveFloor(int x, int z) {
        int h = hash(x, 2, z, 13) % 100;
        if (h < 34) return "minecraft:stone";
        if (h < 56) return "minecraft:andesite";
        if (h < 72) return "minecraft:tuff";
        if (h < 88) return "minecraft:cobblestone";
        if (h < 94) return "minecraft:cobbled_deepslate";
        return "minecraft:mossy_cobblestone";
    }

    /** Carved-rock texture: mostly stone with andesite, cobble and tuff. */
    private static String rock(int x, int y, int z) {
        int h = hash(x, y, z, 3) % 100;
        if (h < 42) return "minecraft:stone";
        if (h < 60) return "minecraft:andesite";
        if (h < 72) return "minecraft:cobblestone";
        if (h < 82) return "minecraft:tuff";
        if (h < 90) return "minecraft:cobbled_deepslate";
        return "minecraft:mossy_cobblestone";
    }

    // ------------------------------------------------------------------
    // Timber: wall support frames, a ring beam, roof trusses.

    private static void wallFrames(Builder b) {
        int[] stations = {-18, -12, -6, 6, 12, 18};
        for (int v : stations) {
            framePost(b, v, -II, true);           // north wall
            framePost(b, v, II, true);            // south wall
            framePost(b, -II, v, false);          // west wall
            if (Math.abs(v) > 9) {
                framePost(b, II, v, false);       // east wall, clear of the crest
            }
        }
        for (int[] c : new int[][] {{-II, -II}, {II, -II}, {-II, II}, {II, II}}) {
            b.set(c[0], FY + 1, c[1], FOOTING);
            for (int y = FY + 2; y < BEAM_Y; y++) {
                b.set(c[0], y, c[1], SPRUCE_LOG);
            }
        }
        // Ring beam along all four walls (broken above the gate for the crest).
        for (int v = -II; v <= II; v++) {
            b.set(v, BEAM_Y, -II, BEAM + "[axis=x]");
            b.set(v, BEAM_Y, II, BEAM + "[axis=x]");
            b.set(-II, BEAM_Y, v, BEAM + "[axis=z]");
            if (Math.abs(v) > 9) {
                b.set(II, BEAM_Y, v, BEAM + "[axis=z]");
            }
        }
        // Lanterns hanging from the ring beam between the frames.
        // Directly under the beam, so each lantern has a block to hang from.
        for (int v : new int[] {-15, -9, -3, 3, 9, 15}) {
            b.set(v, BEAM_Y - 1, -II, HANGING_LANTERN);
            b.set(v, BEAM_Y - 1, II, HANGING_LANTERN);
            if (Math.abs(v) > 6) {
                b.set(-II, BEAM_Y - 1, v, HANGING_LANTERN);
            }
            if (Math.abs(v) > 9) {
                b.set(II, BEAM_Y - 1, v, HANGING_LANTERN);
            }
        }
    }

    /** One support frame against a wall: stone footing, spruce post, and
     * knee braces under the ring beam. {@code alongX}: the wall runs along x. */
    private static void framePost(Builder b, int x, int z, boolean alongX) {
        b.set(x, FY + 1, z, FOOTING);
        for (int y = FY + 2; y < BEAM_Y; y++) {
            b.set(x, y, z, SPRUCE_LOG);
        }
        // A torch on the room-facing side of every post, at head height.
        if (alongX) {
            int side = z < 0 ? 1 : -1;
            b.set(x, FY + 4, z + side, "minecraft:wall_torch[facing=" + (side > 0 ? "south" : "north") + "]");
        } else {
            int side = x < 0 ? 1 : -1;
            b.set(x + side, FY + 4, z, "minecraft:wall_torch[facing=" + (side > 0 ? "east" : "west") + "]");
        }
        if (alongX) {
            b.set(x + 1, BEAM_Y - 1, z, "minecraft:spruce_stairs[facing=west,half=top]");
            b.set(x - 1, BEAM_Y - 1, z, "minecraft:spruce_stairs[facing=east,half=top]");
        } else {
            b.set(x, BEAM_Y - 1, z + 1, "minecraft:spruce_stairs[facing=north,half=top]");
            b.set(x, BEAM_Y - 1, z - 1, "minecraft:spruce_stairs[facing=south,half=top]");
        }
    }

    private static void trusses(Builder b) {
        for (int tz : TRUSS_Z) {
            for (int x = -II + 1; x <= II - 1; x++) {
                b.set(x, BEAM_Y, tz, BEAM + "[axis=x]");
            }
            // Suspended from the roof at three points.
            for (int x : new int[] {-10, 0, 10}) {
                for (int y = BEAM_Y + 1; y <= CEIL - 1; y++) {
                    b.set(x, y, tz, "minecraft:chain[axis=y]");
                }
            }
            for (int x : new int[] {-15, -5, 5, 15}) {
                b.set(x, BEAM_Y - 1, tz, "minecraft:chain[axis=y]");
                b.set(x, BEAM_Y - 2, tz, HANGING_LANTERN);
            }
            for (int x : new int[] {-10, 0, 10}) {
                b.set(x, BEAM_Y - 1, tz, HANGING_LANTERN);
            }
        }
        // Invisible fill light at mid height so the far corners are not
        // pitch black between the lanterns (vanilla light blocks: no model,
        // no collision, only visible to someone holding a light item).
        for (int x : new int[] {-14, 0, 14}) {
            for (int z : new int[] {-15, 0, 15}) {
                if (x == 0 && z != 15) {
                    continue; // the chandelier and the lift light these
                }
                b.set(x, FY + 6, z, "minecraft:light[level=11]");
            }
        }
    }

    /** A timber cross of lanterns over the central junction. */
    private static void chandelier(Builder b) {
        for (int y = BEAM_Y + 1; y <= CEIL - 1; y++) {
            b.set(0, y, 0, "minecraft:chain[axis=y]");
        }
        for (int d = -2; d <= 2; d++) {
            b.set(d, BEAM_Y, 0, BEAM + "[axis=x]");
            b.set(0, BEAM_Y, d, BEAM + "[axis=z]");
        }
        b.set(0, BEAM_Y, 0, "minecraft:stripped_spruce_wood");
        for (int[] p : new int[][] {{2, 0}, {-2, 0}, {0, 2}, {0, -2}}) {
            b.set(p[0], BEAM_Y - 1, p[1], "minecraft:chain[axis=y]");
            b.set(p[0], BEAM_Y - 2, p[1], HANGING_LANTERN);
        }
        b.set(0, BEAM_Y - 1, 0, HANGING_LANTERN);
    }

    // ------------------------------------------------------------------
    // North: the Surface Lift around the return lodestone.

    private static void surfaceLift(Builder b) {
        TopoPos console = HubLayout.TELEPORTER_CONSOLE; // (0, 42, -14)
        int x0 = -3;
        int x1 = 3;
        for (int x = x0 + 1; x <= x1 - 1; x++) {
            for (int z = LIFT_Z0 + 1; z <= LIFT_Z1 - 1; z++) {
                b.set(x, FY, z, "minecraft:spruce_planks");
            }
        }
        b.set(console.x(), FY, console.z(), "minecraft:polished_andesite");
        for (int[] p : new int[][] {{x0, LIFT_Z0}, {x1, LIFT_Z0}, {x0, LIFT_Z1}, {x1, LIFT_Z1}}) {
            b.set(p[0], FY + 1, p[1], FOOTING);
            for (int y = FY + 2; y <= LIFT_TOP; y++) {
                b.set(p[0], y, p[1], SPRUCE_LOG);
            }
        }
        for (int y : new int[] {47, LIFT_TOP}) {
            for (int x = x0; x <= x1; x++) {
                b.set(x, y, LIFT_Z0, BEAM + "[axis=x]");
                b.set(x, y, LIFT_Z1, BEAM + "[axis=x]");
            }
            for (int z = LIFT_Z0 + 1; z <= LIFT_Z1 - 1; z++) {
                b.set(x0, y, z, BEAM + "[axis=z]");
                b.set(x1, y, z, BEAM + "[axis=z]");
            }
        }
        // Iron cage on three sides; the south side is the open doorway.
        for (int y = FY + 1; y <= 46; y++) {
            for (int z = LIFT_Z0 + 1; z <= LIFT_Z1 - 1; z++) {
                b.set(x0, y, z, "minecraft:iron_bars[north=true,south=true]");
                b.set(x1, y, z, "minecraft:iron_bars[north=true,south=true]");
            }
            for (int x = x0 + 1; x <= x1 - 1; x++) {
                b.set(x, y, LIFT_Z0, "minecraft:iron_bars[east=true,west=true]");
            }
        }
        // Cage roof, and the hoist chains running up into the shaft.
        for (int x = x0 + 1; x <= x1 - 1; x++) {
            for (int z = LIFT_Z0 + 1; z <= LIFT_Z1 - 1; z++) {
                b.set(x, 47, z, "minecraft:spruce_slab[type=bottom]");
            }
        }
        for (int x : new int[] {-1, 1}) {
            for (int y = 48; y <= CEIL - 1; y++) {
                b.set(x, y, console.z(), "minecraft:chain[axis=y]");
            }
        }
        // Headframe cross braces between the two beam levels, outer faces.
        for (int y = 48; y <= LIFT_TOP - 1; y++) {
            b.set(x0, y, LIFT_Z0 + 3, "minecraft:spruce_fence");
            b.set(x1, y, LIFT_Z0 + 3, "minecraft:spruce_fence");
        }
        b.set(0, 46, LIFT_Z0 + 1, HANGING_LANTERN);
        b.set(-2, 46, LIFT_Z1, HANGING_LANTERN);
        b.set(2, 46, LIFT_Z1, HANGING_LANTERN);
        b.set(x0, LIFT_TOP + 1, LIFT_Z1, LANTERN);
        b.set(x1, LIFT_TOP + 1, LIFT_Z1, LANTERN);
        b.set(LIFT_SIGN.x(), LIFT_SIGN.y(), LIFT_SIGN.z(),
                "minecraft:spruce_hanging_sign[rotation=0,attached=false]");
        b.set(console.x(), console.y(), console.z(), "minecraft:lodestone");
    }

    // ------------------------------------------------------------------
    // West: the Foreman's Dispatch booth around the Dispatch barrel.

    private static void dispatchBooth(Builder b) {
        TopoPos barrel = HubLayout.DISPATCH_CONSOLE; // (-12, 42, 0)
        for (int x = BOOTH_X0 + 1; x <= BOOTH_X1; x++) {
            for (int z = -BOOTH_HALF + 1; z <= BOOTH_HALF - 1; z++) {
                b.set(x, FY, z, "minecraft:spruce_planks");
            }
        }
        for (int[] p : new int[][] {{BOOTH_X0, -BOOTH_HALF}, {BOOTH_X0, BOOTH_HALF},
                {BOOTH_X1, -BOOTH_HALF}, {BOOTH_X1, BOOTH_HALF}}) {
            b.set(p[0], FY + 1, p[1], FOOTING);
            for (int y = FY + 2; y <= 47; y++) {
                b.set(p[0], y, p[1], SPRUCE_LOG);
            }
        }
        for (int z = -BOOTH_HALF; z <= BOOTH_HALF; z++) {
            b.set(BOOTH_X1, 48, z, BEAM + "[axis=z]");
            b.set(BOOTH_X0, 48, z, BEAM + "[axis=z]");
        }
        for (int x = BOOTH_X0 + 1; x <= BOOTH_X1 - 1; x++) {
            b.set(x, 48, -BOOTH_HALF, BEAM + "[axis=x]");
            b.set(x, 48, BOOTH_HALF, BEAM + "[axis=x]");
        }
        // Counter along the front, with the barrel in the middle.
        for (int z = -BOOTH_HALF + 1; z <= BOOTH_HALF - 1; z++) {
            if (z != 0) {
                b.set(BOOTH_X1, FY + 1, z, "minecraft:stripped_spruce_log[axis=z]");
            }
        }
        b.set(BOOTH_X1, FY + 2, -3, LANTERN);
        b.set(BOOTH_X1, FY + 2, 3, LANTERN);
        // Back wall with a grid of iron locker doors.
        for (int z = -BOOTH_HALF + 1; z <= BOOTH_HALF - 1; z++) {
            for (int y = FY + 1; y <= 47; y++) {
                b.set(BOOTH_X0, y, z, "minecraft:spruce_planks");
            }
            for (int y = FY + 2; y <= FY + 4; y++) {
                b.set(BOOTH_X0 + 1, y, z, "minecraft:iron_trapdoor[facing=east,half=bottom,open=true]");
            }
            b.set(BOOTH_X0 + 1, FY + 1, z, "minecraft:spruce_slab[type=bottom]");
        }
        // Low side rails so the booth reads as a room.
        for (int x = BOOTH_X0 + 1; x <= BOOTH_X1 - 1; x++) {
            b.set(x, FY + 1, -BOOTH_HALF, "minecraft:spruce_fence[east=true,west=true]");
            b.set(x, FY + 1, BOOTH_HALF, "minecraft:spruce_fence[east=true,west=true]");
        }
        b.set(BOOTH_X0 + 2, FY + 1, -BOOTH_HALF + 1, "minecraft:bookshelf");
        b.set(BOOTH_X0 + 2, FY + 2, -BOOTH_HALF + 1, "minecraft:bookshelf");
        b.set(BOOTH_X0 + 2, FY + 1, BOOTH_HALF - 1, "minecraft:cartography_table");
        // Gable roof, ridge running east-west.
        for (int x = BOOTH_X0 - 1; x <= BOOTH_X1 + 1; x++) {
            for (int dz = 1; dz <= BOOTH_HALF + 1; dz++) {
                int y = 48 + (BOOTH_HALF + 1 - dz);
                b.set(x, y, dz, "minecraft:dark_oak_stairs[facing=north,half=bottom]");
                b.set(x, y, -dz, "minecraft:dark_oak_stairs[facing=south,half=bottom]");
            }
            b.set(x, 48 + BOOTH_HALF + 1, 0, "minecraft:dark_oak_planks");
            b.set(x, 48 + BOOTH_HALF + 2, 0, "minecraft:dark_oak_slab[type=bottom]");
        }
        // Gable ends.
        for (int x : new int[] {BOOTH_X0, BOOTH_X1}) {
            for (int z = -BOOTH_HALF + 1; z <= BOOTH_HALF - 1; z++) {
                int top = 48 + (BOOTH_HALF + 1 - Math.abs(z));
                for (int y = 49; y < top; y++) {
                    b.set(x, y, z, "minecraft:spruce_planks");
                }
            }
        }
        b.set(BOOTH_X1 + 1, 50, 0, "minecraft:lantern[hanging=false]");
        b.set(BOOTH_X1 + 1, 49, 0, "minecraft:spruce_planks");
        b.set(DISPATCH_SIGN.x(), DISPATCH_SIGN.y(), DISPATCH_SIGN.z(),
                "minecraft:spruce_hanging_sign[rotation=12,attached=false]");
        b.set(barrel.x(), barrel.y(), barrel.z(), "minecraft:barrel[facing=east]");
    }

    // ------------------------------------------------------------------
    // East: the Mine Gate over the real gateway, and the crest above it.

    private static void mineGate(Builder b) {
        for (int x = II - 1; x <= II; x++) {
            for (int z : new int[] {-3, 3}) {
                b.set(x, FY + 1, z, FOOTING);
                for (int y = FY + 2; y <= FY + 4; y++) {
                    b.set(x, y, z, SPRUCE_LOG);
                }
            }
            for (int z = -4; z <= 4; z++) {
                b.set(x, FY + 5, z, BEAM + "[axis=z]");
            }
        }
        for (int z = -4; z <= 4; z++) {
            b.set(II, FY + 6, z, BEAM + "[axis=z]");
        }
        for (int z : new int[] {-4, 4}) {
            b.set(II - 1, FY + 1, z, FOOTING);
            b.set(II - 1, FY + 2, z, "minecraft:stone_brick_wall");
            b.set(II - 1, FY + 3, z, LANTERN);
        }
        b.set(II - 1, FY + 4, -2, HANGING_LANTERN);
        b.set(II - 1, FY + 4, 2, HANGING_LANTERN);
        b.set(II - 1, FY + 6, 0, "minecraft:spruce_planks");
        b.set(GATE_SIGN.x(), GATE_SIGN.y(), GATE_SIGN.z(),
                "minecraft:spruce_wall_sign[facing=west]");
        b.set(II - 1, FY + 6, -1, "minecraft:spruce_planks");
        b.set(II - 1, FY + 6, 1, "minecraft:spruce_planks");
    }

    /** A rising sun set into the east wall above the gate: the hub's crest. */
    private static void crest(Builder b) {
        for (int z = -10; z <= 10; z++) {
            b.set(HI, CREST_HORIZON_Y, z, "minecraft:polished_deepslate");
        }
        for (int y = CREST_HORIZON_Y + 1; y <= CEIL - 2; y++) {
            for (int z = -10; z <= 10; z++) {
                double dy = y - CREST_HORIZON_Y + 0.5;
                double d = Math.sqrt(z * z + dy * dy);
                if (d <= 3.3) {
                    b.set(HI, y, z, "minecraft:shroomlight");
                } else if (d <= 4.6) {
                    b.set(HI, y, z, "minecraft:raw_gold_block");
                }
            }
        }
        // Sunburst rays: wedges every 30 degrees, each about 12 degrees wide.
        for (int y = CREST_HORIZON_Y + 1; y <= CEIL - 2; y++) {
            for (int z = -10; z <= 10; z++) {
                double dy = y - CREST_HORIZON_Y + 0.5;
                double d = Math.sqrt(z * z + dy * dy);
                if (d < 5.4 || d > 9.6) {
                    continue;
                }
                double deg = Math.toDegrees(Math.atan2(dy, z));
                double off = Math.abs(((deg - 15) % 30 + 30) % 30 - 15);
                if (off >= 9) {
                    b.set(HI, y, z, "minecraft:raw_copper_block");
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // The Depth Board, the arrival plaza, the signpost, the old drift.

    private static void depthBoard(Builder b) {
        for (int x : new int[] {BOARD_X0, BOARD_X1}) {
            b.set(x, FY + 1, BOARD_Z, FOOTING);
            for (int y = FY + 2; y <= 50; y++) {
                b.set(x, y, BOARD_Z, SPRUCE_LOG);
            }
        }
        for (int x = BOARD_X0 + 1; x <= BOARD_X1 - 1; x++) {
            for (int y = 44; y <= 49; y++) {
                b.set(x, y, BOARD_Z, "minecraft:dark_oak_planks");
            }
            b.set(x, 50, BOARD_Z, BEAM + "[axis=x]");
            b.set(x, 43, BOARD_Z, "minecraft:dark_oak_slab[type=top]");
        }
        // Layer swatches, top to bottom, with a rope line beside them.
        String[] swatch = {"minecraft:stone", "minecraft:deepslate",
                "minecraft:basalt[axis=y]", "minecraft:netherrack"};
        for (int i = 0; i < swatch.length; i++) {
            b.set(13, 48 - i, BOARD_Z, swatch[i]);
            b.set(12, 48 - i, BOARD_Z + 1, "minecraft:chain[axis=y]");
            b.set(14, 48 - i, BOARD_Z + 1, "minecraft:spruce_wall_sign[facing=south]");
        }
        b.set(BOARD_TITLE_SIGN.x(), BOARD_TITLE_SIGN.y(), BOARD_TITLE_SIGN.z(),
                "minecraft:spruce_wall_sign[facing=south]");
        b.set(BOARD_X0, 51, BOARD_Z, LANTERN);
        b.set(BOARD_X1, 51, BOARD_Z, LANTERN);
    }

    private static void arrivalPlaza(Builder b) {
        TopoPos landing = HubLayout.LANDING; // (0, 42, 8): 5x5 pad below it
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                String block = Math.abs(dx) == 2 || Math.abs(dz) == 2
                        ? "minecraft:polished_andesite" : "minecraft:smooth_stone";
                b.set(landing.x() + dx, FY, landing.z() + dz, block);
            }
        }
        b.set(landing.x(), FY, landing.z(), "minecraft:chiseled_stone_bricks");
        // Safe-zone edge inlay, with a lantern post on each corner.
        for (int d = -3; d <= 3; d++) {
            b.set(landing.x() + d, FY, landing.z() - 3, "minecraft:polished_deepslate");
            b.set(landing.x() + d, FY, landing.z() + 3, "minecraft:polished_deepslate");
            b.set(landing.x() - 3, FY, landing.z() + d, "minecraft:polished_deepslate");
            b.set(landing.x() + 3, FY, landing.z() + d, "minecraft:polished_deepslate");
        }
        for (int[] c : new int[][] {{-3, -3}, {3, -3}, {-3, 3}, {3, 3}}) {
            int x = landing.x() + c[0];
            int z = landing.z() + c[1];
            b.set(x, FY + 1, z, "minecraft:stone_brick_wall");
            b.set(x, FY + 2, z, "minecraft:spruce_fence");
            b.set(x, FY + 3, z, "minecraft:spruce_fence");
            b.set(x, FY + 4, z, LANTERN);
        }
    }

    private static void signpost(Builder b) {
        int px = POST_SIGN_SOUTH.x();
        int pz = POST_SIGN_WEST.z();
        b.set(px, FY + 1, pz, FOOTING);
        b.set(px, FY + 2, pz, SPRUCE_LOG);
        b.set(px, FY + 3, pz, SPRUCE_LOG);
        b.set(px, FY + 4, pz, SPRUCE_LOG);
        b.set(px, FY + 5, pz, LANTERN);
        b.set(POST_SIGN_SOUTH.x(), POST_SIGN_SOUTH.y(), POST_SIGN_SOUTH.z(),
                "minecraft:spruce_wall_sign[facing=south]");
        b.set(POST_SIGN_WEST.x(), POST_SIGN_WEST.y(), POST_SIGN_WEST.z(),
                "minecraft:spruce_wall_sign[facing=west]");
    }

    /** The old south drift: a timber mouth choked with rubble. */
    private static void oldDrift(Builder b) {
        for (int x : new int[] {-3, 3}) {
            b.set(x, FY + 1, II, FOOTING);
            for (int y = FY + 2; y <= FY + 4; y++) {
                b.set(x, y, II, SPRUCE_LOG);
            }
        }
        for (int x = -3; x <= 3; x++) {
            b.set(x, FY + 5, II, BEAM + "[axis=x]");
        }
        for (int x = -2; x <= 2; x++) {
            for (int y = FY + 1; y <= FY + 4; y++) {
                b.set(x, y, HI, rubble(x, y, HI));
            }
            int h = hash(x, 5, II, 17) % 4;
            if (h == 0) {
                b.set(x, FY + 1, II, "minecraft:cobblestone_slab[type=bottom]");
            } else if (h == 1) {
                b.set(x, FY + 1, II, rubble(x, FY + 1, II));
            }
        }
        b.set(1, FY + 2, II, "minecraft:spruce_fence");
        b.set(-2, FY + 4, II, HANGING_LANTERN);
        b.set(2, FY + 4, II, HANGING_LANTERN);
        b.set(-1, FY + 1, II - 1, "minecraft:cobblestone_slab[type=bottom]");
        b.set(2, FY + 1, II - 1, "minecraft:cobblestone_stairs[facing=south,half=bottom]");
        b.set(-2, FY + 1, II - 2, "minecraft:andesite_slab[type=bottom]");
        b.set(DRIFT_SIGN.x(), DRIFT_SIGN.y(), DRIFT_SIGN.z(),
                "minecraft:spruce_hanging_sign[rotation=0,attached=false]");
    }

    private static String rubble(int x, int y, int z) {
        int h = hash(x, y, z, 19) % 100;
        if (h < 40) return "minecraft:cobblestone";
        if (h < 50) return "minecraft:mossy_cobblestone";
        if (h < 65) return "minecraft:andesite";
        if (h < 78) return "minecraft:cobbled_deepslate";
        if (h < 88) return "minecraft:stripped_spruce_log[axis=x]";
        return "minecraft:tuff";
    }

    /** Small set dressing in the four corners, away from every lane. */
    private static void cornerProps(Builder b) {
        // South-east: ore heaps from the day's haul.
        orePile(b, 12, 15, "minecraft:raw_iron_block", "minecraft:coal_block");
        orePile(b, 16, 13, "minecraft:raw_copper_block", "minecraft:raw_iron_block");
        crate(b, 18, 18, 2);
        crate(b, 17, 18, 1);
        crate(b, 18, 17, 1);
        // South-west: a rest table with benches.
        b.set(-13, FY + 1, 14, "minecraft:spruce_fence");
        b.set(-13, FY + 2, 14, LANTERN);
        b.set(-12, FY + 1, 14, "minecraft:spruce_fence");
        b.set(-14, FY + 1, 14, "minecraft:spruce_fence");
        for (int x = -14; x <= -12; x++) {
            b.set(x, FY + 1, 12, "minecraft:spruce_stairs[facing=north,half=bottom]");
            b.set(x, FY + 1, 16, "minecraft:spruce_stairs[facing=south,half=bottom]");
        }
        crate(b, -18, 18, 2);
        crate(b, -17, 18, 1);
        // North-east: a timber stack for the supports.
        for (int x = 14; x <= 17; x++) {
            for (int z = -17; z <= -15; z++) {
                b.set(x, FY + 1, z, SPRUCE_LOG + "[axis=x]");
                if (z != -15) {
                    b.set(x, FY + 2, z, SPRUCE_LOG + "[axis=x]");
                }
            }
        }
        crate(b, 18, -12, 1);
        // North-west: supply crates by the booth.
        crate(b, -17, -14, 2);
        crate(b, -16, -14, 1);
        crate(b, -17, -13, 1);
    }

    private static void orePile(Builder b, int cx, int cz, String main, String other) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                boolean corner = Math.abs(dx) == 1 && Math.abs(dz) == 1;
                if (corner && hash(cx + dx, 0, cz + dz, 23) % 2 == 0) {
                    continue;
                }
                b.set(cx + dx, FY + 1, cz + dz,
                        hash(cx + dx, 1, cz + dz, 29) % 3 == 0 ? other : main);
            }
        }
        b.set(cx, FY + 2, cz, main);
    }

    private static void crate(Builder b, int x, int z, int height) {
        for (int y = FY + 1; y < FY + 1 + height; y++) {
            b.set(x, y, z, "minecraft:stripped_spruce_wood");
        }
        b.set(x, FY + 1 + height, z, "minecraft:spruce_trapdoor[half=bottom]");
    }

    // ------------------------------------------------------------------

    /** Deterministic per-cell hash, independent of the run seed so the hub
     * looks the same every day. */
    private static int hash(int x, int y, int z, int salt) {
        long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L
                ^ salt * 0x27D4EB2F165667C5L;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return (int) Math.floorMod(h, 1_000_003L);
    }

    private static final class Builder {
        private final TopoBounds bounds;
        private final Map<TopoPos, BlockOperation> ops = new HashMap<>();

        Builder(TopoBounds bounds) {
            this.bounds = bounds;
        }

        void open(int x, int y, int z) {
            TopoPos pos = new TopoPos(x, y, z);
            if (bounds.contains(pos)) {
                ops.put(pos, new BlockOperation(pos, BlockKind.OPEN));
            }
        }

        void set(int x, int y, int z, String state) {
            TopoPos pos = new TopoPos(x, y, z);
            if (bounds.contains(pos)) {
                ops.put(pos, new BlockOperation(pos, BlockKind.MARKER, state));
            }
        }

        SegmentPlan plan() {
            List<BlockOperation> operations = new ArrayList<>(ops.values());
            operations.sort(Comparator.comparingInt((BlockOperation o) -> o.position().y())
                    .thenComparingInt(o -> o.position().z())
                    .thenComparingInt(o -> o.position().x()));
            return new SegmentPlan("hub", operations);
        }
    }
}
