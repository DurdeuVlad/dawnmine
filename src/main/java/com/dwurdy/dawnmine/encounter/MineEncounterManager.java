package com.dwurdy.dawnmine.encounter;

import com.mojang.logging.LogUtils;
import com.dwurdy.dawnmine.run.MineManager;
import com.dwurdy.dawnmine.run.MineRunData;
import com.dwurdy.dawnmine.run.MineRunData.MineEntityOrigin;
import com.dwurdy.dawnmine.topology.NodeFeature;
import com.dwurdy.dawnmine.topology.NodeKind;
import com.dwurdy.dawnmine.topology.TopoNode;
import com.dwurdy.dawnmine.topology.TopologyProfiles;
import com.dwurdy.dawnmine.config.DawnmineConfig;
import com.dwurdy.dawnmine.generation.OreCatalog;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import org.slf4j.Logger;

/** Run-owned encounter spawning, entity provenance, population caps, and cleanup. */
public final class MineEncounterManager {
    private static final double PATROL_SIGHT_BLOCKS = 20.0;
    private static final int PATROL_TARGET_PRIORITY = 2;
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String RUN_TAG = "dawnmineRunId";
    private static final String SOURCE_TAG = "dawnmineSourceId";
    private static final String REGION_TAG = "dawnmineRegion";
    private static final String ORIGIN_X_TAG = "dawnmineOriginX";
    private static final String ORIGIN_Y_TAG = "dawnmineOriginY";
    private static final String ORIGIN_Z_TAG = "dawnmineOriginZ";
    private static final ResourceLocation NATIVE_TERMITE_ID = new ResourceLocation(
            "born_in_chaos_v1:diamond_termite");
    private static final int MAX_SPAWN_DISTANCE_FROM_PLAYER_SQUARED = 14 * 14;
    private static boolean registered;

    private MineEncounterManager() { }

    public static synchronized void register() {
        if (!registered) {
            MinecraftForge.EVENT_BUS.register(new MineEncounterManager());
            registered = true;
        }
    }

    /** Called exactly after a topology room is completely generated (v1 audits and game tests still use it). */
    public static void onNodeGenerated(MinecraftServer server, TopoNode node) {
        // Checkpoints stay exempt: they are the deliberate safe rest points.
        if (node == null || node.has(NodeFeature.CHECKPOINT)) return;
        spawnSite(server, "node:" + node.id(), node.region(),
                new BlockPos(node.pos().x(), node.pos().y(), node.pos().z()),
                node.kind() == NodeKind.CAVERN ? 6 : 3);
    }

