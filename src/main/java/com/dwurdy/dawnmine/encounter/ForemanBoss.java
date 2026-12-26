package com.dwurdy.dawnmine.encounter;

import com.dwurdy.dawnmine.cave.ForemanLair;
import com.dwurdy.dawnmine.config.DawnmineConfig;
import com.dwurdy.dawnmine.generation.CaveTerrain;
import com.dwurdy.dawnmine.generation.RunSeedNoiseLevelSource;
import com.dwurdy.dawnmine.run.MineManager;
import com.dwurdy.dawnmine.run.MineRunData;
import com.dwurdy.dawnmine.run.RunStatus;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import org.slf4j.Logger;

/**
 * The run's one boss. The Foreman waits in the widest cavern of the deepest layer, wakes when a
 * player comes near, and is beaten once per run for everybody. A vanilla mob with its own
 * attributes, boss bar and two readable moves, so clients need nothing installed:
 * <ul>
 *   <li>ground slam: the floor around him cracks for a second and a half, then hurts whoever still stands on it;</li>
 *   <li>at two thirds and one third of his health he calls the night shift.</li>
 * </ul>
 * He grows with the number of players who join the fight, and each of them gets their own loot.
 */
public final class ForemanBoss {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String CLAIM = "foreman:beaten";
    private static final String BOSS_TAG = "dawnmineForeman";
    private static final String SOURCE = "encounter:foreman:lair";
    private static final String REGION = "nether";
    private static final int LEVEL = 12;
    private static final ResourceKey<LootTable> LOOT = ResourceKey.create(Registries.LOOT_TABLE,
            ResourceLocation.fromNamespaceAndPath("dawnmine", "gameplay/foreman"));

    static final int WAKE_RADIUS = 28;
    static final int FIGHT_RADIUS = 48;
    /** He is put back in his cavern beyond this; also keeps him off checkpoint pads. */
    static final int LEASH = 32;
    static final int SLAM_RADIUS = 5;
    static final int SLAM_WINDUP_TICKS = 30;
    static final float SLAM_DAMAGE = 10;
    private static final int IDLE_LIMIT_TICKS = 600;

    private static final ResourceLocation DAMAGE_SETTING =
            ResourceLocation.fromNamespaceAndPath("dawnmine", "foreman_damage_percent");

    private static final Set<UUID> FIGHTERS = new HashSet<>();
    private static final ServerBossEvent BAR = new ServerBossEvent(Component.literal("The Foreman"),
            BossEvent.BossBarColor.YELLOW, BossEvent.BossBarOverlay.NOTCHED_6);
    private static UUID bossId;
    private static int shiftsCalled;
    private static int nextSlam;
    private static int slamLands;
    private static Vec3 slamCenter;
    private static int lastFightTick;

    private ForemanBoss() { }

    public static void register() {
        NeoForge.EVENT_BUS.register(new ForemanBoss());
    }

    /** Health for a fight with this many players. */
    static double healthFor(int fighters, int alone, int perExtraPlayer, int most) {
        return Math.min(most, alone + (double) perExtraPlayer * Math.max(0, fighters - 1));
    }

    private static double healthFor(int fighters) {
        return healthFor(fighters, DawnmineConfig.foremanHealth(), DawnmineConfig.foremanHealthPerPlayer(),
                DawnmineConfig.foremanMaxHealth());
    }

    /** How many times the night shift should have come at this share of health. */
    static int shiftsDue(float healthShare) {
        return healthShare <= 1 / 3f ? 2 : healthShare <= 2 / 3f ? 1 : 0;
    }

    private static ForemanLair lair(MinecraftServer server) {
        if (!DawnmineConfig.foremanBoss()) return null;
        MineRunData data = MineManager.get(server).data();
        ServerLevel mine = MineManager.get(server).mineLevel();
        if (mine == null || data.status() != RunStatus.READY || data.resetInProgress() || data.seed() == 0
                || data.legacyTerrainRun()
                || !(mine.getChunkSource().getGenerator() instanceof RunSeedNoiseLevelSource noise)) return null;
        return CaveTerrain.foremanLairIfReady(data.seed(), noise.shellRadiusChunks());
    }

    /** One sentence for players about today's boss, or nothing when there is none. */
    public static String whereabouts(MinecraftServer server) {
        ForemanLair lair = lair(server);
        if (lair == null) return "";
        return MineManager.get(server).data().hasClaimedEncounterSite(CLAIM)
                ? "The Foreman has been beaten in this run. He is back with the next run."
                : "The Foreman waits in the Nether Layer near x " + lair.x() + ", z " + lair.z()
                        + ". Bring friends.";
    }

