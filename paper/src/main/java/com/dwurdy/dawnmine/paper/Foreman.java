package com.dwurdy.dawnmine.paper;

import com.dwurdy.dawnmine.cave.ForemanLair;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Husk;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.LootContext;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

/**
 * The run's one boss, as in the mod: he waits in the widest cavern of the deepest layer, wakes when a player comes
 * near, slams the ground, calls the night shift at two thirds and one third of his health, grows with the number
 * of players, and is beaten once per run for everybody. Each of them gets their own loot.
 */
final class Foreman implements Listener {
    private static final String BEATEN = "foreman:beaten";
    private static final int NETHER = 3;
    private static final int LEVEL = 12;
    private static final int WAKE_RADIUS = 28;
    private static final int FIGHT_RADIUS = 48;
    /** He is put back in his cavern beyond this; also keeps him off checkpoint pads. */
    private static final int LEASH = 32;
    private static final int SLAM_RADIUS = 5;
    private static final int SLAM_WINDUP_TICKS = 30;
    private static final double SLAM_DAMAGE = 10;
    private static final int IDLE_LIMIT_TICKS = 600;

    private final MineRun run;
    private final Encounters encounters;
    private final Settings settings;
    private final BossBar bar = BossBar.bossBar(Component.text("The Foreman"), 1, BossBar.Color.YELLOW,
            BossBar.Overlay.NOTCHED_6);
    private final Set<UUID> fighters = new HashSet<>();
    private final Set<Player> watching = new HashSet<>();
    private final Random random = new Random();
    private Mob boss;
    private int shiftsCalled;
    private int nextSlam;
    private int slamLands;
    private Location slamCenter;
    private int lastFightTick;

    Foreman(MineRun run, Encounters encounters, Settings settings) {
        this.run = run;
        this.encounters = encounters;
        this.settings = settings;
    }

    private Location home() {
        ForemanLair lair = settings.flag("foremanBoss") && run.open() ? run.terrain().lair : null;
        return lair == null ? null : new Location(run.world(), lair.x() + 0.5, lair.y(), lair.z() + 0.5);
    }

    /** One sentence for players about this run's boss, or "" when there is none. */
    String whereabouts() {
        Location home = home();
        return home == null ? "" : run.claimed(BEATEN)
                ? "The Foreman has been beaten in this run. He is back with the next run."
                : "The Foreman waits in the Nether Layer near x " + home.getBlockX() + ", z " + home.getBlockZ()
                + ". Bring friends.";
    }

    private double healthFor(int players) {
        return Math.min(settings.number("foremanMaxHealth"), settings.number("foremanHealth")
                + settings.number("foremanHealthPerPlayer") * Math.max(0, players - 1));
    }

    /** Every tick. */
    void tick() {
        int now = Bukkit.getCurrentTick();
        if (boss == null && now % 20 != 0) {
            return;
        }
        Location home = home();
        if (boss == null) {
            if (home != null && !run.claimed(BEATEN) && run.world().getDifficulty() != Difficulty.PEACEFUL
                    && !fightersNear(home, WAKE_RADIUS).isEmpty()) {
                wake(home, now);
            }
        } else if (home == null || !boss.isValid()) {
            withdraw();
        } else {
            fight(home, now);
        }
    }

    private static List<Player> fightersNear(Location at, int radius) {
        return at.getWorld().getPlayers().stream().filter(player -> !player.isDead()
                && player.getGameMode() != GameMode.SPECTATOR && Math.abs(player.getY() - at.getY()) <= 16
                && player.getLocation().distanceSquared(at) <= radius * radius).toList();
    }