    /**
     * Spawns the encounter of one planned site once per run: picks the composition by seed and site id,
     * checks the population caps, finds standing places around {@code center} and claims the site.
     * Returns true when mobs were spawned. A site skipped for a full cap stays unclaimed and is retried.
     */
    public static boolean spawnSite(MinecraftServer server, String siteId, String regionId,
                                    BlockPos center, int radius) {
        ServerLevel mine = server.getLevel(MineManager.MINE_DIMENSION);
        if (mine == null) return false;
        MineManager manager = MineManager.get(server);
        MineRunData data = manager.data();
        synchronized (UNPLACEABLE) {
            if (!data.runId().equals(unplaceableRun)) {
                UNPLACEABLE.clear();
                RETRY.clear();
                unplaceableRun = data.runId();
            }
            if (UNPLACEABLE.contains(siteId)) return false;
            int[] retry = RETRY.get(siteId);
            if (retry != null && server.getTickCount() < retry[1]) return false;
        }
        // wait until the whole neighbourhood is loaded: a missing chunk is not a failure of the site
        if (!mine.hasChunkAt(center.offset(radius, 0, radius)) || !mine.hasChunkAt(center.offset(-radius, 0, -radius))
                || !mine.hasChunkAt(center.offset(radius, 0, -radius)) || !mine.hasChunkAt(center.offset(-radius, 0, radius))) {
            return false;
        }
        MineEncounterCatalog.Profile profile = MineEncounterCatalog.forProfile(
                TopologyProfiles.activeProfileId());
        if (profile == null) {
            LOGGER.error("[dawnmine] No encounter profile matches topology profile '{}'; skipping site {}.",
                    TopologyProfiles.activeProfileId(), siteId);
            return false;
        }
        MineEncounterCatalog.Region region = profile.region(regionId);
        if (region == null) {
            LOGGER.error("[dawnmine] Encounter profile '{}' has no region '{}'; skipping site {}.",
                    profile.id(), regionId, siteId);
            return false;
        }
        if (!manager.isOwned(mine, center) || data.hasClaimedEncounterSite(siteId)) {
            return false;
        }
        MineEncounterCatalog.Composition composition = selectComposition(
                data.seed(), siteId, region.compositions());
        if (composition == null) return false;
        List<SpawnRequest> requests = resolveRequests(mine, composition, regionId);
        if (requests == null) {
            markUnplaceable(server, siteId);
            return false;
        }
        int currentRegionPopulation = (int) data.mineEntities().stream()
                .filter(origin -> origin.runId().equals(data.runId()) && origin.region().equals(regionId))
                .count();
        int currentPopulation = (int) data.mineEntities().stream()
                .filter(origin -> origin.runId().equals(data.runId())).count();
        // Budget by what this server can actually spawn (base + whatever bonus entities resolve).
        if (currentRegionPopulation + requests.size() > region.populationCap()
                || currentPopulation + requests.size() > profile.totalPopulationCap()) {
            return false;
        }
        List<BlockPos> positions = findSpawnPositions(mine, manager, data, center, radius, requests.size());
        if (positions.size() != requests.size()) {
            LOGGER.warn("[dawnmine] No safe surface for encounter '{}' at {} in {}; site skipped.",
                    composition.id(), siteId, regionId);
            markUnplaceable(server, siteId);
            return false;
        }
        if (!data.claimEncounterSite(siteId)) return false;
        notifyNearbyPlayers(mine, center);

        int spawned = 0;
        for (int i = 0; i < requests.size(); i++) {
            SpawnRequest request = requests.get(i);
            BlockPos pos = positions.get(i);
            Entity entity = request.type().create(mine);
            if (!(entity instanceof Mob mob) || !(mob instanceof Enemy)) {
                LOGGER.error("[dawnmine] Encounter entity {} could not create a hostile mob; site {} claimed and skipped.",
                        request.id(), siteId);
                continue;
            }
            mob.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5,
                    stableYaw(data.seed(), siteId, i), 0.0F);
            mob.finalizeSpawn(mine, mine.getCurrentDifficultyAt(pos), MobSpawnType.EVENT, null, null);
            mob.setPersistenceRequired();
            mob.getPersistentData().putString(RUN_TAG, data.runId());
            mob.getPersistentData().putString(SOURCE_TAG, "encounter:" + composition.id() + ":" + siteId);
            mob.getPersistentData().putString(REGION_TAG, regionId);
            MobLevelScaling.apply(mob, composition.level());
            if (mine.noCollision(mob) && mine.addFreshEntity(mob)) {
                ResourceLocation entityId = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
                data.registerMineEntity(mob.getUUID(), entityId, mine.dimension(), pos,
                        mob.getPersistentData().getString(SOURCE_TAG), regionId);
                spawned++;
            } else {
                mob.discard();
            }
        }
        LOGGER.info("[dawnmine] Spawned {}/{} mobs for '{}' in {} ({}; tactic: {}; counterplay: {}).",
                spawned, requests.size(), composition.id(), regionId, siteId,
                composition.threat(), composition.counterplay());
        return spawned > 0;
    }

    private static long preparedSeed;
    private static int missingSites;
    private static int lastNoticeTick = -1000;
    /** Sites that can never be placed this run (no standing room, unresolvable mobs): not retried every second. */
    private static final java.util.Set<String> UNPLACEABLE = new java.util.HashSet<>();
    private static String unplaceableRun = "";

    private static final java.util.Map<String, int[]> RETRY = new java.util.HashMap<>(); // {failures, retryAtTick}
    private static final int RETRY_DELAY_TICKS = 600;
    private static final int MAX_FAILURES = 3;

    /** A structural failure: retried after a delay, given up for the run after {@link #MAX_FAILURES}. */
    private static void markUnplaceable(MinecraftServer server, String siteId) {
        synchronized (UNPLACEABLE) {
            if (siteId.startsWith("node:")) { // v1 callers ask once; their site was always final
                UNPLACEABLE.add(siteId);
                return;
            }
            int[] state = RETRY.computeIfAbsent(siteId, k -> new int[2]);
            state[0]++;
            state[1] = server.getTickCount() + RETRY_DELAY_TICKS;
            if (state[0] >= MAX_FAILURES) {
                UNPLACEABLE.add(siteId);
            }
        }
    }
    /** Players wake sites within this distance (blocks, x/z) and this height difference. */
    public static final int WAKE_RADIUS = 40;
    public static final int WAKE_HEIGHT = 12;
    /** Sites woken per second at most, so a crowd never spawns a whole region in one tick. */
    private static final int WAKE_PER_SECOND = 6;

    /** Once a second: wakes the unclaimed encounter sites near each player in the mine. */
    public static void wakeNearby(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) return;
        ServerLevel mine = server.getLevel(MineManager.MINE_DIMENSION);
        if (mine == null || mine.players().isEmpty()) return;
        MineRunData data = MineManager.get(server).data();
        if (data == null || data.status() != com.dwurdy.dawnmine.run.RunStatus.READY || data.seed() == 0) return;
        int shell = data.radiusChunks();
        com.dwurdy.dawnmine.cave.EncounterSites sites =
                com.dwurdy.dawnmine.generation.CaveTerrain.sitesIfReady(data.seed(), shell);
        if (sites == null) {
            if (preparedSeed != data.seed() || ++missingSites % 30 == 0) {
                preparedSeed = data.seed();
                com.dwurdy.dawnmine.generation.CaveTerrain.prepareAsync(data.seed(), shell); // cached: cheap to repeat
            }
            return;
        }
        missingSites = 0;
        int woken = 0;
        List<ServerPlayer> players = new ArrayList<>(mine.players());
        int start = (server.getTickCount() / 20) % players.size();
        for (int p = 0; p < players.size(); p++) {
            ServerPlayer player = players.get((start + p) % players.size());
            if (player.isSpectator()) continue;
            for (var site : sites.near(player.getBlockX(), player.getBlockZ(), WAKE_RADIUS)) {
                if (Math.abs(site.y() - player.getBlockY()) > WAKE_HEIGHT
                        || data.hasClaimedEncounterSite(site.id())) continue;
                BlockPos center = new BlockPos(site.x(), site.y(), site.z());
                if (spawnSite(server, site.id(), site.region(), center, site.kind().equals("patrol") ? 4 : 3)
                        && ++woken >= WAKE_PER_SECOND) {
                    return;
                }
            }
        }
    }

    /** Admin: wakes the unclaimed sites within the wake radius of a point, as if a player stood there. */
    public static int adminWake(MinecraftServer server, BlockPos at) {
        MineRunData data = MineManager.get(server).data();
        int shell = data.radiusChunks();
        var sites = com.dwurdy.dawnmine.generation.CaveTerrain.sitesIfReady(data.seed(), shell);
        if (sites == null) return 0;
        int woken = 0;
        for (var site : sites.near(at.getX(), at.getZ(), WAKE_RADIUS)) {
            if (Math.abs(site.y() - at.getY()) <= WAKE_HEIGHT && !data.hasClaimedEncounterSite(site.id())
                    && spawnSite(server, site.id(), site.region(),
                            new BlockPos(site.x(), site.y(), site.z()), site.kind().equals("patrol") ? 4 : 3)) {
                woken++;
            }
        }
        return woken;
    }

    /** Admin: planned sites and tracked mobs per region for the running run. */
    public static List<String> statusLines(MinecraftServer server) {
        MineRunData data = MineManager.get(server).data();
        int shell = data.radiusChunks();
        var sites = com.dwurdy.dawnmine.generation.CaveTerrain.sitesIfReady(data.seed(), shell);
        List<String> lines = new ArrayList<>();
        lines.add("Encounter sites planned: " + (sites == null ? "not ready" : String.valueOf(sites.sites().size())));
        for (String region : List.of("upper", "middle", "chaos", "nether")) {
            long mobs = data.mineEntities().stream()
                    .filter(o -> o.runId().equals(data.runId()) && o.region().equals(region)).count();
            long claimed = sites == null ? 0 : sites.sites().stream()
                    .filter(site -> site.region().equals(region) && data.hasClaimedEncounterSite(site.id())).count();
            lines.add(region + ": " + claimed + " site(s) woken, " + mobs + " tracked mob(s)");
        }
        return lines;
    }

    /** Validate the encounter data against the actual server registry at startup. */
    public static void validateEntityRegistry() {
        MineEncounterCatalog.Profile profile = MineEncounterCatalog.forProfile(
                TopologyProfiles.activeProfileId());
        if (profile == null) {
            LOGGER.error("[dawnmine] Encounter profile '{}' is missing; generated rooms will not spawn encounters.",
                    TopologyProfiles.activeProfileId());
            return;
        }
        List<ResourceLocation> missingBase = profile.regions().values().stream()
                .flatMap(region -> region.compositions().stream())
                .flatMap(composition -> composition.entities().stream())
                .map(MineEncounterCatalog.EntityCount::entityId)
                .distinct()
                .filter(id -> BuiltInRegistries.ENTITY_TYPE.getOptional(id).isEmpty())
                .toList();
        List<ResourceLocation> missingBonus = profile.regions().values().stream()
                .flatMap(region -> region.compositions().stream())
                .flatMap(composition -> composition.bonusEntities().stream())
                .map(MineEncounterCatalog.EntityCount::entityId)
                .distinct()
                .filter(id -> BuiltInRegistries.ENTITY_TYPE.getOptional(id).isEmpty())
                .toList();
        if (missingBase.isEmpty()) {
            LOGGER.info("[dawnmine] Encounter profile '{}' resolved all base entities against the runtime registry.",
                    profile.id());
        } else {
            LOGGER.error("[dawnmine] Encounter profile '{}' references unavailable BASE entities {}; those "
                    + "compositions will fail closed.", profile.id(), missingBase);
        }
        if (missingBonus.isEmpty()) {
            LOGGER.info("[dawnmine] Encounter profile '{}' resolved all bonus entities; optional packs are present.",
                    profile.id());
        } else {
            LOGGER.info("[dawnmine] Encounter profile '{}' is missing optional bonus entities {} (pack not "
                    + "installed); compositions will spawn without them.", profile.id(), missingBonus);
        }
    }

    /** Remove every currently loaded entity from an ending run before its state is replaced. */
    public static void cleanupRun(ServerLevel mine, MineRunData data, String runId) {
        if (mine == null || data == null || runId == null || runId.isBlank()) return;
        for (MineEntityOrigin origin : data.mineEntities()) {
            if (!origin.runId().equals(runId)) continue;
            Entity entity = mine.getEntity(origin.uuid());
            if (entity != null) entity.discard();
            data.unregisterMineEntity(origin.uuid());
        }
    }

    /** Mobs that vanilla keeps peaceful until they are hit (zombified piglins) fight like the rest of their
     * encounter. They notice players from closer than hostile mobs do, and since they also call
     * others from that distance, a fight stays one patrol instead of the whole cavern. Runs each time the mob
     * is loaded, because goals are not saved. */
    public static void attackOnSight(Mob mob) {
        if (!(mob instanceof NeutralMob)) return;
        var range = mob.getAttribute(Attributes.FOLLOW_RANGE);
        if (range != null) range.setBaseValue(PATROL_SIGHT_BLOCKS);
        mob.targetSelector.addGoal(PATROL_TARGET_PRIORITY,
                new NearestAttackableTargetGoal<>(mob, Player.class, true));
    }

    /** Capture native infected-ore summons and scheduled encounter mobs for bounded cleanup/rewards. */
    @SubscribeEvent
    public void onEntityJoinMine(EntityJoinLevelEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level)
                || !level.dimension().equals(MineManager.MINE_DIMENSION)
                || !(event.getEntity() instanceof Mob enemy) || !(enemy instanceof Enemy)) return;
        ResourceLocation entityId = BuiltInRegistries.ENTITY_TYPE.getKey(enemy.getType());
        String sourceId = enemy.getPersistentData().getString(SOURCE_TAG);
        boolean scheduledEncounter = sourceId.startsWith("encounter:");
        boolean nativeInfectedOreSummon = NATIVE_TERMITE_ID.equals(entityId);
        // Ordinary natural hostiles use vanilla despawn rules and never consume
        // the bounded mine-owned encounter registry. Only M4a encounters and
        // the known infected-ore summon participate in run cleanup/rewards.
        if (!scheduledEncounter && !nativeInfectedOreSummon) return;
        if (scheduledEncounter) attackOnSight(enemy);
        MineManager manager = MineManager.get(level.getServer());
        MineRunData data = manager.data();
        BlockPos pos = enemy.blockPosition();
        if (!manager.isOwned(level, pos)) return;
        String savedRun = enemy.getPersistentData().getString(RUN_TAG);
        if (!savedRun.isEmpty() && !savedRun.equals(data.runId())) {
            enemy.discard();
            return;
        }
        String region = enemy.getPersistentData().getString(REGION_TAG);
        if (region.isBlank()) region = regionAtY(pos.getY());
        if (sourceId.isBlank()) sourceId = "native_mine_spawn";
        MineEntityOrigin existing = data.mineEntity(enemy.getUUID());
        if (existing != null) {
            if (existing.runId().equals(data.runId()) && existing.entityType().equals(entityId)
                    && existing.dimension().equals(level.dimension())
                    && existing.sourceId().equals(sourceId) && existing.region().equals(region)) {
                if (scheduledEncounter) enemy.setPersistenceRequired();
                return;
            }
            LOGGER.error("[dawnmine] Tracked mine hostile {} returned with inconsistent run metadata; discarding it.",
                    enemy.getUUID());
            enemy.discard();
            return;
        }
        MineEncounterCatalog.Profile profile = MineEncounterCatalog.forProfile(
                TopologyProfiles.activeProfileId());
        MineEncounterCatalog.Region regionProfile = profile == null ? null : profile.region(region);
        String trackedRegion = region;
        long regionPopulation = data.mineEntities().stream()
                .filter(origin -> origin.runId().equals(data.runId()) && origin.region().equals(trackedRegion))
                .count();
        long minePopulation = data.mineEntities().stream()
                .filter(origin -> origin.runId().equals(data.runId())).count();
        if (regionProfile == null || regionPopulation >= regionProfile.populationCap()
                || minePopulation >= profile.totalPopulationCap()) {
            event.setCanceled(true);
            LOGGER.warn("[dawnmine] Rejected mine hostile {} in {} because the bounded encounter population is full.",
                    entityId, region);
            return;
        }
        BlockPos origin = pos;
        if (enemy.getPersistentData().contains(ORIGIN_X_TAG)
                && enemy.getPersistentData().contains(ORIGIN_Y_TAG)
                && enemy.getPersistentData().contains(ORIGIN_Z_TAG)) {
            origin = new BlockPos(enemy.getPersistentData().getInt(ORIGIN_X_TAG),
                    enemy.getPersistentData().getInt(ORIGIN_Y_TAG),
                    enemy.getPersistentData().getInt(ORIGIN_Z_TAG));
        } else {
            enemy.getPersistentData().putInt(ORIGIN_X_TAG, pos.getX());
            enemy.getPersistentData().putInt(ORIGIN_Y_TAG, pos.getY());
            enemy.getPersistentData().putInt(ORIGIN_Z_TAG, pos.getZ());
        }
        enemy.getPersistentData().putString(RUN_TAG, data.runId());
        enemy.getPersistentData().putString(SOURCE_TAG, sourceId);
        enemy.getPersistentData().putString(REGION_TAG, region);
        // Only scheduled encounters are kept persistent. Native infected-ore
        // termites keep their ordinary despawn behavior; their origin record
        // survives chunk unloads and is removed if they despawn.
        if (scheduledEncounter) enemy.setPersistenceRequired();
        if (entityId == null || !data.registerMineEntity(enemy.getUUID(), entityId,
                level.dimension(), origin, sourceId, region)) {
            LOGGER.error("[dawnmine] Could not track mine hostile {} at {} for run {}; discarding it.",
                    enemy.getType(), pos, data.runId());
            enemy.discard();
        }
    }

    @SubscribeEvent
    public void onTrackedMobDeath(LivingDeathEvent event) {
        Entity entity = event.getEntity();
        if (entity.level() instanceof ServerLevel level
                && level.dimension().equals(MineManager.MINE_DIMENSION)) {
            MineManager manager = MineManager.get(level.getServer());
            MineRunData data = manager.data();
            MineEntityOrigin origin = data.mineEntity(entity.getUUID());
            if (origin != null) {
                awardMineReward(level, entity, event.getSource().getEntity(), manager, data, origin);
                data.unregisterMineEntity(entity.getUUID());
            }
        }
    }

    /**
     * M12c: with mobDrops = "ore" a mine-tracked mob drops no native/vanilla loot at all - only ore
     * matching its region and level; with "both" it drops the ore as well as its own loot. The native infected-ore summon ({@link #NATIVE_TERMITE_ID}) is excluded,
     * same as {@link MobLevelScaling}: its own shard-drop behavior stays exactly as M4a left it.
     * This is deliberately separate from {@link #awardMineReward}'s rare "salvage" bonus (a
     * player-targeted chance roll into inventory): that stays unchanged and can still trigger on
     * top of this guaranteed ground drop - they are different mechanisms, not a double-award of
     * the same reward.
     */
    @SubscribeEvent
    public void onTrackedMobDrops(LivingDropsEvent event) {
        if (event.isCanceled() || !(event.getEntity().level() instanceof ServerLevel level)
                || !level.dimension().equals(MineManager.MINE_DIMENSION) || !DawnmineConfig.mobsDropOre()
                || !(event.getEntity() instanceof Mob mob) || !(mob instanceof Enemy)) return;
        // The mob's own tags are asked: its record is already closed by onTrackedMobDeath, which the game
        // calls first.
        MineRunData data = MineManager.get(level.getServer()).data();
        String region = mob.getPersistentData().getString(REGION_TAG);
        if (region.isEmpty() || !mob.getPersistentData().getString(RUN_TAG).equals(data.runId())) return;
        ResourceLocation entityId = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        if (NATIVE_TERMITE_ID.equals(entityId)) return;
        // Resolve the ore substitute fully before touching the event: if resolution fails (e.g. an
        // unknown region, or the ore catalog snapshot is still empty during a reload race), the
        // mob keeps its native drops rather than silently dropping nothing at all.
        if (!OreCatalog.Tier.isKnown(region)) return;
        OreCatalog.Tier tier = OreCatalog.Tier.valueOf(region.toUpperCase(Locale.ROOT));
        OreCatalog.Entry entry = OreCatalog.active().choose(tier, mob.getRandom());
        if (entry == null || entry.nativeDropItems().isEmpty()) return;
        ResourceLocation dropId = entry.nativeDropItems()
                .get(mob.getRandom().nextInt(entry.nativeDropItems().size()));
        var item = BuiltInRegistries.ITEM.getOptional(dropId).orElse(null);
        if (item == null) return;
        if (!DawnmineConfig.mobsDropTheirOwn()) event.getDrops().clear();
        int mobLevel = mob.getPersistentData().getInt(MobLevelScaling.LEVEL_TAG);
        int count = 1 + Math.min(3, mobLevel / 3);
        ItemStack stack = new ItemStack(item, Math.min(count, item.getDefaultInstance().getMaxStackSize()));
        ItemEntity drop = new ItemEntity(level, mob.getX(), mob.getY(), mob.getZ(), stack);
        event.getDrops().add(drop);
    }

    private static void awardMineReward(ServerLevel level, Entity entity, Entity attacker,
                                        MineManager manager, MineRunData data, MineEntityOrigin origin) {
        if (!(entity instanceof Mob mob) || !(mob instanceof Enemy)
                || !(attacker instanceof ServerPlayer player)) return;
        MineRewardCatalog.Reward reward = MineRewardCatalog.forTier(origin.region());
        BlockPos deathPos = entity.blockPosition();
        boolean owned = manager.isOwned(level, origin.pos()) && manager.isOwned(level, deathPos)
                && !data.isInSafeZone(level, deathPos);
        boolean configured = origin.sourceId().startsWith("encounter:")
                && isConfiguredEncounter(origin);
        if (!MineRewardRules.eligible(origin, data.runId(), level.dimension(), deathPos,
                owned, true, configured, reward)) return;
        // Claim before rolling/delivery: duplicate death callbacks cannot reroll
        // a failed chance or grant a second item. Claims persist for this run.
        if (!data.claimMineReward(entity.getUUID())) return;
        if (!MineRewardRules.rollSucceeded(reward.chanceBasisPoints(), level.getRandom().nextInt(10_000))) {
            LOGGER.debug("[dawnmine] Encounter {} in {} yielded no combat bonus (rate {}%).",
                    origin.sourceId(), origin.region(), reward.chancePercent());
            return;
        }
        int count = reward.minCount() + level.getRandom().nextInt(reward.maxCount() - reward.minCount() + 1);
        ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(reward.itemId()), count);
        player.getInventory().add(stack);
        if (!stack.isEmpty()) player.drop(stack.copy(), false);
        player.sendSystemMessage(Component.literal("Mine salvage: " + count + " ")
                .append(Component.translatable(BuiltInRegistries.ITEM.get(reward.itemId()).getDescriptionId())));
        LOGGER.info("[dawnmine] Combat reward player={} entity={} source={} tier={} item={} count={} chance={}% purpose={}",
                player.getGameProfile().getName(), entity.getUUID(), origin.sourceId(), origin.region(),
                reward.itemId(), count, reward.chancePercent(), reward.purpose());
    }

    private static boolean isConfiguredEncounter(MineEntityOrigin origin) {
        MineEncounterCatalog.Profile profile = MineEncounterCatalog.forProfile(
                TopologyProfiles.activeProfileId());
        MineEncounterCatalog.Region region = profile == null ? null : profile.region(origin.region());
        if (region == null) return false;
        return region.compositions().stream()
                .filter(composition -> origin.sourceId().startsWith("encounter:" + composition.id() + ":"))
                .flatMap(composition -> composition.entities().stream())
                .anyMatch(entityCount -> entityCount.entityId().equals(origin.entityType()));
    }

    @SubscribeEvent
    public void onTrackedMobLeaveLevel(EntityLeaveLevelEvent event) {
        Entity entity = event.getEntity();
        if (!(event.getLevel() instanceof ServerLevel level)
                || !level.dimension().equals(MineManager.MINE_DIMENSION)) return;
        MineRunData data = MineManager.get(level.getServer()).data();
        if (!data.isTrackedMineEntity(entity.getUUID())) return;
        Entity.RemovalReason reason = entity.getRemovalReason();
        if (reason == Entity.RemovalReason.UNLOADED_TO_CHUNK
                || reason == Entity.RemovalReason.UNLOADED_WITH_PLAYER) {
            // Woken-site mobs stay in their saved chunk but stop counting against the caps while unloaded;
            // they register again when the chunk loads (onEntityJoinMine), so the caps bound what is loaded.
            MineRunData.MineEntityOrigin origin = data.mineEntity(entity.getUUID());
            if (origin != null && origin.sourceId().contains(":site:")) {
                data.unregisterMineEntity(entity.getUUID());
            }
            return;
        }
        data.unregisterMineEntity(entity.getUUID());
    }

    public static boolean canResolveRequests(ServerLevel level, MineEncounterCatalog.Composition composition) {
        return resolveRequests(level, composition, null) != null;
    }

    /** M14b: {@code regionId} applies an admin's mob-roster overrides for that layer, if any -
     * null (the audit/validation caller above) means "no region, no overrides". A removed
     * entity is dropped from the base/bonus lists before resolution; an added entity is resolved
     * the same lenient way bonus entities already are (skipped, not failed, if unavailable). */
    private static List<SpawnRequest> resolveRequests(ServerLevel level,
            MineEncounterCatalog.Composition composition, String regionId) {
        java.util.Set<ResourceLocation> removed = regionId == null ? java.util.Set.of()
                : com.dwurdy.dawnmine.config.DawnmineOverrides.mobRemovals(regionId).stream()
                        .map(ResourceLocation::tryParse).filter(java.util.Objects::nonNull)
                        .collect(java.util.stream.Collectors.toSet());
        List<SpawnRequest> result = new ArrayList<>();
        for (MineEncounterCatalog.EntityCount entry : composition.entities()) {
            if (removed.contains(entry.entityId())) {
                continue;
            }
            List<SpawnRequest> resolved = resolveHostileEntries(level, entry, entry.count());
            if (resolved == null) {
                LOGGER.error("[dawnmine] Encounter '{}' requires base entity {}, which this server cannot "
                        + "spawn as a hostile mob; site skipped.", composition.id(), entry.entityId());
                return null;
            }
            result.addAll(resolved);
        }
        // Bonus entities (e.g. Born in Chaos) are additive extras: skip any that
        // this server can't resolve instead of failing the whole composition.
        for (MineEncounterCatalog.EntityCount entry : composition.bonusEntities()) {
            if (removed.contains(entry.entityId())) {
                continue;
            }
            List<SpawnRequest> resolved = resolveHostileEntries(level, entry, entry.count());
            if (resolved == null) continue;
            result.addAll(resolved);
        }
        if (regionId != null) {
            for (String added : com.dwurdy.dawnmine.config.DawnmineOverrides.mobAdds(regionId)) {
                ResourceLocation id = ResourceLocation.tryParse(added);
                if (id == null) continue;
                List<SpawnRequest> resolved = resolveHostileEntries(level,
                        new MineEncounterCatalog.EntityCount(id, 1), 1);
                if (resolved != null) result.addAll(resolved);
            }
        }
        return result;
    }

    private static List<SpawnRequest> resolveHostileEntries(ServerLevel level,
            MineEncounterCatalog.EntityCount entry, int count) {
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(entry.entityId()).orElse(null);
        if (type == null) return null;
        List<SpawnRequest> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Entity probe = type.create(level);
            if (!(probe instanceof Mob mob) || !(mob instanceof Enemy)) {
                if (probe != null) probe.discard();
                return null;
            }
            probe.discard();
            result.add(new SpawnRequest(type, entry.entityId()));
        }
        return result;
    }

    private static List<BlockPos> findSpawnPositions(ServerLevel mine, MineManager manager, MineRunData data,
                                                      BlockPos center, int radius, int count) {
        List<BlockPos> candidates = new ArrayList<>();
        int[][] offsets = {
                {-radius, 0}, {radius, 0}, {0, -radius}, {0, radius},
                {-radius, -radius}, {-radius, radius}, {radius, -radius}, {radius, radius},
                {-radius + 1, 0}, {radius - 1, 0}, {0, -radius + 1}, {0, radius - 1},
                {-2, -2}, {-2, 2}, {2, -2}, {2, 2}, {-2, 0}, {2, 0}, {0, -2}, {0, 2}
        };
        int[] heights = {0, 1, -1, 2, -2};
        for (int[] offset : offsets) {
            for (int dy : heights) {
                BlockPos pos = center.offset(offset[0], dy, offset[1]);
                if (!mine.hasChunkAt(pos) || !manager.isOwned(mine, pos)
                        || data.isInSafeZone(mine, pos) || data.isInSafeZone(mine, pos.above())) continue;
                BlockState floor = mine.getBlockState(pos.below());
                if (!floor.isFaceSturdy(mine, pos.below(), net.minecraft.core.Direction.UP)
                        || !mine.getBlockState(pos).isAir() || !mine.getBlockState(pos.above()).isAir()) continue;
                if (candidates.stream().anyMatch(other -> other.distSqr(pos) < 4.0)) break;
                candidates.add(pos);
                break;
            }
            if (candidates.size() >= count) break;
        }
        return candidates;
    }

    private static void notifyNearbyPlayers(ServerLevel mine, BlockPos center) {
        int now = mine.getServer().getTickCount();
        if (now - lastNoticeTick < 200) return; // one notice per ten seconds, not one per woken site
        lastNoticeTick = now;
        double x = center.getX() + 0.5;
        double y = center.getY();
        double z = center.getZ() + 0.5;
        for (Player player : mine.players()) {
            if (player.distanceToSqr(x, y, z) <= MAX_SPAWN_DISTANCE_FROM_PLAYER_SQUARED) {
                player.sendSystemMessage(Component.literal("You hear movement deeper in the mineshaft."));
            }
        }
    }

    private static MineEncounterCatalog.Composition selectComposition(long seed, String siteId,
            List<MineEncounterCatalog.Composition> compositions) {
        int totalWeight = compositions.stream().mapToInt(MineEncounterCatalog.Composition::weight).sum();
        if (totalWeight <= 0) return null;
        Random random = new Random(seed ^ stableHash(siteId));
        int choice = random.nextInt(totalWeight);
        for (MineEncounterCatalog.Composition composition : compositions) {
            choice -= composition.weight();
            if (choice < 0) return composition;
        }
        return compositions.get(compositions.size() - 1);
    }

    private static float stableYaw(long seed, String siteId, int index) {
        return new Random(seed ^ stableHash(siteId) ^ index).nextFloat() * 360.0F;
    }

    private static long stableHash(String text) {
        long hash = 0xcbf29ce484222325L;
        for (int i = 0; i < text.length(); i++) {
            hash ^= text.charAt(i);
            hash *= 0x100000001b3L;
        }
        return hash;
    }

    private static String regionAtY(int y) {
        String nearest = "chaos";
        int nearestDistance = Integer.MAX_VALUE;
        for (var region : TopologyProfiles.active().regions()) {
            int min = Math.min(region.topY(), region.bottomY());
            int max = Math.max(region.topY(), region.bottomY());
            if (y >= min && y <= max) return region.id();
            int distance = y < min ? min - y : y - max;
            if (distance < nearestDistance) {
                nearest = region.id();
                nearestDistance = distance;
            }
        }
        return nearest;
    }

    private record SpawnRequest(EntityType<?> type, ResourceLocation id) { }
}
