package com.dwurdy.dawnmine.paper;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.bukkit.Material;
import org.bukkit.Registry;
import org.bukkit.command.CommandSender;

/** {@code /dawnmine config ore|density|mobs|difficulty|loot|overrides}, written as in the mod. */
final class TuningCommand {
    static final List<String> TOPICS = List.of("ore", "density", "mobs", "difficulty", "loot", "overrides");
    private static final String NEXT_RUN = " It applies from the next run.";

    private final Tuning tuning;
    private final Encounters encounters;

    TuningCommand(Tuning tuning, Encounters encounters) {
        this.tuning = tuning;
        this.encounters = encounters;
    }

    /** What to answer to the words after {@code /dawnmine config}. */
    List<String> run(String[] raw) {
        String[] args = Stream.of(raw).map(word -> word.toLowerCase(Locale.ROOT)).toArray(String[]::new);
        try {
            return switch (args[0]) {
                case "ore" -> ore(args);
                case "density" -> density(args);
                case "mobs" -> mobs(args);
                case "difficulty" -> difficulty(args);
                case "loot" -> loot(args);
                default -> args.length > 1 && args[1].equals("reload")
                        ? List.of(tuning.load() ? "overrides.yml is read again."
                                : "overrides.yml has a mistake in it; the server log shows where. Nothing changed.")
                        : tuning.describe();
            };
        } catch (IndexOutOfBoundsException e) {
            return List.of("Something is missing. " + usage(args[0]));
        } catch (IllegalArgumentException e) {
            return List.of("Not changed: " + e.getMessage() + ". " + usage(args[0]));
        }
    }

    private static String usage(String topic) {
        return "Usage: /dawnmine config " + switch (topic) {
            case "ore" -> "ore <layer> list | set <ore> weight <1-1000> | set <ore> veinsize <1-64> <1-64> | reset <ore>";
            case "density" -> "density <layer> get | set <veins per area, 0-64> | reset";
            case "mobs" -> "mobs <layer> list | add <monster> | remove <monster> | reset";
            case "difficulty" -> "difficulty list | <1-2|3-5|6-8|9+> set health|damage|speed <0-10> | <band> reset";
            default -> "loot <layer> list | add <item> <weight 1-1000> <min 1-64> <max 1-64> | remove <item> | reset";
        } + ". Layers: " + String.join(", ", Rules.LAYERS) + ".";
    }

    private static int layer(String name) {
        int layer = Rules.LAYERS.indexOf(name);
        if (layer < 0) {
            throw new IllegalArgumentException("'" + name + "' is not a layer");
        }
        return layer;
    }