    private void wake(Location home, int now) {
        double strength = settings.number("foremanDamagePercent") / 100.0;
        boss = home.getWorld().spawn(home, WitherSkeleton.class, CreatureSpawnEvent.SpawnReason.CUSTOM, fresh -> {
            encounters.mark(fresh, "encounter:foreman:lair", NETHER, LEVEL);
            fresh.setPersistent(false); // a fight that a restart or an unload ends begins again
            fresh.customName(Component.text("The Foreman", NamedTextColor.GOLD, TextDecoration.BOLD));
            fresh.setCustomNameVisible(true);
            wear(fresh, EquipmentSlot.HEAD, Material.GOLDEN_HELMET);
            wear(fresh, EquipmentSlot.HAND, Material.NETHERITE_PICKAXE);
            wear(fresh, EquipmentSlot.OFF_HAND, Material.LANTERN);
            set(fresh, Attribute.SCALE, 1.6);
            set(fresh, Attribute.MAX_HEALTH, healthFor(1));
            set(fresh, Attribute.KNOCKBACK_RESISTANCE, 0.9);
            set(fresh, Attribute.FOLLOW_RANGE, FIGHT_RADIUS);
            set(fresh, Attribute.MOVEMENT_SPEED, 0.29);
            // Scales the whole hit, the pickaxe included.
            fresh.getAttribute(Attribute.ATTACK_DAMAGE).addModifier(new org.bukkit.attribute.AttributeModifier(
                    new NamespacedKey("dawnmine", "foreman_damage"), strength - 1,
                    org.bukkit.attribute.AttributeModifier.Operation.MULTIPLY_SCALAR_1));
            fresh.setHealth(healthFor(1));
        });
        if (!boss.isValid()) {
            boss = null; // another plugin stops monsters from appearing
            return;
        }
        fighters.clear();
        shiftsCalled = 0;
        slamCenter = null;
        nextSlam = now + 100;
        lastFightTick = now;
        home.getWorld().playSound(home, Sound.ENTITY_WITHER_SPAWN, SoundCategory.HOSTILE, 0.6F, 1.3F);
        say(fightersNear(home, FIGHT_RADIUS), "The Foreman: \"This shift ends when I say so.\"");
    }

    private static void wear(Mob mob, EquipmentSlot slot, Material item) {
        mob.getEquipment().setItem(slot, new ItemStack(item));
        mob.getEquipment().setDropChance(slot, 0);
    }

    private static void set(Mob mob, Attribute attribute, double value) {
        mob.getAttribute(attribute).setBaseValue(value);
    }

    private static void say(List<Player> players, String text) {
        players.forEach(player -> player.sendMessage(Component.text(text, NamedTextColor.GOLD)));
    }

    private void fight(Location home, int now) {
        if (now % 10 == 0) {
            List<Player> near = fightersNear(boss.getLocation(), FIGHT_RADIUS);
            if (!near.isEmpty()) {
                lastFightTick = now;
            } else if (now - lastFightTick > IDLE_LIMIT_TICKS) {
                withdraw();
                return;
            }
            for (Player player : near) {
                if (fighters.add(player.getUniqueId()) && fighters.size() > 1) {
                    // One more pair of hands: he gains the difference, never loses damage already done.
                    double before = boss.getAttribute(Attribute.MAX_HEALTH).getValue();
                    double grown = healthFor(fighters.size());
                    if (grown > before) {
                        set(boss, Attribute.MAX_HEALTH, grown);
                        boss.setHealth(Math.min(grown, boss.getHealth() + grown - before));
                    }
                }
            }
            for (Player shown : List.copyOf(watching)) {
                if (!near.contains(shown)) {
                    shown.hideBossBar(bar);
                    watching.remove(shown);
                }
            }
            near.stream().filter(watching::add).forEach(player -> player.showBossBar(bar));
            if (boss.getLocation().distanceSquared(home) > LEASH * LEASH) {
                boss.teleport(home);
                boss.getPathfinder().stopPathfinding();
            }
            if (boss.getTarget() == null) {
                near.stream().filter(Encounters::canBeHunted).min(Comparator.comparingDouble(player ->
                        player.getLocation().distanceSquared(boss.getLocation()))).ifPresent(boss::setTarget);
            }
        }
        double share = boss.getHealth() / boss.getAttribute(Attribute.MAX_HEALTH).getValue();
        bar.progress((float) Math.clamp(share, 0, 1));
        int due = share <= 1 / 3.0 ? 2 : share <= 2 / 3.0 ? 1 : 0;
        if (due > shiftsCalled) {
            shiftsCalled++;
            callNightShift();
        }
        slam(now, share);
    }

