package com.dwurdy.dawnmine.paper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.plugin.java.JavaPlugin;

/** Up to 1.1.1 the plugin was called Dawnmine. Its folder in {@code plugins/} moves along to the new name. */
final class OldName {
    private static final String OLD = "Dawnmine";

    private OldName() {
    }

    /** False when the plugin must not start: it would run without the owner's mine, or beside the old plugin. */
    static boolean settle(JavaPlugin plugin) {
        if (plugin.getServer().getPluginManager().getPlugin(OLD) != null) {
            plugin.getSLF4JLogger().error("The plugin's old version is still in the plugins folder, so this one stays "
                    + "off. Stop the server, take the old jar (dawnmine-paper-...) out and start it again.");
            return false;
        }
        Path folder = plugin.getDataFolder().toPath();
        Path old = folder.resolveSibling(OLD);
        if (Files.exists(folder) || !Files.isDirectory(old)) {
            return true;
        }
        try {
            Files.move(old, folder);
            plugin.getSLF4JLogger().info("Dawnmine is called Dawnmine Lite now: {} moved to {}.", old, folder);
            return true;
        } catch (IOException e) {
            plugin.getSLF4JLogger().error("{} could not be renamed to {}, so the plugin stays off. Stop the server, "
                    + "rename the folder by hand and start it again.", old, folder, e);
            return false;
        }
    }
}
