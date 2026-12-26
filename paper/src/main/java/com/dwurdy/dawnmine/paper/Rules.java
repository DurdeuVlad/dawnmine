package com.dwurdy.dawnmine.paper;

import com.dwurdy.dawnmine.protection.CombatPolicy;
import com.dwurdy.dawnmine.protection.CombatPolicy.CombatantKind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityBreakDoorEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffectTypeCategory;

/**
 * What players and monsters may do in the mine: the mod's {@code MineProtectionEvents}, with every rule that a
 * server owner may want otherwise read from {@link Settings}. Safe zones are never a setting.
 */
final class Rules implements Listener {
    private static final NamespacedKey FROM_SAFE_ZONE = new NamespacedKey("dawnmine", "from_safe_zone");
    private static final int FEEDBACK_TICKS = 40;
    static final List<String> LAYERS = List.of("upper", "middle", "chaos", "nether");

    private final MineRun run;
    private final SafeZones zones;
    private final DailyReset schedule;
    private final Settings settings;
    private final Map<UUID, Integer> lastDenial = new HashMap<>();
    /** The tick until which a fight with another player keeps somebody from travelling away. */
    private final Map<UUID, Integer> lockedUntil = new HashMap<>();

    Rules(MineRun run, SafeZones zones, DailyReset schedule, Settings settings) {
        this.run = run;
        this.zones = zones;
        this.schedule = schedule;
        this.settings = settings;
    }

    private boolean inMine(Block block) {
        return inMine(block.getWorld());
    }

    private boolean inMine(World world) {
        return world.getKey().equals(MineRun.MINE);
    }

    private static boolean mayBuild(Player player) {
        return player.getGameMode() == GameMode.CREATIVE && player.hasPermission(DawnminePlugin.ADMIN);
    }

    private void deny(Player player, String message) {
        int now = Bukkit.getCurrentTick();
        Integer last = lastDenial.get(player.getUniqueId());
        if (last == null || now - last >= FEEDBACK_TICKS) {
            lastDenial.put(player.getUniqueId(), now);
            player.sendPlainMessage(message);
        }
    }

