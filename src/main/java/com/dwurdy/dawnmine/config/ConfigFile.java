package com.dwurdy.dawnmine.config;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.toml.TomlFormat;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import org.slf4j.Logger;

/**
 * Changes a setting while the server runs. Forge writes the file in place on every
 * {@link ForgeConfigSpec.ConfigValue#set} and reads it again when it changes. On a busy server it reads a half
 * written file, takes it for a broken one and puts every setting back to its default. Here the new file appears
 * in one step.
 */
public final class ConfigFile {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Null until a world is loaded, and in unit tests. */
    private static volatile ModConfig loaded;

    private ConfigFile() { }

    public static void onLoad(ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() == DawnmineConfig.SPEC) loaded = event.getConfig();
    }

    public static void onUnload(ModConfigEvent.Unloading event) {
        if (event.getConfig() == loaded) loaded = null;
    }

    public static <T> void set(ForgeConfigSpec.ConfigValue<T> setting, T value) {
        ModConfig file = loaded;
        if (file == null) {
            setting.set(value);
            return;
        }
        List<String> path = setting.getPath();
        // Only the file itself is written on every change; a section inside it is not.
        Config section = file.getConfigData().get(path.subList(0, path.size() - 1));
        section.set(path.get(path.size() - 1), value);
        setting.clearCache();
        write(file);
    }

    private static void write(ModConfig file) {
        Path target = file.getFullPath();
        Path next = target.resolveSibling(target.getFileName() + ".new");
        try {
            Files.writeString(next, TomlFormat.instance().createWriter().writeToString(file.getConfigData()));
            Files.move(next, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException failure) {
            LOGGER.error("[dawnmine] Could not save {}", target, failure);
            throw new UncheckedIOException(failure);
        }
    }
}
