package com.dwurdy.dawnmine.paper;

import com.dwurdy.dawnmine.cave.CheckpointSites;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldInitEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** The Paper plugin: a test build with the mine's world, its caves and a reset. */
@SuppressWarnings("UnstableApiUsage")
public final class DawnminePlugin extends JavaPlugin implements Listener, BasicCommand {
    private MineRun run;

    @Override
    public void onEnable() {
        run = new MineRun(this);
        getServer().getPluginManager().registerEvents(this, this);
        registerCommand("dawnmine", this);
        Bukkit.getScheduler().runTaskTimer(this, run::tick, 1, 1);
    }

    /** The plugin is enabled before worlds are made, so every chunk of the mine passes through the populator. */
    @EventHandler
    public void onWorldInit(WorldInitEvent event) {
        if (event.getWorld().getKey().equals(MineRun.MINE)) {
            event.getWorld().getPopulators().add(run.populator());
        }
    }

    Location surface(Player player) {
        Location bed = player.getRespawnLocation();
        return bed != null ? bed : Bukkit.getWorlds().getFirst().getSpawnLocation();
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        String verb = args.length == 0 ? "status" : args[0];
        var sender = source.getSender();
        switch (verb) {
            case "enter" -> {
                if (!(source.getExecutor() instanceof Player player)) {
                    sender.sendPlainMessage("Only a player can enter the mine.");
                } else if (!run.open()) {
                    sender.sendPlainMessage("The mine is closed while a new one is made.");
                } else {
                    CheckpointSites.Site first = run.terrain().checkpoints.sites().getFirst();
                    player.teleportAsync(new Location(run.world(), first.x() + 0.5, first.y() + 1, first.z() + 0.5));
                }
            }
            case "leave" -> {
                if (source.getExecutor() instanceof Player player && player.getWorld().equals(run.world())) {
                    player.teleportAsync(surface(player));
                }
            }
            case "generate", "reset", "verify" -> {
                if (!sender.hasPermission("dawnmine.admin")) {
                    sender.sendPlainMessage("You may not do that.");
                } else if (run.busy()) {
                    sender.sendPlainMessage("Busy: " + run.describe());
                } else {
                    run.start(MineRun.Work.valueOf(verb.toUpperCase(java.util.Locale.ROOT)));
                    sender.sendPlainMessage("Started: " + verb);
                }
            }
            default -> sender.sendPlainMessage(run.describe() + ", world "
                    + (run.world() == null ? "MISSING" : run.world().getName() + " y " + run.world().getMinHeight()
                    + ".." + run.world().getMaxHeight()));
        }
    }
}