    // ---------------------------------------------------------------- blocks

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!inMine(block) || mayBuild(event.getPlayer())) {
            return;
        }
        boolean ore = run.planned() && run.terrain().isOre(block.getType());
        if (zones.contains(block.getLocation()) || !ore && !listed("breakableBlocks", block.getType())) {
            event.setCancelled(true);
            deny(event.getPlayer(), "Only ores can be mined here.");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (!inMine(block) || mayBuild(event.getPlayer())) {
            return;
        }
        Material type = block.getType();
        if (type == Material.WALL_TORCH || type == Material.SOUL_WALL_TORCH) {
            event.setCancelled(true);
            deny(event.getPlayer(), "Torches go on the floor in the mine, not on walls.");
        } else if (!listed("placeableBlocks", type)) {
            event.setCancelled(true);
            List<String> allowed = settings.list("placeableBlocks");
            deny(event.getPlayer(), allowed.isEmpty() ? "Nothing can be placed in the mine."
                    : "Only these can be placed in the mine: "
                    + String.join(", ", allowed.stream().map(id -> id.replace("minecraft:", "").replace('_', ' ')).toList())
                    + ".");
        }
    }

    private boolean listed(String setting, Material type) {
        return settings.list(setting).contains(type.getKey().toString());
    }

    /** Tools that change a block (stripping, digging paths, tilling), and monsters that do. */
    @EventHandler(ignoreCancelled = true)
    public void onChange(EntityChangeBlockEvent event) {
        if (!inMine(event.getBlock()) || event.getEntity() instanceof FallingBlock) {
            return;
        }
        if (event.getEntity() instanceof Player player) {
            if (!mayBuild(player)) {
                event.setCancelled(true);
                deny(player, "Terrain cannot be modified with tools in the mine.");
            }
        } else if (keepsFromMobs(event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    private boolean keepsFromMobs(Location at) {
        return !settings.flag("mobsBreakBlocks") || zones.contains(at);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreakDoor(EntityBreakDoorEvent event) {
        if (inMine(event.getBlock()) && keepsFromMobs(event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    /** What a dead player dropped stays where it is. */
    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player) && inMine(event.getEntity().getWorld())
                && !settings.flag("mobsBreakBlocks")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHazardItem(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getItem() == null
                || !inMine(event.getClickedBlock()) || !isHazard(event.getItem().getType())
                || hazardsAllowed(event.getPlayer())) {
            return;
        }
        event.setUseItemInHand(Event.Result.DENY);
        deny(event.getPlayer(), "That item cannot alter or create hazards in the mine.");
    }

    private boolean hazardsAllowed(Player player) {
        return settings.flag("allowHazardItems") || mayBuild(player);
    }

    private static boolean isHazard(Material item) {
        String name = item.name();
        return name.endsWith("BUCKET") && item != Material.MILK_BUCKET || name.endsWith("_SPAWN_EGG")
                || name.endsWith("MINECART") || item == Material.FLINT_AND_STEEL || item == Material.FIRE_CHARGE
                || item == Material.END_CRYSTAL;
    }

    /** Buckets also work on a block that was clicked from farther away than the click itself reports. */
    @EventHandler(ignoreCancelled = true)
    public void onEmpty(PlayerBucketEmptyEvent event) {
        bucket(event.getPlayer(), event.getBlock(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFill(PlayerBucketFillEvent event) {
        bucket(event.getPlayer(), event.getBlock(), event);
    }

    private void bucket(Player player, Block block, Cancellable event) {
        if (inMine(block) && !hazardsAllowed(player)) {
            event.setCancelled(true);
            deny(player, "That item cannot alter or create hazards in the mine.");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplosion(EntityExplodeEvent event) {
        spare(event.getLocation().getWorld(), event.blockList());
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplosion(BlockExplodeEvent event) {
        spare(event.getBlock().getWorld(), event.blockList());
    }

    private void spare(World world, List<Block> blocks) {
        if (inMine(world)) {
            blocks.removeIf(block -> !settings.flag("explosionsBreakBlocks") || zones.contains(block.getLocation()));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPiston(BlockPistonExtendEvent event) {
        event.setCancelled(inMine(event.getBlock()));
    }

    @EventHandler(ignoreCancelled = true)
    public void onPiston(BlockPistonRetractEvent event) {
        event.setCancelled(inMine(event.getBlock()));
    }

    /** Lava and water that meet make no stone here. */
    @EventHandler(ignoreCancelled = true)
    public void onForm(BlockFormEvent event) {
        event.setCancelled(inMine(event.getBlock()));
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        event.setCancelled(inMine(event.getBlock()));
    }

    @EventHandler(ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        if (inMine(event.getBlock()) && (event.getPlayer() == null || !hazardsAllowed(event.getPlayer()))) {
            event.setCancelled(true);
        }
    }

    // ---------------------------------------------------------------- fights

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        List<Entity> sources = owners(event.getDamager());
        Entity cause = event.getDamageSource().getCausingEntity();
        if (cause != null) {
            sources.addAll(owners(cause));
        }
        judge(event, sources, event.getEntity());
    }

    @EventHandler(ignoreCancelled = true)
    public void onCombust(EntityCombustByEntityEvent event) {
        judge(event, owners(event.getCombuster()), event.getEntity());
    }

    /** Before the hit counts, so an arrow with a potion, or a fishing hook, does nothing either. */
    @EventHandler(ignoreCancelled = true)
    public void onHit(ProjectileHitEvent event) {
        if (event.getHitEntity() != null) {
            judge(event, owners(event.getEntity()), event.getHitEntity());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSplash(PotionSplashEvent event) {
        if (event.getPotion().getEffects().stream().noneMatch(effect -> isHarmful(effect.getType()))) {
            return;
        }
        for (LivingEntity target : List.copyOf(event.getAffectedEntities())) {
            if (blocked(owners(event.getPotion()), target)) {
                event.setIntensity(target, 0);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCloud(AreaEffectCloudApplyEvent event) {
        event.getAffectedEntities().removeIf(target -> blocked(owners(event.getEntity()), target));
    }

    /** Whatever else would weaken or hurt somebody in a safe zone. */
    @EventHandler(ignoreCancelled = true)
    public void onEffect(EntityPotionEffectEvent event) {
        boolean fromFight = switch (event.getCause()) {
            case ATTACK, ARROW, POTION_SPLASH, AREA_EFFECT_CLOUD, AXOLOTL, WARDEN, WITHER_ROSE, UNKNOWN -> true;
            default -> false;
        };
        if (fromFight && event.getNewEffect() != null && isHarmful(event.getNewEffect().getType())
                && kind(event.getEntity()) != CombatantKind.OTHER && zones.contains(event.getEntity().getLocation())) {
            event.setCancelled(true);
        }
    }

    private static boolean isHarmful(org.bukkit.potion.PotionEffectType type) {
        return type.getCategory() == PotionEffectTypeCategory.HARMFUL;
    }

    /** Remembers a shot fired out of a safe zone: it counts as fired from there wherever it lands. */
    @EventHandler(ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent event) {
        for (Entity source : owners(event.getEntity())) {
            if (source.getWorld().equals(event.getEntity().getWorld()) && zones.contains(source.getLocation())) {
                event.getEntity().getPersistentDataContainer().set(FROM_SAFE_ZONE, PersistentDataType.BOOLEAN, true);
                return;
            }
        }
    }

    private void judge(Cancellable event, List<Entity> sources, Entity target) {
        if (!blocked(sources, target)) {
            if (target instanceof Player hurt && first(sources, Player.class) instanceof Player attacker
                    && attacker != hurt && event instanceof EntityDamageByEntityEvent && inMine(hurt.getWorld())) {
                int until = Bukkit.getCurrentTick() + settings.number("pvpTravelLockSeconds") * 20;
                lockedUntil.put(hurt.getUniqueId(), until);
                lockedUntil.put(attacker.getUniqueId(), until);
            }
            return;
        }
        event.setCancelled(true);
        if (first(sources, Player.class) instanceof Player player) {
            boolean zone = zones.contains(target.getLocation()) || sources.stream().anyMatch(this::fromSafeZone);
            deny(player, zone ? "Combat is disabled in the safe zone and across its boundary."
                    : settings.pvpLayers().isEmpty() ? "Player combat is disabled in the Dawnmine."
                    : "Player combat is only allowed in: " + settings.shown(Settings.find("pvp")) + ".");
        }
    }

    private boolean blocked(List<Entity> sources, Entity target) {
        Player player = first(sources, Player.class);
        Entity attacker = player != null ? player : first(sources, Enemy.class);
        if (attacker == target) {
            return false; // an own arrow or pearl
        }
        CombatantKind from = attacker == null ? CombatantKind.OTHER : kind(attacker);
        CombatantKind to = kind(target);
        boolean shotFromZone = sources.stream().anyMatch(this::fromSafeZone);
        boolean targetSafe = zones.contains(target.getLocation());
        if (from == CombatantKind.OTHER && shotFromZone && to != CombatantKind.OTHER) {
            return true;
        }
        if (from == CombatantKind.PLAYER && to == CombatantKind.PLAYER) {
            return (shotFromZone || targetSafe) && (inMine(target.getWorld()) || inMine(attacker.getWorld()))
                    || !mayFight(attacker.getLocation()) || !mayFight(target.getLocation());
        }
        return CombatPolicy.shouldBlock(from, to, new CombatPolicy.Context(false, false, shotFromZone, targetSafe));
    }

    /** Players may fight each other here; outside the mine that is not this plugin's business. */
    private boolean mayFight(Location at) {
        if (!inMine(at.getWorld())) {
            return true;
        }
        List<String> layers = settings.pvpLayers();
        return layers.size() == LAYERS.size() || !layers.isEmpty() && run.planned() && layers.contains(LAYERS.get(
                run.terrain().stack.layerAt(at.getBlockX(), at.getBlockY(), at.getBlockZ())));
    }

    private boolean fromSafeZone(Entity source) {
        return source instanceof Projectile
                ? source.getPersistentDataContainer().has(FROM_SAFE_ZONE)
                : zones.contains(source.getLocation());
    }

    private static CombatantKind kind(Entity entity) {
        return entity instanceof Player ? CombatantKind.PLAYER
                : entity instanceof Enemy ? CombatantKind.HOSTILE : CombatantKind.OTHER;
    }

    private static <T> T first(List<Entity> entities, Class<T> type) {
        return entities.stream().filter(type::isInstance).map(type::cast).findFirst().orElse(null);
    }

    /** The entity, who shot or owns it, and so on. */
    private static List<Entity> owners(Entity source) {
        List<Entity> chain = new ArrayList<>();
        Entity current = source;
        while (current != null && chain.size() < 5 && !chain.contains(current)) {
            chain.add(current);
            Object owner = switch (current) {
                case Projectile projectile -> projectile.getShooter();
                case AreaEffectCloud cloud -> cloud.getSource();
                case TNTPrimed tnt -> tnt.getSource();
                case Tameable pet -> pet.getOwnerUniqueId() == null ? null : Bukkit.getEntity(pet.getOwnerUniqueId());
                default -> null;
            };
            current = owner instanceof Entity entity ? entity : null;
        }
        return chain;
    }

    /** Seconds this player still has to stay after a fight with another player, 0 when free to go. */
    int locked(Player player) {
        int left = lockedUntil.getOrDefault(player.getUniqueId(), 0) - Bukkit.getCurrentTick();
        return left <= 0 ? 0 : (left + 19) / 20;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastDenial.remove(event.getPlayer().getUniqueId());
    }

    // ---------------------------------------------------------------- monsters and death

    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent event) {
        if (event.getEntity() instanceof Enemy && zones.contains(event.getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        lockedUntil.remove(player.getUniqueId());
        if (inMine(player.getWorld())) {
            player.sendPlainMessage("You died in the Dawnmine at " + Travel.blockPos(player.getLocation())
                    + ". '/dawnmine enter' takes you back in, and checkpoints bring you closer. "
                    + "Whatever is left there is gone at the next reset, " + schedule.describe() + ".");
        }
    }
}
