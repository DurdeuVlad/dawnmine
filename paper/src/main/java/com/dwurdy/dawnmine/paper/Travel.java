package com.dwurdy.dawnmine.paper;

import com.dwurdy.dawnmine.cave.CaveStack;
import com.dwurdy.dawnmine.cave.CheckpointSites;
import com.dwurdy.dawnmine.topology.HubLayout;
import com.dwurdy.dawnmine.topology.TopoPos;
import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** Every way into the mine, through it and out of it: commands, lodestones, checkpoints, and coming back online. */
final class Travel implements Listener {
    private static final String ENTER = "dawnmine.enter";
    private static final String WELCOME = "Welcome to the Dawnmine! Today's run is shared with everyone. "
            + "Your private Dispatch barrel is on the west side of the hub; the lodestone on the "
            + "north side takes you back to the surface ('/dawnmine leave' works anywhere). "
            + "Go through the Mine Gate: ";
    private static final String LAMPS = "every trail of lamps ends at a staircase down. "
            + "Below the first layer there are no lamps, so bring torches.";
    private static final String NO_LAMPS = "there are no lamps in the caves, so bring torches.";
    private static final float EAST = -90;
    private static final int COOLDOWN_TICKS = 40;
    private static final double REACH = 6;
    /** Where the player stood on entering, as "world key;x;y;z;yaw;pitch", saved with the player. */
    private static final NamespacedKey RETURN = new NamespacedKey("dawnmine", "return");
    private static final NamespacedKey HINTED = new NamespacedKey("dawnmine", "hinted");
    private static final NamespacedKey SETUP_HINTED = new NamespacedKey("dawnmine", "setup_hinted");

    private final DawnminePlugin plugin;
    private final MineRun run;
    private final File file;
    /** The surface lodestone staff linked and the place beside it, or null. */
    private Location lodestone;
    private Location landing;
    private final Map<UUID, Integer> lastUse = new HashMap<>();
    private final Set<UUID> leaving = new HashSet<>();

    Travel(DawnminePlugin plugin, MineRun run) {
        this.plugin = plugin;
        this.run = run;
        file = new File(plugin.getDataFolder(), "teleporter.yml");
    }

    /** Needs the overworld, so it comes after the worlds are loaded. */
    void load() {
        YamlConfiguration in = YamlConfiguration.loadConfiguration(file);
        lodestone = in.contains("lodestone") ? read(in.getString("lodestone")) : null;
        landing = in.contains("landing") ? read(in.getString("landing")) : null;
        if (lodestone == null || landing == null) {
            lodestone = landing = null;
        }
    }

    // ---------------------------------------------------------------- in and out

    boolean isInside(Player player) {
        return player.getWorld().equals(run.world());
    }

    /** Why nobody can go in now, or null when the mine is open. */
    String closed() {
        return switch (run.status()) {
            case UNINITIALIZED -> "The mine is not open yet; staff can open it with '/dawnmine setup initialize'.";
            case PREPARING -> "The mine is still being prepared (" + run.percent()
                    + "% done). It opens when that is finished, and everyone is told.";
            case RESETTING -> "The mine is resetting for a new run; everyone is told when it reopens.";
            case READY -> run.planned() ? null : "The mine opens in a few seconds.";
        };
    }

    void enter(Player player) {
        if (isInside(player)) {
            player.sendPlainMessage("You are already inside the Dawnmine.");
            return;
        }
        if (!player.hasPermission(ENTER)) {
            player.sendPlainMessage("You are not allowed to enter the mine on this server.");
            return;
        }
        TopoPos hub = HubLayout.LANDING;
        go(player, new Location(run.world(), hub.x() + 0.5, hub.y(), hub.z() + 0.5, EAST, 0),
                () -> (WELCOME + (run.terrain().stack.layout().lampTrails() ? LAMPS : NO_LAMPS) + " " + wayDown(player)).trim());
    }

    /** Moves a player to a place in the mine and remembers where they came from. */
    private void go(Player player, Location target, java.util.function.Supplier<String> welcome) {
        String closed = closed();
        if (closed != null) {
            player.sendPlainMessage(closed);
            return;
        }
        boolean fromOutside = !isInside(player);
        String from = write(player.getLocation());
        ready(player);
        player.teleportAsync(target, PlayerTeleportEvent.TeleportCause.PLUGIN).thenAccept(moved -> {
            if (!moved) {
                player.sendPlainMessage("Another plugin of this server stopped the travel.");
                return;
            }
            if (fromOutside) {
                player.getPersistentDataContainer().set(RETURN, PersistentDataType.STRING, from);
            }
            player.sendPlainMessage(welcome.get());
        });
    }