    public static void tick(MinecraftServer server) {
        if (bossId == null && server.getTickCount() % 20 != 0) return;
        ServerLevel mine = MineManager.get(server).mineLevel();
        ForemanLair lair = mine == null || mine.players().isEmpty() && bossId == null ? null : lair(server);
        if (lair == null) {
            if (bossId != null) withdraw(mine);
            return;
        }
        Vec3 home = new Vec3(lair.x() + 0.5, lair.y(), lair.z() + 0.5);
        if (bossId == null) {
            if (!MineManager.get(server).data().hasClaimedEncounterSite(CLAIM)
                    && mine.getDifficulty() != Difficulty.PEACEFUL
                    && !fightersNear(mine, home, WAKE_RADIUS).isEmpty()) {
                wake(mine, home);
            }
            return;
        }
        if (!(mine.getEntity(bossId) instanceof Mob boss) || !boss.isAlive()) {
            withdraw(mine);
            return;
        }
        fight(mine, boss, home);
    }

    /** Living survival players around a point, on this layer. */
    private static List<ServerPlayer> fightersNear(ServerLevel mine, Vec3 at, int radius) {
        List<ServerPlayer> near = new ArrayList<>();
        for (ServerPlayer player : mine.players()) {
            if (player.isAlive() && !player.isSpectator() && Math.abs(player.getY() - at.y) <= 16
                    && player.position().distanceToSqr(at) <= (double) radius * radius) {
                near.add(player);
            }
        }
        return near;
    }

