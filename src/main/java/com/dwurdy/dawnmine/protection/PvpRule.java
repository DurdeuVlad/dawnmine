package com.dwurdy.dawnmine.protection;

import com.dwurdy.dawnmine.cave.CheckpointSites;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Where players may fight each other: nowhere, everywhere, or on some layers only. Safe zones (the
 * hub and the checkpoints) are never part of it.
 */
public record PvpRule(boolean upper, boolean middle, boolean chaos, boolean nether) {
    public static final PvpRule OFF = new PvpRule(false, false, false, false);
    public static final PvpRule ALL = new PvpRule(true, true, true, true);
    private static final List<String> LAYERS = List.of("upper", "middle", "chaos", "nether");
    /** Half way between the lowest cave of a layer and the highest of the next one. */
    private static final int MIDDLE_BELOW = 21;
    private static final int CHAOS_BELOW = -28;
    private static final int NETHER_BELOW = -63;

    /** Reads "off", "all" or a comma-separated list of layers; empty when it is none of these. */
    public static Optional<PvpRule> parse(String text) {
        String value = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
        switch (value) {
            case "off", "false", "none", "deny" -> {
                return Optional.of(OFF);
            }
            case "all", "on", "true", "allow" -> {
                return Optional.of(ALL);
            }
            default -> { }
        }
        boolean[] on = new boolean[LAYERS.size()];
        for (String part : value.split(",", -1)) {
            int layer = LAYERS.indexOf(part.trim());
            if (layer < 0) {
                return Optional.empty();
            }
            on[layer] = true;
        }
        return Optional.of(new PvpRule(on[0], on[1], on[2], on[3]));
    }

    /** The layer a height belongs to, 0 = Upper Galleries. */
    public static int layerAt(int y) {
        return y >= MIDDLE_BELOW ? 0 : y >= CHAOS_BELOW ? 1 : y >= NETHER_BELOW ? 2 : 3;
    }

    public boolean allowsAt(int y) {
        return switch (layerAt(y)) {
            case 0 -> upper;
            case 1 -> middle;
            case 2 -> chaos;
            default -> nether;
        };
    }

    /** The layers players may fight on, by the names players see. */
    public String layerNames() {
        boolean[] on = {upper, middle, chaos, nether};
        List<String> names = new ArrayList<>();
        for (int i = 0; i < on.length; i++) {
            if (on[i]) names.add(CheckpointSites.LAYER_NAMES[i]);
        }
        return String.join(", ", names);
    }

    /** The shortest text {@link #parse} reads back. */
    @Override
    public String toString() {
        if (equals(OFF)) return "off";
        if (equals(ALL)) return "all";
        boolean[] on = {upper, middle, chaos, nether};
        List<String> names = new ArrayList<>();
        for (int i = 0; i < on.length; i++) {
            if (on[i]) names.add(LAYERS.get(i));
        }
        return String.join(",", names);
    }
}