    /** Paper refuses to teleport somebody who carries a passenger. */
    private static void ready(Player player) {
        player.closeInventory();
        player.eject();
        player.leaveVehicle();
    }

    /** Back to where the player entered, else to the linked lodestone, else to the world's spawn. */
    CompletableFuture<Boolean> leave(Player player) {
        if (!isInside(player) || player.isDead() || !leaving.add(player.getUniqueId())) {
            return CompletableFuture.completedFuture(false);
        }
        String saved = player.getPersistentDataContainer().get(RETURN, PersistentDataType.STRING);
        return firstLanding(java.util.Arrays.asList(saved == null ? null : read(saved), exit(), spawn()), 0)
                .thenCompose(target -> {
                    // Closing a menu drops the stack on the cursor when the inventory is full: not in the mine.
                    ItemStack held = player.getItemOnCursor();
                    player.setItemOnCursor(null);
                    ready(player);
                    return player.teleportAsync(target, PlayerTeleportEvent.TeleportCause.PLUGIN)
                            .whenComplete((moved, error) -> {
                                if (!held.isEmpty()) {
                                    Encounters.give(player, held);
                                }
                            });
                }).whenComplete((moved, error) -> {
                    leaving.remove(player.getUniqueId());
                    if (error != null) {
                        plugin.getSLF4JLogger().error("{} could not leave the mine", player.getName(), error);
                    } else if (moved) {
                        player.setFallDistance(0);
                        player.getPersistentDataContainer().remove(RETURN);
                    }
                });
    }

    private CompletableFuture<Location> firstLanding(List<Location> wanted, int index) {
        if (index == wanted.size()) {
            // Nothing there can be stood on. Nobody may stay in a mine that resets because of that.
            return CompletableFuture.completedFuture(exit());
        }
        Location at = wanted.get(index);
        if (at == null) {
            return firstLanding(wanted, index + 1);
        }
        int x = at.getBlockX() >> 4;
        int z = at.getBlockZ() >> 4;
        CompletableFuture<Void> loaded = new CompletableFuture<>();
        at.getWorld().getChunksAtAsync(x - 1, z - 1, x + 1, z + 1, true, () -> loaded.complete(null));
        return loaded.thenCompose(done -> {
            Location found = Landing.find(at);
            return found != null ? CompletableFuture.completedFuture(found) : firstLanding(wanted, index + 1);
        });
    }

    private static World overworld() {
        return Bukkit.getWorlds().getFirst();
    }

    private static Location spawn() {
        return overworld().getSpawnLocation().toCenterLocation().subtract(0, 0.5, 0);
    }

    /** The surface exit: beside the linked lodestone, or the world's spawn. */
    Location exit() {
        return landing != null ? landing.clone() : spawn();
    }

    /** One sentence that points to the nearest staircase, or "" when the plan is not ready. */
    String wayDown(Player player) {
        if (!run.open() || !isInside(player)) {
            return "";
        }
        Location at = player.getLocation();
        CaveStack stack = run.terrain().stack;
        int layer = stack.layerAt(at.getBlockX(), at.getBlockY(), at.getBlockZ());
        CaveStack.Waypoint top = stack.nearestWayDown(layer, at.getBlockX(), at.getBlockZ());
        if (top == null) {
            return ("This is the deepest layer. " + plugin.foreman().whereabouts()).trim();
        }
        int dx = top.x() - at.getBlockX();
        int dz = top.z() - at.getBlockZ();
        return "The nearest staircase down to the " + CheckpointSites.LAYER_NAMES[layer + 1] + " is "
                + Math.round(Math.hypot(dx, dz)) + " blocks " + CheckpointSites.compass(dx, dz)
                + ", near x " + top.x() + ", z " + top.z() + ".";
    }

    // ---------------------------------------------------------------- checkpoints

    /** Once a second: whoever stands on a checkpoint opens it for everybody. */
    void findCheckpoints() {
        if (!run.open()) {
            return;
        }
        for (Player player : run.world().getPlayers()) {
            Location at = player.getLocation();
            CheckpointSites.Site site = run.terrain().checkpoints.padAt(at.getBlockX(), at.getBlockY(), at.getBlockZ());
            if (site != null && player.getGameMode() != org.bukkit.GameMode.SPECTATOR) {
                find(player, site);
            }
        }
    }

    private void find(Player finder, CheckpointSites.Site site) {
        if (!run.open() || !run.find(site.id())) {
            return;
        }
        plugin.getSLF4JLogger().info("{} found the checkpoint {} ({})", finder.getName(), site.id(), site.label());
        boolean travel = !plugin.settings().word("checkpointTravel").equals("off");
        finder.sendPlainMessage("Checkpoint found: " + site.label()
                + ". The barrel is your private Dispatch, the lodestone takes you to the surface"
                + (travel ? ", and everyone can now travel here with '/dawnmine checkpoints'" : "")
                + ". There are no lamps on this layer: "
                + "light your way with torches. " + wayDown(finder));
        for (Player other : run.world().getPlayers()) {
            if (!other.equals(finder)) {
                other.sendPlainMessage(finder.getName() + " found a checkpoint: " + site.label()
                        + (travel ? ". Travel there with '/dawnmine checkpoints'." : "."));
            }
        }
    }

