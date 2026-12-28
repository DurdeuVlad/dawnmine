package com.dwurdy.dawnmine.paper;

import com.dwurdy.dawnmine.generation.HubBuilder;
import java.time.ZonedDateTime;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.event.world.WorldInitEvent;
import org.bukkit.event.world.WorldSaveEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** The Paper plugin: puts the parts together and gives them their ticks. */
public final class DawnminePlugin extends JavaPlugin implements Listener {
    static final String ADMIN = "dawnmine.admin";

    private Settings settings;
    private Tuning tuning;
    private MineRun run;
    private Travel travel;
    private DailyReset schedule;
    private SafeZones zones;
    private Rules rules;
    private Dispatch dispatch;
    private Encounters encounters;
    private LootChests loot;
    private Foreman foreman;

    @Override
    public void onEnable() {
        if (!OldName.settle(this)) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        settings = new Settings(this);
        tuning = new Tuning(this);
        run = new MineRun(this);
        travel = new Travel(this, run);
        schedule = new DailyReset(this, run, settings);
        zones = new SafeZones(run, travel);
        rules = new Rules(run, zones, schedule, settings);
        dispatch = new Dispatch(this, run, zones);
        encounters = new Encounters(this, run, zones, tuning);
        loot = new LootChests(run, encounters, tuning);
        foreman = new Foreman(run, encounters, settings);
        for (Listener listener : List.of(this, new Uninstall(getSLF4JLogger()), travel, rules, dispatch, encounters,
                loot, foreman)) {
            getServer().getPluginManager().registerEvents(listener, this);
        }
        registerCommand("dawnmine", new DawnmineCommand(this, run, travel, schedule));
    }

    /** The plugin is enabled before worlds are made, so every chunk of the mine passes through the populator. */
    @EventHandler
    public void onWorldInit(WorldInitEvent event) {
        if (event.getWorld().getKey().equals(MineRun.MINE)) {
            event.getWorld().getPopulators().add(run.populator());
        }
    }

    @EventHandler
    public void onWorldSave(WorldSaveEvent event) {
        if (event.getWorld().equals(Bukkit.getWorlds().getFirst())) {
            dispatch.saveAll();
        }
    }

    @EventHandler
    public void onServerLoad(ServerLoadEvent event) {
        if (run.world() == null) {
            getSLF4JLogger().error("The mine's world is missing, so the mine stays closed. Restart the server; if "
                    + "this stays, another plugin or a data pack replaces the dimension dawnmine:mine.");
            return;
        }
        travel.load();
        if (settings.flag("autoSetup") && run.status() == MineRun.Status.UNINITIALIZED) {
            getSLF4JLogger().info("autoSetup is on and this server has no mine yet: creating it.");
            run.start(MineRun.Work.GENERATE);
        }
        Bukkit.getScheduler().runTaskTimer(this, this::tick, 1, 1);
    }

    private void tick() {
        run.tick();
        if (Bukkit.getCurrentTick() % 10 == 0) {
            zones.clear();
            dispatch.tick();
        }
        foreman.tick();
        if (Bukkit.getCurrentTick() % 20 == 0) {
            travel.findCheckpoints();
            encounters.tick();
            loot.tick();
            schedule.evaluate(ZonedDateTime.now(settings.resetZone()));
        }
    }

    @Override
    public void onDisable() {
        if (run != null) {
            run.save();
            dispatch.saveAll();
            foreman.withdraw();
        }
    }

    Settings settings() {
        return settings;
    }

    Tuning tuning() {
        return tuning;
    }

    Dispatch dispatch() {
        return dispatch;
    }

    Encounters encounters() {
        return encounters;
    }

    Foreman foreman() {
        return foreman;
    }

    Travel travel() {
        return travel;
    }

    Rules rules() {
        return rules;
    }

    /** Sends everybody out and builds a new mine. {@code why} starts the sentence staff read. */
    void reset(String why, boolean repair) {
        tellStaff(why + " started; the mine is closed until the new one is ready.");
        foreman.withdraw();
        run.world().getPlayers().forEach(player -> {
            player.sendPlainMessage((repair ? "The Dawnmine is being repaired." : "The Dawnmine is resetting for a new run.")
                    + " You are taken to the surface with "
                    + "everything you carry.");
            travel.leave(player);
        });
        run.reset(repair);
    }

    /** A new mine is complete: finish what is not a block, then tell everybody. */
    void opened(long seconds) {
        writeHubSigns();
        tellStaff("The new mine is ready after " + seconds + " seconds.");
        Bukkit.getServer().sendPlainMessage(
                "A new Dawnmine is open: fresh caves, ores and chests. '/dawnmine enter' takes you there.");
    }

    private void writeHubSigns() {
        for (HubBuilder.HubSign text : HubBuilder.SIGNS) {
            var block = run.world().getBlockAt(text.pos().x(), text.pos().y(), text.pos().z());
            if (!(block.getState() instanceof Sign sign)) {
                getSLF4JLogger().warn("There is no sign in the hub at {}", text.pos());
                continue;
            }
            for (Side side : Side.values()) {
                for (int i = 0; i < text.lines().size(); i++) {
                    sign.getSide(side).line(i, Component.text(text.lines().get(i)));
                }
                sign.getSide(side).setColor(DyeColor.WHITE);
                sign.getSide(side).setGlowingText(true);
            }
            sign.setWaxed(true);
            sign.update(true, false);
        }
    }

    /** Players with the staff permission, and the log. */
    void tellStaff(String message) {
        getSLF4JLogger().info(message);
        Bukkit.getOnlinePlayers().stream().filter(player -> player.hasPermission(ADMIN))
                .forEach(player -> player.sendPlainMessage("[Dawnmine] " + message));
    }
}
