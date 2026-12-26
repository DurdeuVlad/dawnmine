package com.dwurdy.dawnmine.paper;

import com.dwurdy.dawnmine.cave.EncounterSites;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Mob;
import org.bukkit.entity.PigZombie;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/**
 * The monsters of the mine. Their places are planned with the caves; a place wakes once per run, when a player
 * comes near. Every monster carries the run it belongs to, so none outlives its mine.
 */
final class Encounters implements Listener {
    private static final int WAKE_RADIUS = 40;
    private static final int WAKE_HEIGHT = 12;
    /** Places woken per second at most, so a crowd never spawns a whole region in one tick. */
    private static final int WAKE_PER_SECOND = 6;
    private static final int RETRY_TICKS = 600;
    private static final int MAX_FAILURES = 3;
    private static final double PATROL_SIGHT = 20;
    private static final NamespacedKey RUN = new NamespacedKey("dawnmine", "run");
    private static final NamespacedKey SOURCE = new NamespacedKey("dawnmine", "source");
    private static final NamespacedKey LAYER = new NamespacedKey("dawnmine", "layer");
    private static final NamespacedKey LEVEL = new NamespacedKey("dawnmine", "level");

    private record Group(String id, int weight, int level, List<EntityType> mobs) { }

    private record Layer(int cap, List<Group> groups) { }

    private record Reward(Material item, int chance, int min, int max) { }

    private final DawnminePlugin plugin;
    private final MineRun run;
    private final SafeZones zones;
    private final Tuning tuning;
    private final Settings settings;
    private final int totalCap;
    private final List<Layer> layers = new ArrayList<>();
    private final List<Reward> rewards = new ArrayList<>();
    /** The loaded monsters of this run and their layers. */
    private final Map<UUID, Integer> alive = new HashMap<>();
    private final Map<String, int[]> failures = new HashMap<>();
    private long failuresOf;
    private int lastNotice = -1000;

    Encounters(DawnminePlugin plugin, MineRun run, SafeZones zones, Tuning tuning) {
        settings = plugin.settings();
        this.plugin = plugin;
        this.run = run;
        this.zones = zones;
        this.tuning = tuning;
        JsonObject data = Ores.json("/data/encounters/standard.json");
        totalCap = data.get("totalPopulationCap").getAsInt();
        for (JsonElement element : data.getAsJsonArray("regions")) {
            JsonObject region = element.getAsJsonObject();
            List<Group> groups = new ArrayList<>();
            for (JsonElement one : region.getAsJsonArray("compositions")) {
                JsonObject group = one.getAsJsonObject();
                List<EntityType> mobs = new ArrayList<>(mobs(group, "entities"));
                mobs.addAll(mobs(group, "bonusEntities"));
                groups.add(new Group(group.get("id").getAsString(), group.get("weight").getAsInt(),
                        group.get("level").getAsInt(), mobs));
            }
            layers.add(new Layer(region.get("populationCap").getAsInt(), groups));
        }
        for (JsonElement element : Ores.json("/data/mine_rewards/standard.json").getAsJsonArray("rewards")) {
            JsonObject reward = element.getAsJsonObject();
            Material item = Material.matchMaterial(reward.get("item").getAsString());
            rewards.add(new Reward(item != null ? item : Material.matchMaterial(reward.get("fallback_item").getAsString()),
                    reward.get("chanceBasisPoints").getAsInt(), reward.get("minCount").getAsInt(),
                    reward.get("maxCount").getAsInt()));
        }
    }

    /** The monsters of a list; those of mods, which this server does not know, are left out. */
    private static List<EntityType> mobs(JsonObject group, String list) {
        List<EntityType> mobs = new ArrayList<>();
        if (group.has(list)) {
            for (JsonElement element : group.getAsJsonArray(list)) {
                EntityType type = monster(element.getAsJsonObject().get("id").getAsString());
                for (int i = 0; type != null && i < element.getAsJsonObject().get("count").getAsInt(); i++) {
                    mobs.add(type);
                }
            }
        }
        return mobs;
    }

    /** The hostile creature of this name, or null. */
    static EntityType monster(String id) {
        NamespacedKey key = NamespacedKey.fromString(id);
        EntityType type = key == null ? null : Registry.ENTITY_TYPE.get(key);
        return type != null && type.getEntityClass() != null && Enemy.class.isAssignableFrom(type.getEntityClass())
                && Mob.class.isAssignableFrom(type.getEntityClass()) ? type : null;
    }