    static int depth(CheckpointSites.Site site) {
        return Math.max(0, HubLayout.FEET_Y - site.y());
    }

    /** The checkpoints players can travel to now, by the owner's choice. */
    List<CheckpointSites.Site> destinations() {
        CheckpointSites sites = run.terrain().checkpoints;
        return switch (plugin.settings().word("checkpointTravel")) {
            case "all" -> sites.sites();
            case "off" -> List.of();
            default -> run.found().stream().map(sites::byId).toList();
        };
    }

    void toCheckpoint(Player player, String id) {
        String closed = closed();
        if (plugin.settings().word("checkpointTravel").equals("off")) {
            player.sendPlainMessage("Travel to checkpoints is switched off on this server; you have to walk.");
            return;
        }
        if (!player.hasPermission("dawnmine.checkpoint")) {
            player.sendPlainMessage("You are not allowed to travel to checkpoints by command on this server.");
            return;
        }
        if (heldByFight(player)) {
            return;
        }
        CheckpointSites.Site site = closed == null
                && destinations().stream().anyMatch(open -> open.id().equals(id))
                ? run.terrain().checkpoints.byId(id) : null;
        if (site == null) {
            player.sendPlainMessage(closed != null ? closed : "Nobody has found that checkpoint yet. "
                    + "'/dawnmine checkpoints' lists the ones you can travel to.");
            return;
        }
        go(player, new Location(run.world(), site.x() + 0.5, site.y(), site.z() + 0.5), () -> "Arrived at "
                + site.label() + " (about " + depth(site) + " blocks below the hub). " + wayDown(player)
                + " '/dawnmine leave' takes you to the surface with everything you carry.");
    }

    // ---------------------------------------------------------------- lodestones and barrels

