package com.dwurdy.dawnmine.protection;

import com.mojang.logging.LogUtils;
import com.dwurdy.dawnmine.cave.CheckpointSites;
import com.dwurdy.dawnmine.command.Permissions;
import com.dwurdy.dawnmine.config.DawnmineConfig;
import com.dwurdy.dawnmine.generation.OreCatalog;
import com.dwurdy.dawnmine.run.MineManager;
import com.dwurdy.dawnmine.run.MineRunData;
import com.dwurdy.dawnmine.run.OwnedVolume;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MinecartItem;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityMobGriefingEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.living.LivingDestroyBlockEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.level.PistonEvent;
import net.minecraftforge.event.level.BlockEvent.FluidPlaceBlockEvent;
import net.minecraftforge.event.level.BlockEvent.BlockToolModificationEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.Event;
import org.slf4j.Logger;

/** Server-side interaction, terrain, and combat protections for the active Dawnmine. */
public final class MineProtectionEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long DENIAL_FEEDBACK_TICKS = 40;
    private static final long DENIAL_ENTRY_TTL_TICKS = 1200;
    private static final String SAFE_ZONE_LAUNCH_TAG = "dawnmineSafeZoneLaunch";
    private static final Map<FeedbackKey, Long> LAST_FEEDBACK = new ConcurrentHashMap<>();
    private static long lastFeedbackCleanupTick;
    /** Effects to take back, with what the target had before. Weak: a target that is gone needs nothing taken back. */
    private static final Map<LivingEntity, Map<MobEffect, Optional<MobEffectInstance>>> DENIED_EFFECTS =
            new WeakHashMap<>();

    private enum Action {
        BLOCK_BREAK,
        BLOCK_PLACE,
        TERRAIN_MODIFICATION,
        PLAYER_COMBAT
    }

    private record FeedbackKey(UUID player, Action action) { }

    private MineProtectionEvents() { }

    /** Register once during mod construction on the logical server event bus. */
    public static void register() {
        MinecraftForge.EVENT_BUS.register(new MineProtectionEvents());
    }

    @SubscribeEvent
    public void onPlayerBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Player player = event.getPlayer();
        if (!isOwnedMinePosition(level, event.getPos())) return;
        if (isStaffBuilder(player)) return;

        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(event.getState().getBlock());
        MineRunData data = MineManager.get(level.getServer()).data();
        // The caves write their veins straight into the chunk, without a record per block. No record is
        // needed: any ore outside the safe zones is the mine's own, or was put there by a player.
        boolean allowed = OreCatalog.active().entry(blockId).isPresent()
                && (data.isGeneratedMineOre(level, event.getPos(), blockId)
                        || !data.isInSafeZone(level, event.getPos()))
                || isLeftByAnotherMod(event.getState(), blockId)
                || BlockList.contains(DawnmineConfig.breakableBlocks(), event.getState())
                        && !isProtected(level, event.getPos());
        if (!allowed) {
            event.setCanceled(true);
            sendDenial(player, Action.BLOCK_BREAK, DawnmineConfig.breakableBlocks().isEmpty()
                    ? "Only ores can be mined here."
                    : "That block cannot be broken here.");
        }
    }

    /** Staff in creative mode may change anything. */
    private static boolean isStaffBuilder(Player player) {
        return player.isCreative() && player instanceof ServerPlayer serverPlayer && Permissions.isAdmin(serverPlayer);
    }

    /** The mine itself builds with vanilla blocks, so a block entity of another mod is a grave with somebody's things in it (or part of a mod's structure): it opens. */
    private static boolean isLeftByAnotherMod(BlockState state, ResourceLocation blockId) {
        return state.hasBlockEntity() && !blockId.getNamespace().equals("minecraft");
    }

    /** Tells a player who died in the mine where their things are and how long they stay. */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public void onPlayerDeathInMine(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !isMineWorld(player.level())) return;
        BlockPos pos = player.blockPosition();
        TravelLock.release(player);
        player.sendSystemMessage(Component.literal("You died in the Dawnmine at " + pos.getX() + " " + pos.getY()
                + " " + pos.getZ() + ". '/dawnmine enter' takes you back in, and checkpoints bring you closer. "
                + "Whatever is left there is gone at the next reset, "
                + com.dwurdy.dawnmine.run.MineDailyReset.get(player.getServer()).nextResetDescription() + "."));
    }

    @SubscribeEvent
    public void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !isOwnedMinePosition(level, event.getPos())) return;

        Entity entity = event.getEntity();
        if (!(entity instanceof Player player)) {
            if (entity == null || !DawnmineConfig.mobsBreakBlocks() || isProtected(level, event.getPos())) {
                event.setCanceled(true);
            }
            return;
        }
        if (isStaffBuilder(player)) return;

        BlockState placed = event.getPlacedBlock();
        boolean fire = placed.getBlock() instanceof BaseFireBlock && DawnmineConfig.allowHazardItems();
        if (!fire && !BlockList.contains(DawnmineConfig.placeableBlocks(), placed)) {
            event.setCanceled(true);
            sendDenial(player, Action.BLOCK_PLACE, DawnmineConfig.placeableBlocks().equals(DawnmineConfig.DEFAULT_PLACEABLE)
                    ? "Only ordinary/soul torches and ladders may be placed in the mine."
                    : "That block cannot be placed in the mine.");
            return;
        }
        boolean torch = placed.is(Blocks.TORCH) || placed.is(Blocks.SOUL_TORCH);
        boolean ladder = placed.is(Blocks.LADDER);
        if (torch) {
            BlockPos supportPos = event.getPos().below();
            boolean floorSupport = level.getBlockState(supportPos)
                    .isFaceSturdy(level, supportPos, Direction.UP);
            if (!floorSupport || !placed.canSurvive(level, event.getPos())) {
                event.setCanceled(true);
                sendDenial(player, Action.BLOCK_PLACE,
                        "Only ordinary or soul torches may be placed on the floor in the mine.");
            }
            return;
        }
        if (ladder) {
            // Players can't place blocks, so a generation gap can trap
            // them with no way out; a ladder against a solid wall is an
            // escape hatch, not a way to cheese mobs or wall off a route -
            // vanilla's own canSurvive already requires a real wall behind it.
            if (!placed.canSurvive(level, event.getPos())) {
                event.setCanceled(true);
                sendDenial(player, Action.BLOCK_PLACE,
                        "Ladders must be placed against a solid wall in the mine.");
            }
            return;
        }
        // Beds, doors and the like stand on more than one block.
        boolean touchesProtected = event instanceof BlockEvent.EntityMultiPlaceEvent multi
                ? multi.getReplacedBlockSnapshots().stream().anyMatch(spot -> isProtected(level, spot.getPos()))
                : isProtected(level, event.getPos());
        if (touchesProtected) {
            event.setCanceled(true);
            sendDenial(player, Action.BLOCK_PLACE,
                    "Only torches and ladders may be placed in the hub and at checkpoints.");
        }
    }

    @SubscribeEvent
    public void onToolModification(BlockToolModificationEvent event) {
        if (event.isSimulated() || !(event.getLevel() instanceof ServerLevel level)
                || !isOwnedMinePosition(level, event.getPos())
                || BlockList.contains(DawnmineConfig.breakableBlocks(), event.getState())
                        && !isProtected(level, event.getPos())) return;
        event.setCanceled(true);
        if (event.getPlayer() != null) {
            sendDenial(event.getPlayer(), Action.TERRAIN_MODIFICATION,
                    "Terrain cannot be modified with tools in the mine.");
        }
    }

    @SubscribeEvent
    public void onHazardItemUse(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        if (!(player.level() instanceof ServerLevel level)
                || !isOwnedMinePosition(level, event.getPos())
                || DawnmineConfig.allowHazardItems() && !isProtected(level, event.getPos())) return;
        Item item = event.getItemStack().getItem();
        boolean hazardousUse = item instanceof BucketItem || item instanceof SpawnEggItem
                || item instanceof MinecartItem || item == Items.FLINT_AND_STEEL
                || item == Items.FIRE_CHARGE || item == Items.END_CRYSTAL;
        if (hazardousUse) {
            event.setUseItem(Event.Result.DENY);
            sendDenial(player, Action.TERRAIN_MODIFICATION,
                    "That item cannot alter or create hazards in the mine.");
        }
    }

    /** A bucket is not used on the block that was clicked: the game sends a second click for the item
     * alone, which picks the place where it is looking. */
    @SubscribeEvent
    public void onBucketUse(PlayerInteractEvent.RightClickItem event) {
        if (!(event.getItemStack().getItem() instanceof BucketItem)
                || !(event.getEntity() instanceof ServerPlayer player)) return;
        ServerLevel level = player.serverLevel();
        boolean allowed = DawnmineConfig.allowHazardItems();
        if (!(player.pick(player.getBlockReach(), 1, true) instanceof BlockHitResult aim)
                || aim.getType() == HitResult.Type.MISS
                || java.util.stream.Stream.of(aim.getBlockPos(), aim.getBlockPos().relative(aim.getDirection()))
                        .noneMatch(pos -> isOwnedMinePosition(level, pos) && (!allowed || isProtected(level, pos)))) return;
        event.setCanceled(true);
        player.containerMenu.sendAllDataToRemote(); // the client has already emptied or filled it
        sendDenial(player, Action.TERRAIN_MODIFICATION, "That item cannot alter or create hazards in the mine.");
    }

    @SubscribeEvent
    public void onLivingDestroyBlock(LivingDestroyBlockEvent event) {
        if (event.getEntity().level() instanceof ServerLevel level
                && isOwnedMinePosition(level, event.getPos())
                && (!DawnmineConfig.mobsBreakBlocks() || isProtected(level, event.getPos()))) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onMobGriefing(EntityMobGriefingEvent event) {
        Entity entity = event.getEntity();
        if (!(entity.level() instanceof ServerLevel level)) return;
        // Creepers, fireballs and the wither ask here before their explosion breaks anything.
        boolean explodes = entity instanceof Creeper || entity instanceof Projectile || entity instanceof WitherBoss;
        boolean allowed = explodes ? DawnmineConfig.explosionsBreakBlocks() : DawnmineConfig.mobsBreakBlocks();
        if (!allowed && isOwnedMinePosition(level, entity.blockPosition())) {
            event.setResult(Event.Result.DENY);
        }
    }

    @SubscribeEvent
    public void onExplosion(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        boolean breaks = DawnmineConfig.explosionsBreakBlocks();
        event.getAffectedBlocks().removeIf(pos -> isOwnedMinePosition(level, pos)
                && (!breaks || isProtected(level, pos)));
    }

    @SubscribeEvent
    public void onPiston(PistonEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var resolver = event.getStructureHelper();
        if (resolver == null || !resolver.resolve()) return;
        List<BlockPos> affected = new ArrayList<>(resolver.getToPush());
        resolver.getToPush().forEach(pos -> affected.add(pos.relative(resolver.getPushDirection())));
        affected.addAll(resolver.getToDestroy());
        affected.add(event.getPos());
        affected.add(event.getFaceOffsetPos());
        boolean pistonsAllowed = BlockList.contains(DawnmineConfig.placeableBlocks(), level.getBlockState(event.getPos()));
        if (affected.stream().anyMatch(pos -> isOwnedMinePosition(level, pos)
                && (!pistonsAllowed || isProtected(level, pos)))) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onFluidPlace(FluidPlaceBlockEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        boolean allowed = DawnmineConfig.allowHazardItems();
        if (java.util.stream.Stream.of(event.getPos(), event.getLiquidPos())
                .anyMatch(pos -> isOwnedMinePosition(level, pos) && (!allowed || isProtected(level, pos)))) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onPlayerAttack(AttackEntityEvent event) {
        Entity target = event.getTarget();
        Player attacker = event.getEntity();
        if (!(target.level() instanceof ServerLevel level)) return;
        MineRunData data = dataIfRelevant(level, attacker.blockPosition(), target.blockPosition());
        if (data == null) return;
        CombatPolicy.Context context = context(data, level, List.of(attacker), target, false);
        if (CombatPolicy.shouldBlock(kind(attacker), kind(target), context)) {
            event.setCanceled(true);
            sendDenial(attacker, Action.PLAYER_COMBAT,
                    combatDenial(target, context));
        }
    }

    @SubscribeEvent
    public void onIncomingDamage(LivingAttackEvent event) {
        Entity target = event.getEntity();
        if (!(target.level() instanceof ServerLevel level)) return;
        List<Entity> sources = sourceEntities(event.getSource());
        MineRunData data = dataForEntities(level, sources, target);
        if (data == null) return;
        Entity attacker = classifySource(sources);
        boolean launchedInSafeZone = hasSafeZoneProjectileOrigin(sources);
        CombatPolicy.Context context = context(data, level, sources, target, launchedInSafeZone);
        if (isUnknownSafeZoneAttack(attacker, target, launchedInSafeZone)
                || CombatPolicy.shouldBlock(kind(attacker), kind(target), context)) {
            event.setCanceled(true);
            if (attacker instanceof Player player) {
                sendDenial(player, Action.PLAYER_COMBAT,
                        combatDenial(target, context));
            }
        }
    }

    /** Remembers real hits between players, for {@link TravelLock}. */
    @SubscribeEvent
    public void onDamageDealt(LivingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer target && isMineWorld(target.level())
                && classifySource(sourceEntities(event.getSource())) instanceof ServerPlayer attacker
                && attacker != target) {
            TravelLock.hit(attacker, target);
        }
    }

    /** Nothing harmful starts in a safe zone, wherever it comes from. */
    @SubscribeEvent
    public void onHarmfulEffect(MobEffectEvent.Applicable event) {
        Entity target = event.getEntity();
        if (event.getEffectInstance().getEffect().getCategory() != MobEffectCategory.HARMFUL
                || !(target.level() instanceof ServerLevel level)) return;
        MineRunData data = dataForTarget(level, target);
        if (data != null && CombatPolicy.shouldBlockUnattributedHarmfulEffect(kind(target),
                data.isInSafeZone(level, target.blockPosition()))) {
            event.setResult(Event.Result.DENY);
        }
    }

    /**
     * Players must not poison each other in the mine. Forge 1.20.1 names the source of an effect only here, where
     * it can no longer be refused, so a forbidden effect is noted and taken back before the target's next tick
     * lets it act ({@link #onLivingTick}).
     */
    @SubscribeEvent
    public void onHarmfulEffectAdded(MobEffectEvent.Added event) {
        Entity source = event.getEffectSource();
        LivingEntity target = event.getEntity();
        MobEffect effect = event.getEffectInstance().getEffect();
        if (source == null || effect.getCategory() != MobEffectCategory.HARMFUL
                || !(target.level() instanceof ServerLevel level)) return;
        List<Entity> sources = ownerChain(source);
        MineRunData data = dataForEntities(level, sources, target);
        if (data == null) return;
        Entity attacker = classifySource(sources);
        boolean launchedInSafeZone = hasSafeZoneProjectileOrigin(sources);
        CombatPolicy.Context context = context(data, level, sources, target, launchedInSafeZone);
        if (isUnknownSafeZoneAttack(attacker, target, launchedInSafeZone)
                || CombatPolicy.shouldBlock(kind(attacker), kind(target), context)) {
            MobEffectInstance before = event.getOldEffectInstance();
            Map<MobEffect, Optional<MobEffectInstance>> denied =
                    DENIED_EFFECTS.computeIfAbsent(target, ignored -> new HashMap<>());
            // The first one counts: a second splash in the same tick already finds the forbidden effect.
            // A copy, because Minecraft merges the new effect into the old object.
            denied.putIfAbsent(effect, Optional.ofNullable(before).map(MobEffectInstance::new));
            if (attacker instanceof Player player) {
                sendDenial(player, Action.PLAYER_COMBAT,
                        combatDenial(target, context));
            }
        }
    }

    /** Fires at the start of a living entity's tick, before its effects act. */
    @SubscribeEvent
    public void onLivingTick(LivingEvent.LivingTickEvent event) {
        if (DENIED_EFFECTS.isEmpty() || event.getEntity().level().isClientSide()) return;
        LivingEntity target = event.getEntity();
        Map<MobEffect, Optional<MobEffectInstance>> denied = DENIED_EFFECTS.remove(target);
        if (denied == null) return;
        denied.forEach((effect, before) -> {
            target.removeEffect(effect);
            before.ifPresent(target::addEffect);
        });
    }

    @SubscribeEvent
    public void onProjectileImpact(ProjectileImpactEvent event) {
        Projectile projectile = event.getProjectile();
        if (!(projectile.level() instanceof ServerLevel level)) return;
        boolean launchedInSafeZone = projectile.getPersistentData().getBoolean(SAFE_ZONE_LAUNCH_TAG);
        if (!(event.getRayTraceResult() instanceof EntityHitResult hit)) return;
        Entity target = hit.getEntity();
        Entity owner = projectile.getOwner();
        List<Entity> sources = ownerChain(projectile);
        MineRunData data = dataForEntities(level, sources, target);
        if (data == null) return;
        Entity attacker = classifySource(sources);
        CombatPolicy.Context context = context(data, level, sources, target, launchedInSafeZone);
        boolean unknownSafeZoneProjectile = launchedInSafeZone && kind(attacker) == CombatPolicy.CombatantKind.OTHER
                && (kind(target) == CombatPolicy.CombatantKind.PLAYER
                || kind(target) == CombatPolicy.CombatantKind.HOSTILE);
        if (unknownSafeZoneProjectile || CombatPolicy.shouldBlock(kind(attacker), kind(target), context)) {
            event.setCanceled(true);
            if (attacker instanceof Player player) {
                sendDenial(player, Action.PLAYER_COMBAT,
                        combatDenial(target, context));
            }
        }
    }

    @SubscribeEvent
    public void onProjectileJoin(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof Projectile projectile)
                || !(event.getLevel() instanceof ServerLevel level)
                || !isMineWorld(level) && !isOverworld(level)) return;
        if (event.loadedFromDisk() && projectile.getPersistentData().getBoolean(SAFE_ZONE_LAUNCH_TAG)) return;
        MineRunData currentData = MineManager.get(level.getServer()).data();
        if (!isMineWorld(level) && !currentData.hasSafeZonesInDimension(level.dimension())) return;
        List<Entity> sources = ownerChain(projectile);
        MineRunData data = dataForEntities(level, sources, projectile);
        if (data == null) return;
        boolean launchedInSafeZone = sources.stream().anyMatch(source -> source.level() == level
                && data.isInSafeZone(level, source.blockPosition()));
        if (launchedInSafeZone) {
            projectile.getPersistentData().putBoolean(SAFE_ZONE_LAUNCH_TAG, true);
        }
    }

    /** Hostile entities loaded or spawned inside an active safe zone never join the world. */
    @SubscribeEvent
    public void onHostileJoinSafeZone(EntityJoinLevelEvent event) {
        Entity hostile = event.getEntity();
        if (!(hostile instanceof Enemy)
                || !(event.getLevel() instanceof ServerLevel level)
                || !isMineWorld(level) && !isOverworld(level)) return;
        MineRunData data = MineManager.get(level.getServer()).data();
        if (isOverworld(level) && !data.hasSafeZonesInDimension(level.dimension())) return;
        if (intersectsSafeZone(data, level, hostile)) {
            event.setCanceled(true);
        }
    }

    /** Also removes hostiles that walk or teleport into a zone after joining. */
    @SubscribeEvent
    public void onHostileTickInSafeZone(LivingEvent.LivingTickEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof Enemy)
                || !(entity.level() instanceof ServerLevel level)
                || !isMineWorld(level) && !isOverworld(level)) return;
        MineRunData data = MineManager.get(level.getServer()).data();
        if (isOverworld(level) && !data.hasSafeZonesInDimension(level.dimension())) return;
        if (intersectsSafeZone(data, level, entity)) {
            entity.discard();
        }
    }

    private static boolean intersectsSafeZone(MineRunData data, ServerLevel level, Entity entity) {
        AABB bounds = entity.getBoundingBox();
        if (isOverworld(level)) {
            MineRunData.SafeZone exitZone = data.safeZone(MineRunData.surfaceExitSafeZoneId());
            return exitZone != null && intersects(bounds, exitZone.volume());
        }
        String activeRunId = data.runId();
        return data.safeZones().stream()
                .filter(zone -> zone.runId().equals(activeRunId)
                        && zone.volume().dimension().equals(level.dimension()))
                .map(MineRunData.SafeZone::volume)
                .anyMatch(volume -> intersects(bounds, volume));
    }

    private static boolean intersects(AABB bounds, com.dwurdy.dawnmine.run.OwnedVolume volume) {
        return bounds.maxX > volume.min().getX()
                && bounds.minX < volume.max().getX() + 1.0
                && bounds.maxY > volume.min().getY()
                && bounds.minY < volume.max().getY() + 1.0
                && bounds.maxZ > volume.min().getZ()
                && bounds.minZ < volume.max().getZ() + 1.0;
    }

    private static boolean hasSafeZoneProjectileOrigin(List<Entity> sources) {
        return sources.stream().filter(Projectile.class::isInstance).map(Projectile.class::cast)
                .anyMatch(projectile -> projectile.getPersistentData().getBoolean(SAFE_ZONE_LAUNCH_TAG));
    }

    private static boolean isUnknownSafeZoneAttack(Entity attacker, Entity target, boolean launchedInSafeZone) {
        return launchedInSafeZone && kind(attacker) == CombatPolicy.CombatantKind.OTHER
                && (kind(target) == CombatPolicy.CombatantKind.PLAYER
                || kind(target) == CombatPolicy.CombatantKind.HOSTILE);
    }

    private static CombatPolicy.Context context(MineRunData data, ServerLevel level,
                                                List<Entity> attackerEntities, Entity target,
                                                boolean attackerWasInSafeZone) {
        boolean attackerInMine = attackerEntities.stream().filter(entity -> entity.level() == level)
                .anyMatch(entity -> isMinePvPEndpoint(data, level, entity.blockPosition()));
        boolean targetInMine = isMinePvPEndpoint(data, level, target.blockPosition());
        boolean attackerInSafeZone = attackerWasInSafeZone || attackerEntities.stream()
                .filter(entity -> entity.level() == level)
                .anyMatch(entity -> data.isInSafeZone(level, entity.blockPosition()));
        boolean targetInSafeZone = data.isInSafeZone(level, target.blockPosition());
        PvpRule rule = DawnmineConfig.pvp();
        boolean pvpAllowed = java.util.stream.Stream.concat(attackerEntities.stream(), java.util.stream.Stream.of(target))
                .filter(entity -> entity.level() == level)
                .allMatch(entity -> rule.allowsAt(entity.getBlockY()));
        return new CombatPolicy.Context(attackerInMine, targetInMine, attackerInSafeZone, targetInSafeZone, pvpAllowed);
    }

    private static String combatDenial(Entity target, CombatPolicy.Context context) {
        if (kind(target) == CombatPolicy.CombatantKind.PLAYER && !context.pvpAllowed()
                && (context.attackerInMine() || context.targetInMine())) {
            PvpRule rule = DawnmineConfig.pvp();
            return rule.equals(PvpRule.OFF) ? "Player combat is disabled in the Dawnmine."
                    : "Players can fight each other only in these layers: " + rule.layerNames() + ".";
        }
        return "Combat is disabled in the safe zone and across its boundary.";
    }

    /** The hub, and every checkpoint pad of the run whether somebody has found it or not. */
    private static boolean isProtected(ServerLevel level, BlockPos pos) {
        MineManager manager = MineManager.get(level.getServer());
        if (manager.data().isInSafeZone(level, pos)) return true;
        CheckpointSites pads = manager.plannedCheckpoints();
        return pads != null && pads.padAt(pos.getX(), pos.getY(), pos.getZ()) != null;
    }

    private static CombatPolicy.CombatantKind kind(Entity entity) {
        if (entity instanceof Player) return CombatPolicy.CombatantKind.PLAYER;
        if (entity instanceof Enemy) return CombatPolicy.CombatantKind.HOSTILE;
        return CombatPolicy.CombatantKind.OTHER;
    }

    private static Entity classifySource(List<Entity> sources) {
        for (Entity entity : sources) {
            if (entity instanceof Player) return entity;
        }
        for (Entity entity : sources) {
            if (entity instanceof Enemy) return entity;
        }
        return sources.isEmpty() ? null : sources.get(0);
    }

    private static List<Entity> sourceEntities(DamageSource source) {
        List<Entity> sources = new ArrayList<>();
        if (source.getEntity() != null) sources.addAll(ownerChain(source.getEntity()));
        if (source.getDirectEntity() != null) sources.addAll(ownerChain(source.getDirectEntity()));
        return sources.stream().distinct().toList();
    }

    private static List<Entity> ownerChain(Entity source) {
        List<Entity> chain = new ArrayList<>();
        Entity current = source;
        for (int i = 0; current != null && i < 5 && !chain.contains(current); i++) {
            chain.add(current);
            Entity owner = null;
            if (current instanceof Projectile projectile) {
                owner = projectile.getOwner();
            } else if (current instanceof OwnableEntity ownable) {
                owner = ownable.getOwner();
            } else if (current instanceof AreaEffectCloud cloud) {
                owner = cloud.getOwner();
            }
            current = owner;
        }
        return chain;
    }

    private static MineRunData dataForEntities(ServerLevel level, List<Entity> attackers, Entity target) {
        if (target.level() != level || !isMineWorld(level) && !isOverworld(level)) return null;
        MineRunData data = MineManager.get(level.getServer()).data();
        boolean inside = isMinePvPEndpoint(data, level, target.blockPosition())
                || attackers.stream().filter(entity -> entity.level() == level)
                .anyMatch(entity -> isMinePvPEndpoint(data, level, entity.blockPosition()))
                || isSafeZoneEndpoint(data, level, target.blockPosition())
                || attackers.stream().filter(entity -> entity.level() == level)
                .anyMatch(entity -> isSafeZoneEndpoint(data, level, entity.blockPosition()));
        return inside ? data : null;
    }

    private static MineRunData dataForTarget(ServerLevel level, Entity target) {
        if (target.level() != level || !isMineWorld(level) && !isOverworld(level)) return null;
        MineRunData data = MineManager.get(level.getServer()).data();
        return isSafeZoneEndpoint(data, level, target.blockPosition()) ? data : null;
    }

    private static MineRunData dataIfRelevant(ServerLevel level, BlockPos attacker, BlockPos target) {
        if (!isMineWorld(level) && !isOverworld(level)) return null;
        MineRunData data = MineManager.get(level.getServer()).data();
        return isMinePvPEndpoint(data, level, attacker) || isMinePvPEndpoint(data, level, target)
                || isSafeZoneEndpoint(data, level, attacker) || isSafeZoneEndpoint(data, level, target)
                ? data : null;
    }

    private static boolean isMineWorld(Level level) {
        return level.dimension().equals(MineManager.MINE_DIMENSION);
    }

    private static boolean isOverworld(Level level) {
        return level.dimension().equals(Level.OVERWORLD);
    }

    private static boolean isOwnedMinePosition(ServerLevel level, BlockPos pos) {
        if (!isMineWorld(level)) return false;
        MineRunData data = MineManager.get(level.getServer()).data();
        return data.ownedVolumes().stream().anyMatch(volume -> volume.contains(level, pos));
    }

    private static boolean isMinePvPEndpoint(MineRunData data, ServerLevel level, BlockPos pos) {
        return isMineWorld(level) && data.ownedVolumes().stream().anyMatch(volume -> volume.contains(level, pos));
    }

    private static boolean isSafeZoneEndpoint(MineRunData data, ServerLevel level, BlockPos pos) {
        return data.isInSafeZone(level, pos);
    }

    private static void sendDenial(Player player, Action action, String message) {
        if (!(player instanceof ServerPlayer serverPlayer)) return;
        long tick = serverPlayer.serverLevel().getGameTime();
        FeedbackKey key = new FeedbackKey(player.getUUID(), action);
        Long previous = LAST_FEEDBACK.put(key, tick);
        if (previous != null && tick - previous < DENIAL_FEEDBACK_TICKS) {
            LAST_FEEDBACK.put(key, previous);
            return;
        }
        if (tick - lastFeedbackCleanupTick > DENIAL_ENTRY_TTL_TICKS) {
            LAST_FEEDBACK.entrySet().removeIf(entry -> tick - entry.getValue() > DENIAL_ENTRY_TTL_TICKS);
            lastFeedbackCleanupTick = tick;
        }
        serverPlayer.sendSystemMessage(Component.literal(message));
    }
}