    private static double number(String raw, double min, double max) {
        double value;
        try {
            value = Double.parseDouble(raw);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + raw + "' is not a number");
        }
        if (!(value >= min && value <= max)) {
            throw new IllegalArgumentException(raw + " is outside " + (int) min + " to " + (int) max);
        }
        return value;
    }

    private static int whole(String raw, int min, int max) {
        double value = number(raw, min, max);
        if (value != Math.rint(value)) {
            throw new IllegalArgumentException("'" + raw + "' is not a whole number");
        }
        return (int) value;
    }

    private List<String> ore(String[] args) {
        int layer = layer(args[1]);
        var changes = Tuning.parse(tuning.changes());
        if (args[2].equals("list")) {
            List<Ores.Ore> ores = Ores.of(layer);
            var table = Ores.tables(changes).get(layer);
            List<String> lines = new ArrayList<>(List.of("Ores of the " + args[1] + " layer:"));
            for (int i = 0; i < ores.size(); i++) {
                lines.add("  " + ores.get(i).block() + ": weight " + table.get(i).weight() + ", veins of "
                        + table.get(i).sizeMin() + " to " + table.get(i).sizeMax());
            }
            return lines;
        }
        Material block = Material.matchMaterial(args[3]);
        String id = block == null ? args[3] : block.getKey().toString();
        if (Ores.of(layer).stream().noneMatch(ore -> ore.block().equals(id))) {
            throw new IllegalArgumentException("'" + args[3] + "' is not an ore of that layer");
        }
        String path = "ore|" + args[1] + "|" + id;
        if (args[2].equals("reset")) {
            tuning.set(path, null);
            return List.of(id + " is back to normal." + NEXT_RUN);
        }
        if (args[4].equals("weight")) {
            tuning.set(path + "|weight", whole(args[5], 1, 1000));
        } else if (args[4].equals("veinsize")) {
            int min = whole(args[5], 1, 64);
            int max = whole(args[6], min, 64);
            tuning.set(path + "|veinMin", min);
            tuning.set(path + "|veinMax", max);
        } else {
            throw new IllegalArgumentException("only weight and veinsize can be set");
        }
        return List.of(id + " in the " + args[1] + " layer is changed." + NEXT_RUN);
    }

    private List<String> density(String[] args) {
        int layer = layer(args[1]);
        if (args[2].equals("get")) {
            return List.of("Ore density of the " + args[1] + " layer: "
                    + Ores.density(Tuning.parse(tuning.changes()))[layer] + " (normal: "
                    + Ores.standardDensity(layer) + ").");
        }
        boolean set = args[2].equals("set");
        if (!set && !args[2].equals("reset")) {
            throw new IllegalArgumentException("use get, set or reset");
        }
        tuning.set("density|" + args[1], set ? number(args[3], 0, 64) : null);
        return List.of("Ore density of the " + args[1] + " layer is " + (set ? args[3] : "back to normal") + "."
                + NEXT_RUN);
    }

    private List<String> mobs(String[] args) {
        int layer = layer(args[1]);
        String path = "mobs|" + args[1];
        switch (args[2]) {
            case "list" -> { }
            case "reset" -> tuning.set(path, null);
            case "add", "remove" -> {
                var type = Encounters.monster(args[3]);
                if (type == null) {
                    throw new IllegalArgumentException("'" + args[3] + "' is not a hostile monster");
                }
                boolean add = args[2].equals("add");
                String id = type.getKey().toString();
                if (!tuning.change(path + (add ? "|remove" : "|add"), id, false)) {
                    tuning.change(path + (add ? "|add" : "|remove"), id, true);
                }
            }
            default -> throw new IllegalArgumentException("use list, add, remove or reset");
        }
        return List.of("Monsters of the " + args[1] + " layer: " + String.join(", ", encounters.roster(layer))
                + (args[2].equals("list") ? "" : ". It applies to every place that wakes from now on."));
    }

    private List<String> difficulty(String[] args) {
        if (args[1].equals("list")) {
            return Stream.concat(Stream.of("Extra strength by monster level (0.25 is a quarter more):"),
                    Tuning.BANDS.stream().map(band -> "  level " + band + ": " + String.join(", ",
                            Tuning.STATS.stream().map(stat -> stat + " +" + tuning.bonus(band, stat)).toList()))).toList();
        }
        if (!Tuning.BANDS.contains(args[1])) {
            throw new IllegalArgumentException("'" + args[1] + "' is not one of " + String.join(", ", Tuning.BANDS));
        }
        if (args[2].equals("reset")) {
            tuning.set("difficulty|" + args[1], null);
        } else if (args[2].equals("set") && Tuning.STATS.contains(args[3])) {
            tuning.set("difficulty|" + args[1] + "|" + args[3], number(args[4], 0, 10));
        } else {
            throw new IllegalArgumentException("use set health, damage or speed, or reset");
        }
        return List.of("Level " + args[1] + ": " + String.join(", ", Tuning.STATS.stream()
                .map(stat -> stat + " +" + tuning.bonus(args[1], stat)).toList())
                + ". It applies to monsters that appear from now on.");
    }

    private List<String> loot(String[] args) {
        layer(args[1]);
        String path = "loot|" + args[1];
        switch (args[2]) {
            case "list" -> { }
            case "reset" -> tuning.set(path, null);
            case "add", "remove" -> {
                Material item = Material.matchMaterial(args[3]);
                if (item == null || !item.isItem()) {
                    throw new IllegalArgumentException("'" + args[3] + "' is not an item");
                }
                String id = item.getKey().toString();
                List<String> others = tuning.list(path + "|add").stream()
                        .filter(entry -> !entry.startsWith(id + " ")).toList();
                boolean hadOwn = others.size() < tuning.list(path + "|add").size();
                if (args[2].equals("add")) {
                    int min = whole(args[5], 1, 64);
                    var entry = new Tuning.Loot(id, whole(args[4], 1, 1000), min, whole(args[6], min, 64));
                    tuning.set(path + "|add", Stream.concat(others.stream(), Stream.of(entry.toString())).toList());
                    tuning.change(path + "|remove", id, false);
                } else {
                    tuning.set(path + "|add", others.isEmpty() ? null : others);
                    if (!hadOwn) {
                        tuning.change(path + "|remove", id, true);
                    }
                }
            }
            default -> throw new IllegalArgumentException("use list, add, remove or reset");
        }
        return List.of("Chests of the " + args[1] + " layer hold their normal loot"
                + (tuning.list(path + "|remove").isEmpty() ? ""
                : ", without " + String.join(", ", tuning.list(path + "|remove")))
                + (tuning.list(path + "|add").isEmpty() ? "" : ", and one pick from (item, weight, min, max): "
                + String.join("; ", tuning.list(path + "|add")))
                + "." + (args[2].equals("list") ? "" : " It applies to every chest that is opened from now on."));
    }

    void tell(CommandSender sender, String[] args) {
        run(args).forEach(sender::sendPlainMessage);
    }

    /** Suggestions for the last word; {@code args} starts with the topic. */
    static Collection<String> suggest(String[] args) {
        String topic = args[0];
        int at = args.length;
        if (at == 2) {
            return switch (topic) {
                case "difficulty" -> Stream.concat(Stream.of("list"), Tuning.BANDS.stream()).toList();
                case "overrides" -> List.of("show", "reload");
                default -> Rules.LAYERS;
            };
        }
        if (at == 3) {
            return switch (topic) {
                case "ore" -> List.of("list", "set", "reset");
                case "density" -> List.of("get", "set", "reset");
                case "mobs", "loot" -> List.of("list", "add", "remove", "reset");
                case "difficulty" -> List.of("set", "reset");
                default -> List.of();
            };
        }
        if (at == 4) {
            return switch (topic) {
                case "ore" -> Ores.of(Math.max(0, Rules.LAYERS.indexOf(args[1]))).stream().map(Ores.Ore::block).toList();
                case "mobs" -> Registry.ENTITY_TYPE.stream().map(type -> type.getKey().toString())
                        .filter(id -> Encounters.monster(id) != null).toList();
                case "difficulty" -> Tuning.STATS;
                case "loot" -> Registry.MATERIAL.stream().filter(Material::isItem)
                        .map(item -> item.getKey().toString()).toList();
                default -> List.of();
            };
        }
        return at == 5 && topic.equals("ore") ? List.of("weight", "veinsize") : List.of();
    }
}