    // ---------------------------------------------------------------- waking

    /** Once a second: wakes the places near each player, and sets the pig men on whoever they see. */
    void tick() {
        if (!run.open() || run.world().getDifficulty() == Difficulty.PEACEFUL) {
            return;
        }
        List<Player> players = run.world().getPlayers();
        int woken = 0;
        int start = players.isEmpty() ? 0 : Bukkit.getCurrentTick() / 20 % players.size();
        for (int i = 0; i < players.size() && woken < WAKE_PER_SECOND; i++) {
            Player player = players.get((start + i) % players.size());
            if (player.getGameMode() != GameMode.SPECTATOR) {
                woken += wake(player.getLocation(), WAKE_PER_SECOND - woken);
            }
        }
        patrol();
    }

    /** Wakes the sleeping places around a point, as if a player stood there; returns how many woke. */
    int wake(Location at, int most) {
        int woken = 0;
        for (EncounterSites.Site site : run.terrain().encounters.near(at.getBlockX(), at.getBlockZ(), WAKE_RADIUS)) {
            if (woken < most && Math.abs(site.y() - at.getBlockY()) <= WAKE_HEIGHT && !run.claimed(site.id())
                    && spawn(site.id(), site.layer(), site.x(), site.y(), site.z(),
                    site.kind().equals("patrol") ? 4 : 3)) {
                woken++;
            }
        }
        return woken;
    }

    /** Spawns the monsters of one place, once per run. A place that finds its layer full tries again later. */
    boolean spawn(String site, int layer, int x, int y, int z, int radius) {
        World mine = run.world();
        if (failuresOf != run.seed()) {
            failures.clear();
            failuresOf = run.seed();
        }
        int[] failed = failures.get(site);
        if (run.claimed(site) || failed != null
                && (failed[0] >= MAX_FAILURES || Bukkit.getCurrentTick() < failed[1])) {
            return false;
        }
        for (int[] corner : new int[][] {{-1, -1}, {-1, 1}, {1, -1}, {1, 1}}) {
            if (!mine.isChunkLoaded(x + corner[0] * radius >> 4, z + corner[1] * radius >> 4)) {
                return false; // not a failure: the neighbourhood is still loading
            }
        }
        List<Group> groups = layers.get(layer).groups();
        Random random = new Random(run.seed() ^ hash(site));
        Group group = Ores.pick(groups, groups.stream().mapToInt(Group::weight).toArray(), random);
        List<EntityType> mobs = withChanges(group.mobs(), Rules.LAYERS.get(layer));
        if (mobs.isEmpty() || alive.size() + mobs.size() > totalCap || alive.values().stream()
                .filter(other -> other == layer).count() + mobs.size() > layers.get(layer).cap()) {
            return false;
        }
        List<Location> places = places(mine, x, y, z, radius, mobs.size());
        if (places.size() < mobs.size()) {
            failures.computeIfAbsent(site, k -> new int[2]);
            failures.get(site)[0]++;
            failures.get(site)[1] = Bukkit.getCurrentTick() + RETRY_TICKS;
            return false;
        }
        run.claim(site);
        notice(new Location(mine, x + 0.5, y, z + 0.5));
        for (int i = 0; i < mobs.size(); i++) {
            Location at = places.get(i);
            at.setYaw(random.nextFloat() * 360);
            Mob mob = (Mob) mine.spawn(at, mobs.get(i).getEntityClass(), CreatureSpawnEvent.SpawnReason.CUSTOM,
                    fresh -> level(mark((Mob) fresh, "encounter:" + group.id(), layer, group.level()), group.level()));
            if (mine.hasCollisionsIn(mob.getBoundingBox())) {
                mob.remove();
            }
        }
        return true;
    }

    private List<EntityType> withChanges(List<EntityType> standard, String layer) {
        List<String> gone = tuning.list("mobs|" + layer + "|remove");
        List<EntityType> mobs = new ArrayList<>(standard);
        mobs.removeIf(type -> gone.contains(type.getKey().toString()));
        for (String added : tuning.list("mobs|" + layer + "|add")) {
            EntityType type = monster(added);
            if (type != null) {
                mobs.add(type);
            }
        }
        return mobs;
    }