    private static void wake(ServerLevel mine, Vec3 home) {
        Mob boss = EntityType.WITHER_SKELETON.create(mine);
        if (boss == null) return;
        boss.moveTo(home.x, home.y, home.z, 0, 0);
        boss.finalizeSpawn(mine, mine.getCurrentDifficultyAt(BlockPos.containing(home)), MobSpawnType.EVENT, null);
        mark(boss, SOURCE);
        boss.getPersistentData().putBoolean(BOSS_TAG, true);
        boss.setCustomName(Component.literal("The Foreman").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        boss.setCustomNameVisible(true);
        boss.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.GOLDEN_HELMET));
        boss.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_PICKAXE));
        boss.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.LANTERN));
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            boss.setDropChance(slot, 0);
        }
        set(boss, Attributes.SCALE, 1.6);
        set(boss, Attributes.MAX_HEALTH, healthFor(1));
        set(boss, Attributes.KNOCKBACK_RESISTANCE, 0.9);
        set(boss, Attributes.FOLLOW_RANGE, FIGHT_RADIUS);
        set(boss, Attributes.MOVEMENT_SPEED, 0.29);
        AttributeInstance damage = boss.getAttribute(Attributes.ATTACK_DAMAGE);
        if (damage != null && DawnmineConfig.foremanDamagePercent() != 100) {
            damage.addPermanentModifier(new AttributeModifier(DAMAGE_SETTING,
                    DawnmineConfig.foremanDamagePercent() / 100.0 - 1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        boss.setHealth(boss.getMaxHealth());
        if (!mine.addFreshEntity(boss)) return;
        bossId = boss.getUUID();
        FIGHTERS.clear();
        shiftsCalled = 0;
        slamLands = 0;
        slamCenter = null;
        nextSlam = mine.getServer().getTickCount() + 100;
        lastFightTick = mine.getServer().getTickCount();
        mine.playSound(null, boss.blockPosition(), SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 0.6F, 1.3F);
        for (ServerPlayer player : fightersNear(mine, home, FIGHT_RADIUS)) {
            player.sendSystemMessage(Component.literal("The Foreman: \"This shift ends when I say so.\"")
                    .withStyle(ChatFormatting.GOLD));
        }
        LOGGER.info("[dawnmine] The Foreman woke at {}.", MineManager.describePos(boss.blockPosition()));
    }

    /** The tags that make a mob part of this run: tracked, cleaned up with it, dropping ore. */
    private static void mark(Mob mob, String source) {
        mob.setPersistenceRequired();
        mob.getPersistentData().putString("dawnmineRunId", MineManager.get(mob.getServer()).data().runId());
        mob.getPersistentData().putString("dawnmineSourceId", source);
        mob.getPersistentData().putString("dawnmineRegion", REGION);
        mob.getPersistentData().putInt(MobLevelScaling.LEVEL_TAG, LEVEL);
    }

    private static void set(Mob mob, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute,
                            double value) {
        AttributeInstance instance = mob.getAttribute(attribute);
        if (instance != null) instance.setBaseValue(value);
    }

    private static void fight(ServerLevel mine, Mob boss, Vec3 home) {
        int now = mine.getServer().getTickCount();
        if (now % 10 == 0) {
            List<ServerPlayer> near = fightersNear(mine, boss.position(), FIGHT_RADIUS);
            if (!near.isEmpty()) {
                lastFightTick = now;
            } else if (now - lastFightTick > IDLE_LIMIT_TICKS) {
                withdraw(mine);
                return;
            }
            for (ServerPlayer player : near) {
                if (FIGHTERS.add(player.getUUID()) && FIGHTERS.size() > 1) {
                    // One more pair of hands: he gains the difference, never loses damage already done.
                    double grown = healthFor(FIGHTERS.size());
                    double added = grown - boss.getMaxHealth();
                    if (added > 0) {
                        set(boss, Attributes.MAX_HEALTH, grown);
                        boss.heal((float) added);
                    }
                }
            }
            for (ServerPlayer shown : List.copyOf(BAR.getPlayers())) {
                if (!near.contains(shown)) BAR.removePlayer(shown);
            }
            near.forEach(BAR::addPlayer);
            if (boss.position().distanceToSqr(home) > LEASH * LEASH) {
                boss.teleportTo(home.x, home.y, home.z);
                boss.getNavigation().stop();
            }
            if (boss.getTarget() == null && !near.isEmpty()) {
                near.stream().filter(player -> !player.isCreative())
                        .min(java.util.Comparator.comparingDouble(boss::distanceToSqr)).ifPresent(boss::setTarget);
            }
        }
        float share = boss.getHealth() / boss.getMaxHealth();
        BAR.setProgress(Math.max(0, Math.min(1, share)));
        if (shiftsDue(share) > shiftsCalled) {
            shiftsCalled++;
            callNightShift(mine, boss);
        }
        slam(mine, boss, now, share);
    }

    private static void slam(ServerLevel mine, Mob boss, int now, float share) {
        if (slamCenter == null) {
            if (now < nextSlam || boss.getTarget() == null || boss.distanceToSqr(boss.getTarget()) > 64) return;
            slamCenter = boss.position();
            slamLands = now + SLAM_WINDUP_TICKS;
            boss.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, SLAM_WINDUP_TICKS, 6, false, false));
            mine.playSound(null, boss.blockPosition(), SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 1.5F, 0.7F);
            return;
        }
        if (now < slamLands) {
            if (now % 5 == 0) {
                BlockParticleOption cracks = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MAGMA_BLOCK.defaultBlockState());
                for (int i = 0; i < 24; i++) {
                    double angle = Math.PI * 2 * i / 24;
                    mine.sendParticles(cracks, slamCenter.x + Math.cos(angle) * SLAM_RADIUS, slamCenter.y + 0.2,
                            slamCenter.z + Math.sin(angle) * SLAM_RADIUS, 3, 0.1, 0.1, 0.1, 0);
                }
            }
            return;
        }
        mine.sendParticles(ParticleTypes.EXPLOSION, slamCenter.x, slamCenter.y + 0.5, slamCenter.z, 12, 2.5, 0.3, 2.5, 0);
        mine.playSound(null, BlockPos.containing(slamCenter), SoundEvents.GENERIC_EXPLODE.value(),
                SoundSource.HOSTILE, 1.2F, 0.8F);
        for (ServerPlayer player : fightersNear(mine, slamCenter, SLAM_RADIUS)) {
            if (Math.abs(player.getY() - slamCenter.y) <= 2.5
                    && player.hurt(mine.damageSources().mobAttack(boss),
                            SLAM_DAMAGE * DawnmineConfig.foremanDamagePercent() / 100)) {
                player.setDeltaMovement(player.getDeltaMovement().add(0, 0.7, 0));
                player.hurtMarked = true;
            }
        }
        slamCenter = null;
        nextSlam = now + (share <= 1 / 3f ? 90 : 160);
    }

    private static void callNightShift(ServerLevel mine, Mob boss) {
        if (DawnmineConfig.foremanCrew() == 0) return;
        int crew = Math.min(DawnmineConfig.foremanCrew(), 1 + FIGHTERS.size());
        int came = 0;
        for (int attempt = 0; attempt < crew * 8 && came < crew; attempt++) {
            BlockPos pos = boss.blockPosition().offset(boss.getRandom().nextInt(13) - 6, 0, boss.getRandom().nextInt(13) - 6);
            for (int dy = 2; dy >= -2; dy--) {
                BlockPos feet = pos.above(dy);
                if (!mine.getBlockState(feet.below()).isFaceSturdy(mine, feet.below(), net.minecraft.core.Direction.UP)
                        || !mine.getBlockState(feet).isAir() || !mine.getBlockState(feet.above()).isAir()) continue;
                Mob miner = EntityType.HUSK.create(mine);
                if (miner == null) return;
                miner.moveTo(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, 0, 0);
                miner.finalizeSpawn(mine, mine.getCurrentDifficultyAt(feet), MobSpawnType.EVENT, null);
                mark(miner, "encounter:foreman:crew");
                miner.setBaby(false);
                miner.setCustomName(Component.literal("Night Shift Miner").withStyle(ChatFormatting.YELLOW));
                miner.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
                miner.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.GOLDEN_PICKAXE));
                miner.setDropChance(EquipmentSlot.HEAD, 0);
                miner.setDropChance(EquipmentSlot.MAINHAND, 0);
                if (mine.noCollision(miner) && mine.addFreshEntity(miner)) {
                    miner.setTarget(boss.getTarget());
                    came++;
                } else {
                    miner.discard();
                }
                break;
            }
        }
        for (ServerPlayer player : fightersNear(mine, boss.position(), FIGHT_RADIUS)) {
            player.sendSystemMessage(Component.literal("The Foreman: \"Night shift! Get to work!\"")
                    .withStyle(ChatFormatting.GOLD));
        }
    }

    /** Nobody is fighting, or he is gone some other way: he waits in his cavern again, unhurt. */
    private static void withdraw(ServerLevel mine) {
        if (mine != null && bossId != null) {
            Entity boss = mine.getEntity(bossId);
            if (boss != null) boss.discard();
        }
        clear();
    }

    public static void clear() {
        bossId = null;
        FIGHTERS.clear();
        BAR.removeAllPlayers();
        slamCenter = null;
        shiftsCalled = 0;
    }

    /** A Foreman read from disk lost his fight when the chunk or the server stopped; the lair wakes a new one. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onJoin(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() && event.getEntity().getPersistentData().getBoolean(BOSS_TAG)
                && !event.getEntity().getUUID().equals(bossId)) {
            event.setCanceled(true);
        }
    }

    /** He is a wither skeleton, and those and piglins hunt each other. His fight is with the players. */
    @SubscribeEvent
    public void onTarget(LivingChangeTargetEvent event) {
        if (event.getNewAboutToBeSetTarget()
                instanceof Enemy && (isBoss(event.getEntity()) || isBoss(event.getNewAboutToBeSetTarget()))) {
            event.setCanceled(true);
        }
    }

    /** Stray arrows and fireballs of other monsters do not wear him down either. */
    @SubscribeEvent
    public void onHurt(LivingIncomingDamageEvent event) {
        if (isBoss(event.getEntity()) && event.getSource().getEntity() instanceof Enemy) {
            event.setCanceled(true);
        }
    }

    private static boolean isBoss(Entity entity) {
        return bossId != null && entity.getUUID().equals(bossId);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onDeath(LivingDeathEvent event) {
        if (!isBoss(event.getEntity())
                || !(event.getEntity().level() instanceof ServerLevel mine)) return;
        MineManager.get(mine.getServer()).data().claimEncounterSite(CLAIM);
        List<String> names = new ArrayList<>();
        for (ServerPlayer player : List.copyOf(mine.players())) {
            if (!FIGHTERS.contains(player.getUUID())) continue;
            names.add(player.getGameProfile().getName());
            reward(mine, player, event.getEntity());
        }
        LOGGER.info("[dawnmine] The Foreman was beaten by {}.", names);
        Component news = Component.literal("The Foreman is beaten" + (names.isEmpty() ? "" : " by "
                + String.join(", ", names)) + ". The mine is quiet until the next run.").withStyle(ChatFormatting.GOLD);
        for (ServerPlayer player : mine.players()) {
            player.sendSystemMessage(news);
        }
        clear();
    }

    private static void reward(ServerLevel mine, ServerPlayer player, Entity boss) {
        LootParams params = new LootParams.Builder(mine).withParameter(LootContextParams.ORIGIN, boss.position())
                .withParameter(LootContextParams.THIS_ENTITY, player).create(LootContextParamSets.GIFT);
        for (ItemStack stack : mine.getServer().reloadableRegistries().getLootTable(LOOT).getRandomItems(params)) {
            if (!player.isAlive() || !player.getInventory().add(stack)) {
                player.drop(stack, false);
            }
        }
        player.giveExperiencePoints(200);
        player.sendSystemMessage(Component.literal("Your share of the Foreman's stores is in your inventory."));
    }
}