    /** The floor around him cracks for a second and a half, then hurts whoever still stands on it. */
    private void slam(int now, double share) {
        World mine = boss.getWorld();
        if (slamCenter == null) {
            if (now < nextSlam || boss.getTarget() == null
                    || boss.getLocation().distanceSquared(boss.getTarget().getLocation()) > 64) {
                return;
            }
            slamCenter = boss.getLocation();
            slamLands = now + SLAM_WINDUP_TICKS;
            boss.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, SLAM_WINDUP_TICKS, 6, false, false));
            mine.playSound(slamCenter, Sound.ENTITY_RAVAGER_ROAR, SoundCategory.HOSTILE, 1.5F, 0.7F);
            return;
        }
        if (now < slamLands) {
            for (int i = 0; now % 5 == 0 && i < 24; i++) {
                double angle = Math.PI * 2 * i / 24;
                mine.spawnParticle(Particle.BLOCK, slamCenter.clone().add(Math.cos(angle) * SLAM_RADIUS, 0.2,
                        Math.sin(angle) * SLAM_RADIUS), 3, 0.1, 0.1, 0.1, 0, Material.MAGMA_BLOCK.createBlockData());
            }
            return;
        }
        mine.spawnParticle(Particle.EXPLOSION, slamCenter.clone().add(0, 0.5, 0), 12, 2.5, 0.3, 2.5, 0);
        mine.playSound(slamCenter, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.HOSTILE, 1.2F, 0.8F);
        double damage = SLAM_DAMAGE * settings.number("foremanDamagePercent") / 100.0;
        for (Player player : fightersNear(slamCenter, SLAM_RADIUS)) {
            double before = player.getHealth() + player.getAbsorptionAmount();
            if (Math.abs(player.getY() - slamCenter.getY()) <= 2.5 && Encounters.canBeHunted(player)) {
                player.damage(damage, DamageSource.builder(DamageType.MOB_ATTACK).withCausingEntity(boss)
                        .withDirectEntity(boss).build());
                if (player.getHealth() + player.getAbsorptionAmount() < before) {
                    player.setVelocity(player.getVelocity().add(new Vector(0, 0.7, 0)));
                }
            }
        }
        slamCenter = null;
        nextSlam = now + (share <= 1 / 3.0 ? 90 : 160);
    }

    private void callNightShift() {
        int crew = Math.min(settings.number("foremanCrew"), 1 + fighters.size());
        int came = 0;
        for (int attempt = 0; attempt < crew * 8 && came < crew; attempt++) {
            var column = boss.getLocation().getBlock().getRelative(random.nextInt(13) - 6, 0, random.nextInt(13) - 6);
            for (int dy = 2; dy >= -2; dy--) {
                if (!Encounters.canStand(column.getRelative(0, dy, 0))) {
                    continue;
                }
                Location at = column.getRelative(0, dy, 0).getLocation().add(0.5, 0, 0.5);
                Husk miner = at.getWorld().spawn(at, Husk.class, CreatureSpawnEvent.SpawnReason.CUSTOM, fresh -> {
                    encounters.mark(fresh, "encounter:foreman:crew", NETHER, LEVEL);
                    fresh.setAdult();
                    fresh.customName(Component.text("Night Shift Miner", NamedTextColor.YELLOW));
                    wear(fresh, EquipmentSlot.HEAD, Material.LEATHER_HELMET);
                    wear(fresh, EquipmentSlot.HAND, Material.GOLDEN_PICKAXE);
                });
                if (miner.isValid()) {
                    miner.setTarget(boss.getTarget());
                    came++;
                }
                break;
            }
        }
        if (came > 0) {
            say(fightersNear(boss.getLocation(), FIGHT_RADIUS), "The Foreman: \"Night shift! Get to work!\"");
        }
    }

    /** Nobody is fighting, or he is gone some other way: he waits in his cavern again, unhurt. */
    void withdraw() {
        if (boss != null) {
            boss.remove();
        }
        clear();
    }

    private void clear() {
        boss = null;
        fighters.clear();
        watching.forEach(player -> player.hideBossBar(bar));
        watching.clear();
        slamCenter = null;
    }

    /** Piglins hunt wither skeletons, but this fight is for the players. */
    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (boss != null && boss.equals(event.getTarget())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHurt(EntityDamageEvent event) {
        if (event.getEntity().equals(boss) && event.getDamageSource().getCausingEntity() instanceof Mob) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent event) {
        if (!event.getEntity().equals(boss)) {
            return;
        }
        run.claim(BEATEN);
        List<Player> winners = new ArrayList<>(event.getEntity().getWorld().getPlayers());
        winners.removeIf(player -> !fighters.contains(player.getUniqueId()));
        winners.forEach(this::reward);
        say(event.getEntity().getWorld().getPlayers(), "The Foreman is beaten" + (winners.isEmpty() ? "" : " by "
                + String.join(", ", winners.stream().map(Player::getName).toList()))
                + ". The mine is quiet until the next run.");
        clear();
    }

    private void reward(Player player) {
        var loot = Bukkit.getLootTable(new NamespacedKey("dawnmine", "gameplay/foreman")).populateLoot(random,
                new LootContext.Builder(player.getLocation()).lootedEntity(player).build());
        for (ItemStack item : loot) {
            if (player.isDead()) {
                player.getWorld().dropItem(player.getLocation(), item);
            } else {
                Encounters.give(player, item);
            }
        }
        player.giveExp(200);
        player.sendPlainMessage("Your share of the Foreman's stores is in your inventory.");
    }
}