    private List<Location> places(World mine, int x, int y, int z, int radius, int count) {
        int r = radius;
        int[][] offsets = {{-r, 0}, {r, 0}, {0, -r}, {0, r}, {-r, -r}, {-r, r}, {r, -r}, {r, r}, {-r + 1, 0},
            {r - 1, 0}, {0, -r + 1}, {0, r - 1}, {-2, -2}, {-2, 2}, {2, -2}, {2, 2}, {-2, 0}, {2, 0}, {0, -2}, {0, 2}};
        List<Location> found = new ArrayList<>();
        for (int[] offset : offsets) {
            for (int dy : new int[] {0, 1, -1, 2, -2}) {
                Block feet = mine.getBlockAt(x + offset[0], y + dy, z + offset[1]);
                Location at = feet.getLocation().add(0.5, 0, 0.5);
                if (!canStand(feet) || zones.contains(at)) {
                    continue;
                }
                if (found.stream().noneMatch(other -> other.distanceSquared(at) < 4)) {
                    found.add(at);
                }
                break;
            }
            if (found.size() == count) {
                break;
            }
        }
        return found;
    }

    static boolean canStand(Block feet) {
        return feet.isEmpty() && feet.getRelative(BlockFace.UP).isEmpty()
                && feet.getRelative(BlockFace.DOWN).getBlockData().isFaceSturdy(BlockFace.UP, BlockSupport.FULL);
    }

    /** One notice per ten seconds, not one per place. */
    private void notice(Location at) {
        if (Bukkit.getCurrentTick() - lastNotice >= 200) {
            lastNotice = Bukkit.getCurrentTick();
            at.getNearbyPlayers(14).forEach(player ->
                    player.sendPlainMessage("You hear movement deeper in the mineshaft."));
        }
    }

    private static long hash(String text) {
        long hash = 0xcbf29ce484222325L;
        for (int i = 0; i < text.length(); i++) {
            hash = (hash ^ text.charAt(i)) * 0x100000001b3L;
        }
        return hash;
    }

    // ---------------------------------------------------------------- what makes a monster the mine's

    /** Ties a monster to this run: it stays until somebody beats it, and is gone with the run. */
    Mob mark(Mob mob, String source, int layer, int level) {
        PersistentDataContainer data = mob.getPersistentDataContainer();
        data.set(RUN, PersistentDataType.LONG, run.seed());
        data.set(SOURCE, PersistentDataType.STRING, source);
        data.set(LAYER, PersistentDataType.INTEGER, layer);
        data.set(LEVEL, PersistentDataType.INTEGER, level);
        mob.setRemoveWhenFarAway(false);
        return mob;
    }

    private void level(Mob mob, int level) {
        mob.customName(Component.text("Lv. " + level + " ").append(Component.translatable(mob.getType()))
                .color(level <= 2 ? NamedTextColor.GRAY : level <= 5 ? NamedTextColor.YELLOW
                        : level <= 8 ? NamedTextColor.GOLD : NamedTextColor.RED));
        mob.setCustomNameVisible(true);
        strengthen(mob, Attribute.MAX_HEALTH, "health", level);
        strengthen(mob, Attribute.ATTACK_DAMAGE, "damage", level);
        strengthen(mob, Attribute.MOVEMENT_SPEED, "speed", level);
        mob.setHealth(mob.getAttribute(Attribute.MAX_HEALTH).getValue());
        if (mob instanceof PigZombie) {
            mob.getAttribute(Attribute.FOLLOW_RANGE).setBaseValue(PATROL_SIGHT);
        }
    }

    private void strengthen(Mob mob, Attribute attribute, String stat, int level) {
        AttributeInstance value = mob.getAttribute(attribute);
        double bonus = tuning.bonus(level, stat);
        if (value != null && bonus != 0) {
            value.addModifier(new AttributeModifier(new NamespacedKey("dawnmine", "level_" + stat), bonus,
                    AttributeModifier.Operation.ADD_SCALAR));
        }
    }

    @EventHandler
    public void onAdd(EntityAddToWorldEvent event) {
        Entity entity = event.getEntity();
        Long of = entity.getPersistentDataContainer().get(RUN, PersistentDataType.LONG);
        if (of == null) {
            return;
        }
        if (of == run.seed() && entity.getWorld().equals(run.world())) {
            alive.put(entity.getUniqueId(), entity.getPersistentDataContainer().get(LAYER, PersistentDataType.INTEGER));
        } else {
            Bukkit.getScheduler().runTask(plugin, entity::remove); // left over from an older run
        }
    }

