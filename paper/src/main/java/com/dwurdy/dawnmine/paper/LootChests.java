package com.dwurdy.dawnmine.paper;

import com.dwurdy.dawnmine.cave.CaveStack;
import com.dwurdy.dawnmine.cave.LootSites;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Container;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.LootTable;
import org.bukkit.loot.Lootable;

/** Fills the mine's chests: each gets its layer's loot table when the first player of the run comes near. */
final class LootChests implements Listener {
    private static final int RADIUS = 48;
    /** Within one layer's floor variation, never across the rock between layers. */
    private static final int HEIGHT = 24;

    private final MineRun run;
    private final Encounters encounters;
    private final Tuning tuning;

    LootChests(MineRun run, Encounters encounters, Tuning tuning) {
        this.run = run;
        this.encounters = encounters;
        this.tuning = tuning;
    }

    /** Once a second. */
    void tick() {
        if (!run.open()) {
            return;
        }
        LootSites sites = run.terrain().loot;
        for (Player player : run.world().getPlayers()) {
            Location at = player.getLocation();
            if (player.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            for (LootSites.Site site : sites.near(at.getBlockX(), at.getBlockZ(), RADIUS)) {
                if (Math.abs(site.y() - at.getBlockY()) <= HEIGHT && !run.claimed("loot:" + site.id())
                        && run.world().isChunkLoaded(site.x() >> 4, site.z() >> 4)) {
                    fill(sites, site);
                }
            }
            for (Mineshafts.Chest chest : run.terrain().mineshafts.chests()) {
                if (Math.abs(chest.x() - at.getBlockX()) <= RADIUS && Math.abs(chest.z() - at.getBlockZ()) <= RADIUS
                        && Math.abs(chest.y() - at.getBlockY()) <= HEIGHT && !run.claimed("loot:" + chest.id())
                        && run.world().isChunkLoaded(chest.x() >> 4, chest.z() >> 4)) {
                    run.claim("loot:" + chest.id());
                    stock(chest.layer(), chest.x(), chest.y(), chest.z());
                }
            }
        }
    }

    private void fill(LootSites sites, LootSites.Site site) {
        run.claim("loot:" + site.id());
        stock(site.layer(), site.x(), site.y(), site.z());
        if (sites.isGuardianAnchor(site.id())) {
            encounters.spawn("vaultguard:" + site.id(), site.layer(), site.x(), site.y(), site.z(), 6);
        }
    }

    private void stock(int layer, int x, int y, int z) {
        var state = run.world().getBlockAt(x, y, z).getState(false);
        if (state instanceof Container && state instanceof Lootable chest) {
            chest.setLootTable(table(layer), run.seed() ^ CaveStack.key(x, z));
            state.update();
        }
    }

    private static NamespacedKey key(int layer) {
        return new NamespacedKey("dawnmine", "chests/" + Rules.LAYERS.get(layer) + "_crate");
    }

    static LootTable table(int layer) {
        return Bukkit.getLootTable(key(layer));
    }

    /** An owner's own entries: what they took out is gone, and what they added gives one more pick per chest. */
    @EventHandler
    public void onLoot(LootGenerateEvent event) {
        for (int layer = 0; layer < Rules.LAYERS.size(); layer++) {
            if (!event.getLootTable().getKey().equals(key(layer))) {
                continue;
            }
            List<String> gone = tuning.list("loot|" + Rules.LAYERS.get(layer) + "|remove");
            event.getLoot().removeIf(item -> gone.contains(item.getType().getKey().toString()));
            List<Tuning.Loot> added = tuning.addedLoot(Rules.LAYERS.get(layer));
            var random = java.util.concurrent.ThreadLocalRandom.current();
            Tuning.Loot pick = Ores.pick(added, added.stream().mapToInt(Tuning.Loot::weight).toArray(), random);
            Material item = pick == null ? null : Material.matchMaterial(pick.item());
            if (item != null) {
                event.getLoot().add(new ItemStack(item, random.nextInt(pick.min(), pick.max() + 1)));
            }
        }
    }
}