    /** LOW, so plugins that protect land still see the click as cancelled and leave it alone. */
    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || block == null) {
            return;
        }
        Runnable use = console(event.getPlayer(), block);
        if (use == null) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        int now = Bukkit.getCurrentTick();
        if (now - lastUse.getOrDefault(player.getUniqueId(), now - COOLDOWN_TICKS) >= COOLDOWN_TICKS) {
            lastUse.put(player.getUniqueId(), now);
            use.run();
        }
    }

    /** What a right click on this block does when it is one of the mine's own, else null. */
    private Runnable console(Player player, Block block) {
        boolean stone = block.getType() == Material.LODESTONE;
        if (!stone && block.getType() != Material.BARREL) {
            return null;
        }
        if (stone && lodestone != null && block.getLocation().equals(lodestone)) {
            return () -> enter(player);
        }
        if (!block.getWorld().equals(run.world())) {
            return null;
        }
        if (is(block, HubLayout.TELEPORTER_CONSOLE) && stone) {
            return () -> surface(player);
        }
        CheckpointSites.Site site = run.planned()
                ? run.terrain().checkpoints.padAt(block.getX(), block.getY(), block.getZ()) : null;
        if (is(block, HubLayout.DISPATCH_CONSOLE) && !stone) {
            return () -> plugin.dispatch().open(player);
        }
        if (site != null && !stone && site.isDispatch(block.getX(), block.getY(), block.getZ())) {
            return () -> {
                find(player, site);
                if (site.onPad(player.getLocation().getBlockX(), player.getLocation().getBlockY(),
                        player.getLocation().getBlockZ())) {
                    plugin.dispatch().open(player);
                } else {
                    player.sendPlainMessage("Step onto the checkpoint pad to open your Dispatch.");
                }
            };
        }
        if (site != null && stone && site.isReturn(block.getX(), block.getY(), block.getZ())) {
            return () -> {
                find(player, site);
                surface(player);
            };
        }
        return null;
    }

    private static boolean is(Block block, TopoPos pos) {
        return block.getX() == pos.x() && block.getY() == pos.y() && block.getZ() == pos.z();
    }

    /** After a hit between players nobody slips away; tells the player so. */
    private boolean heldByFight(Player player) {
        int seconds = isInside(player) ? plugin.rules().locked(player) : 0;
        if (seconds > 0) {
            player.sendPlainMessage("You are in a fight; you can travel in " + seconds + " second"
                    + (seconds == 1 ? "" : "s") + ".");
        }
        return seconds > 0;
    }

    /** Leaving by the player's own choice. */
    void surface(Player player) {
        if (heldByFight(player)) {
            return;
        }
        leave(player).thenAccept(left -> {
            if (left) {
                player.sendPlainMessage("Teleporter engaged - returning to the surface.");
            }
        });
    }

    /** Links an overworld lodestone near the player as the way in; returns what to tell them. */
    String bind(Player player, int x, int y, int z) {
        Block block = overworld().getBlockAt(x, y, z);
        if (!player.getWorld().equals(overworld())
                || player.getLocation().distance(block.getLocation().toCenterLocation()) > REACH + 1) {
            return "Stand in the overworld, within six blocks of the lodestone.";
        }
        if (block.getType() != Material.LODESTONE) {
            return "There is no lodestone at " + x + " " + y + " " + z + ".";
        }
        if (lodestone != null) {
            return lodestone.equals(block.getLocation()) ? "That lodestone is already linked."
                    : "A lodestone is already linked at " + blockPos(lodestone) + "; unlink it first with "
                    + "'/dawnmine teleporter unbind'.";
        }
        Location beside = null;
        for (int[] d : new int[][] {{0, 0, -1}, {0, 0, 1}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}}) {
            beside = beside == null ? Landing.standOn(block.getRelative(d[0], d[1], d[2])) : beside;
        }
        if (beside == null) {
            return "Nobody can stand next to that lodestone: it needs a solid floor with two blocks of air beside it.";
        }
        lodestone = block.getLocation();
        landing = beside;
        save();
        return "Lodestone linked at " + blockPos(lodestone) + "; right-click it to enter the mine.";
    }

    String unbind() {
        if (lodestone == null) {
            return "No lodestone is linked.";
        }
        lodestone = landing = null;
        save();
        return "The link is removed. The lodestone itself still stands.";
    }

    Location lodestone() {
        return lodestone;
    }

    static String blockPos(Location at) {
        return at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ();
    }

    private void save() {
        YamlConfiguration out = new YamlConfiguration();
        if (lodestone != null) {
            out.set("lodestone", write(lodestone));
            out.set("landing", write(landing));
        }
        try {
            out.save(file);
        } catch (IOException e) {
            plugin.getSLF4JLogger().error("The linked lodestone could not be saved to {}", file, e);
        }
    }

    // ---------------------------------------------------------------- coming back online

    /** A player who logged out in the mine may come back to a closed one, or to rock where a cave was. */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (isInside(player)) {
            Block feet = player.getLocation().getBlock();
            if (closed() != null || feet.getType().isOccluding() || feet.getRelative(0, 1, 0).getType().isOccluding()) {
                leave(player).thenAccept(left -> {
                    if (left) {
                        player.sendPlainMessage("The Dawnmine reset for a new run while you were away - you were "
                                + "moved to the surface with everything you carried.");
                    }
                });
            }
        }
        hint(player);
    }

    /** One line, once per player: nothing in the world itself says that there is a mine to go to. */
    private void hint(Player player) {
        if (!plugin.settings().flag("joinHint")) {
            return;
        }
        if (run.status() == MineRun.Status.UNINITIALIZED && player.hasPermission("dawnmine.admin")) {
            tellOnce(player, SETUP_HINTED, "Dawnmine Lite is installed, but this server has no mine yet. "
                    + "'/dawnmine setup initialize' creates it.");
        } else if (run.status() == MineRun.Status.READY && player.hasPermission(ENTER)) {
            tellOnce(player, HINTED, "This server has a Dawnmine: one mine shared by everyone, new "
                    + plugin.settings().resetDays().rhythm() + ". "
                    + "'/dawnmine enter' takes you there, '/dawnmine help' explains it.");
        }
    }

    private static void tellOnce(Player player, NamespacedKey key, String text) {
        if (!player.getPersistentDataContainer().has(key)) {
            player.getPersistentDataContainer().set(key, PersistentDataType.BOOLEAN, true);
            player.sendPlainMessage(text);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastUse.remove(event.getPlayer().getUniqueId());
        leaving.remove(event.getPlayer().getUniqueId());
    }

    // ----------------------------------------------------------------

    private static String write(Location at) {
        return at.getWorld().getKey() + ";" + at.getX() + ";" + at.getY() + ";" + at.getZ() + ";" + at.getYaw() + ";"
                + at.getPitch();
    }

    /** Null when that world is not there any more. */
    private static Location read(String saved) {
        String[] part = saved.split(";");
        World world = Bukkit.getWorld(NamespacedKey.fromString(part[0]));
        return world == null ? null : new Location(world, Double.parseDouble(part[1]), Double.parseDouble(part[2]),
                Double.parseDouble(part[3]), Float.parseFloat(part[4]), Float.parseFloat(part[5]));
    }
}
