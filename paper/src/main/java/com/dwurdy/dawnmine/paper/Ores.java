package com.dwurdy.dawnmine.paper;

import com.dwurdy.dawnmine.cave.OreField;
import com.dwurdy.dawnmine.cave.OreRock;
import com.dwurdy.dawnmine.generation.OreRarity;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

/** The mod's own ore catalogue, without ores this server doesn't have. */
final class Ores {
    record Ore(String block, int layer, int weight, List<Material> drops) { }

    static final List<Ore> ALL = read();

    private Ores() { }

    static JsonObject json(String resource) {
        try (var in = new InputStreamReader(Objects.requireNonNull(Ores.class.getResourceAsStream(resource), resource),
                StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(in).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<Ore> read() {
        List<Ore> ores = new ArrayList<>();
        for (JsonElement element : json("/data/ore_catalog/standard.json").getAsJsonArray("ores")) {
            JsonObject entry = element.getAsJsonObject();
            String id = entry.get("block").getAsString();
            boolean resource = !entry.has("kind") || entry.get("kind").getAsString().equals("resource");
            if (resource && Material.matchMaterial(id) != null) {
                List<Material> drops = new ArrayList<>();
                entry.getAsJsonArray("native_drop_items").forEach(drop -> {
                    Material item = Material.matchMaterial(drop.getAsString());
                    if (item != null) {
                        drops.add(item);
                    }
                });
                ores.add(new Ore(id, Rules.LAYERS.indexOf(entry.get("tier").getAsString().toLowerCase(Locale.ROOT)),
                        entry.get("weight").getAsInt(), List.copyOf(drops)));
            }
        }
        return List.copyOf(ores);
    }

    static List<Ore> of(int layer) {
        return ALL.stream().filter(ore -> ore.layer() == layer).toList();
    }

    /** One weighted table per layer, with an owner's changes. */
    static List<List<OreField.Ore>> tables(ConfigurationSection changes) {
        Set<String> known = new HashSet<>();
        ALL.forEach(ore -> known.add(ore.block()));
        List<List<OreField.Ore>> tables = new ArrayList<>();
        for (int layer = 0; layer < Rules.LAYERS.size(); layer++) {
            List<OreField.Ore> table = new ArrayList<>();
            for (Ore ore : of(layer)) {
                String path = "ore|" + Rules.LAYERS.get(layer) + "|" + ore.block() + "|";
                OreRarity.Range size = OreRarity.sizeFor(ore.block());
                String variant = OreRock.variant(layer, ore.block());
                table.add(new OreField.Ore(known.contains(variant) ? variant : ore.block(),
                        changes.getInt(path + "weight", ore.weight()), changes.getInt(path + "veinMin", size.min()),
                        changes.getInt(path + "veinMax", size.max())));
            }
            tables.add(table);
        }
        return tables;
    }

    static double[] density(ConfigurationSection changes) {
        double[] density = new double[Rules.LAYERS.size()];
        for (int layer = 0; layer < density.length; layer++) {
            density[layer] = changes.getDouble("density|" + Rules.LAYERS.get(layer), standardDensity(layer));
        }
        return density;
    }

    static double standardDensity(int layer) {
        return OreField.VEINS_PER_CELL[Math.min(layer, OreField.VEINS_PER_CELL.length - 1)];
    }

    /** What a random ore of this layer drops; null when the layer has none. */
    static Material drop(int layer, Random random) {
        List<Ore> ores = of(layer).stream().filter(ore -> !ore.drops().isEmpty()).toList();
        Ore ore = pick(ores, ores.stream().mapToInt(Ore::weight).toArray(), random);
        return ore == null ? null : ore.drops().get(random.nextInt(ore.drops().size()));
    }

    /** One of the entries, by weight; null when there is nothing to pick. */
    static <T> T pick(List<T> entries, int[] weights, Random random) {
        int total = java.util.Arrays.stream(weights).sum();
        if (total <= 0) {
            return null;
        }
        int choice = random.nextInt(total);
        for (int i = 0; ; i++) {
            choice -= weights[i];
            if (choice < 0) {
                return entries.get(i);
            }
        }
    }
}
