package com.dwurdy.dawnmine.paper;

import com.dwurdy.dawnmine.cave.CheckpointSites;
import com.dwurdy.dawnmine.topology.HubLayout;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Enemy;
import org.bukkit.util.BoundingBox;

/** The places without fights and monsters, where the Dispatch opens: the hub, each checkpoint pad, the surface exit. */
final class SafeZones {
    private static final int EXIT_HALF = 2;
    private static final BoundingBox HUB = new BoundingBox(HubLayout.SAFE_MIN.x(), HubLayout.SAFE_MIN.y(),
            HubLayout.SAFE_MIN.z(), HubLayout.SAFE_MAX.x() + 1, HubLayout.SAFE_MAX.y() + 1, HubLayout.SAFE_MAX.z() + 1);

    private final MineRun run;
    private final Travel travel;

    SafeZones(MineRun run, Travel travel) {
        this.run = run;
        this.travel = travel;
    }

    boolean contains(Location at) {
        if (at.getWorld().equals(run.world())) {
            return HUB.contains(at.toVector()) || run.planned() && run.terrain().checkpoints
                    .padAt(at.getBlockX(), at.getBlockY(), at.getBlockZ()) != null;
        }
        Location exit = travel.exit();
        return at.getWorld().equals(exit.getWorld()) && around(exit).contains(at.toVector());
    }

    private static BoundingBox around(Location exit) {
        return new BoundingBox(exit.getBlockX() - EXIT_HALF, exit.getBlockY() - 1, exit.getBlockZ() - EXIT_HALF,
                exit.getBlockX() + EXIT_HALF + 1, exit.getBlockY() + 3, exit.getBlockZ() + EXIT_HALF + 1);
    }

    /** Removes monsters that walked or were pushed into a safe zone. Only looks at chunks that are loaded. */
    void clear() {
        Location exit = travel.exit();
        clear(exit.getWorld(), around(exit));
        if (run.world().getPlayers().isEmpty() || !run.planned()) {
            return;
        }
        List<BoundingBox> boxes = new ArrayList<>(List.of(HUB));
        for (CheckpointSites.Site site : run.terrain().checkpoints.sites()) {
            int half = CheckpointSites.HALF;
            boxes.add(new BoundingBox(site.x() - half, site.y() - 1, site.z() - half,
                    site.x() + half + 1, site.y() + 3, site.z() + half + 1));
        }
        boxes.forEach(box -> clear(run.world(), box));
    }

    private static void clear(World world, BoundingBox box) {
        world.getNearbyEntities(box, entity -> entity instanceof Enemy).forEach(org.bukkit.entity.Entity::remove);
    }
}