    @EventHandler
    public void onRemove(EntityRemoveFromWorldEvent event) {
        alive.remove(event.getEntity().getUniqueId());
    }

    /** Zombified piglins keep the peace until they are hit. Here they fight like the rest of their patrol. */
    private void patrol() {
        for (UUID id : alive.keySet()) {
            if (Bukkit.getEntity(id) instanceof PigZombie mob) {
                Entity target = mob.getTarget();
                if (target != null && (!target.getWorld().equals(mob.getWorld())
                        || target.getLocation().distance(mob.getLocation()) > 2 * PATROL_SIGHT)) {
                    mob.setTarget(null);
                } else if (target == null) {
                    mob.getLocation().getNearbyPlayers(PATROL_SIGHT, player -> canBeHunted(player)
                                    && mob.hasLineOfSight(player)).stream()
                            .min(java.util.Comparator.comparingDouble(player ->
                                    player.getLocation().distanceSquared(mob.getLocation())))
                            .ifPresent(player -> {
                                mob.setAnger(400);
                                mob.setTarget(player);
                            });
                }
            }
        }
    }

    static boolean canBeHunted(Player player) {
        return !player.isDead() && (player.getGameMode() == GameMode.SURVIVAL
                || player.getGameMode() == GameMode.ADVENTURE);
    }

    // ---------------------------------------------------------------- death

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent event) {
        PersistentDataContainer data = event.getEntity().getPersistentDataContainer();
        if (!alive.containsKey(event.getEntity().getUniqueId())) {
            return;
        }
        int layer = data.get(LAYER, PersistentDataType.INTEGER);
        Random random = java.util.concurrent.ThreadLocalRandom.current();
        String drops = settings.word("mobDrops");
        Material ore = drops.equals("normal") ? null : Ores.drop(layer, random);
        if (ore != null) {
            if (drops.equals("ore")) {
                event.getDrops().clear();
            }
            event.getDrops().add(new ItemStack(ore, Math.min(ore.getMaxStackSize(),
                    1 + Math.min(3, data.get(LEVEL, PersistentDataType.INTEGER) / 3))));
        }
        Reward reward = rewards.get(layer);
        if (event.getDamageSource().getCausingEntity() instanceof Player player && !isForemans(event.getEntity())
                && !zones.contains(event.getEntity().getLocation()) && random.nextInt(10_000) < reward.chance()) {
            ItemStack item = new ItemStack(reward.item(), random.nextInt(reward.min(), reward.max() + 1));
            player.sendMessage(Component.text("Mine salvage: " + item.getAmount() + " ")
                    .append(Component.translatable(item)));
            give(player, item);
        }
    }

    static boolean isForemans(Entity entity) {
        String source = entity.getPersistentDataContainer().get(SOURCE, PersistentDataType.STRING);
        return source != null && source.startsWith("encounter:foreman");
    }

    /** Into the inventory; what does not fit falls at the player's feet. */
    static void give(Player player, ItemStack item) {
        player.getInventory().addItem(item).values()
                .forEach(left -> player.getWorld().dropItem(player.getLocation(), left));
    }

    List<String> describe() {
        List<String> lines = new ArrayList<>();
        for (int layer = 0; layer < layers.size(); layer++) {
            int of = layer;
            long woken = run.terrain().encounters.sites().stream()
                    .filter(site -> site.layer() == of && run.claimed(site.id())).count();
            long all = run.terrain().encounters.sites().stream().filter(site -> site.layer() == of).count();
            lines.add("  " + Rules.LAYERS.get(layer) + ": " + woken + " of " + all + " places woken, "
                    + alive.values().stream().filter(other -> other == of).count() + " monsters loaded");
        }
        return lines;
    }

    /** What the monsters of a layer are now, for the staff list. */
    Set<String> roster(int layer) {
        Set<String> names = new java.util.TreeSet<>();
        for (Group group : layers.get(layer).groups()) {
            withChanges(group.mobs(), Rules.LAYERS.get(layer)).forEach(type -> names.add(type.getKey().toString()));
        }
        return names;
    }
}
