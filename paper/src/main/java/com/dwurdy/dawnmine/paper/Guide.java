package com.dwurdy.dawnmine.paper;

import com.dwurdy.dawnmine.cave.CheckpointSites;
import com.dwurdy.dawnmine.run.ResetDays;
import com.google.gson.JsonElement;
import com.dwurdy.dawnmine.run.ResetDays;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Tag;

/**
 * What {@code /dawnmine progression} tells a player: what each layer holds, which pickaxe it takes, and what is
 * worth making from it. Item names are translated by each player's own game.
 */
final class Guide {
    private static final List<String> PICKAXES = List.of("any pickaxe", "a stone pickaxe", "an iron pickaxe",
            "a diamond pickaxe");

    private Guide() { }

    static List<Component> lines(ResetDays days) {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.text("=== What the mine holds ===", NamedTextColor.GOLD));
        for (int layer = 0; layer < Rules.LAYERS.size(); layer++) {
            Map<Integer, Set<Material>> drops = new TreeMap<>();
            Ores.of(layer).stream().sorted(Comparator.comparingInt(Ores.Ore::weight).reversed()
                    .thenComparing(Ores.Ore::block)).forEach(ore -> drops.computeIfAbsent(pickaxe(ore.block()),
                    key -> new LinkedHashSet<>()).addAll(ore.drops()));
            lines.add(Component.text(CheckpointSites.LAYER_NAMES[layer], NamedTextColor.YELLOW));
            drops.forEach((pickaxe, items) -> lines.add(Component.text("  With " + PICKAXES.get(pickaxe) + ": ")
                    .append(Component.join(JoinConfiguration.commas(true),
                            items.stream().map(Component::translatable).toList()))));
        }
        lines.add(Component.text("Worth making", NamedTextColor.YELLOW));
        for (JsonElement element : Ores.json("/data/progression/standard.json").getAsJsonArray("upgrades")) {
            JsonObject upgrade = element.getAsJsonObject();
            Material item = Material.matchMaterial(upgrade.get("output").getAsString());
            if (item != null && upgrade.has("hint")) {
                lines.add(Component.text("  ").append(Component.translatable(item))
                        .append(Component.text(": " + upgrade.get("hint").getAsString())));
            }
        }
        lines.add(Component.text("Everything you carry out is yours to keep. The mine is new " + days.rhythm() + "."));
        return lines;
    }

    /** The weakest pickaxe that gets the drop. */
    private static int pickaxe(String block) {
        Material ore = Material.matchMaterial(block);
        return Tag.NEEDS_DIAMOND_TOOL.isTagged(ore) ? 3 : Tag.NEEDS_IRON_TOOL.isTagged(ore) ? 2
                : Tag.NEEDS_STONE_TOOL.isTagged(ore) ? 1 : 0;
    }
}
