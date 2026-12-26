package com.dwurdy.dawnmine.config;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.electronwill.nightconfig.core.io.ParsingException;
import com.electronwill.nightconfig.core.io.ParsingMode;
import com.electronwill.nightconfig.core.utils.UnmodifiableConfigWrapper;
import com.electronwill.nightconfig.toml.TomlFormat;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.config.ConfigFileTypeHandler;
import net.minecraftforge.fml.config.IConfigSpec;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import org.slf4j.Logger;

/**
 * Keeps the settings file from being reset on Forge 1.20.1.
 *
 * <p>A second thread of Forge reads the file again whenever it changes, and clears the settings in memory while
 * it does so. Forge itself writes the file in place, once per value it adds or changes. So the first start after
 * an update, a text editor that empties the file before it fills it, or a changed setting can all meet an empty
 * file or empty memory; Forge takes every setting for missing and saves the defaults. Here the settings are a
 * copy that Forge never clears, the file is replaced in one step, and an incomplete file is read again before
 * anything is believed to be missing.
 *
 * <p>The values come from that copy, so {@code ConfigValue.set} does not reach the file: use {@link #set}.
 */
public final class SafeConfigSpec extends UnmodifiableConfigWrapper<ForgeConfigSpec>
        implements IConfigSpec<SafeConfigSpec> {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int READ_ATTEMPTS = 100;
    private static final long READ_PAUSE_MS = 10;

    /** Null while no world is loaded, and on a client that got its settings from a server. */
    private CommentedFileConfig file;
    private CommentedConfig settings;

    public SafeConfigSpec(ForgeConfigSpec spec) {
        super(spec);
    }

    /** Called when a world is loaded or left (null), and on a client with the settings of the server it joins. */
    @Override
    public synchronized void acceptConfig(CommentedConfig data) {
        if (data instanceof CommentedFileConfig loaded) {
            file = loaded;
            use(read(loaded.getNioPath()));
        } else {
            file = null;
            settings = null;
            config.acceptConfig(data);
        }
    }

    public void onReload(ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() == this) acceptChange();
    }

    public void onUnload(ModConfigEvent.Unloading event) {
        if (event.getConfig().getSpec() == this) acceptLastChange();
    }

    /**
     * Forge saves its copy of the file when a world closes. A change that it has not read by then would be undone:
     * one made just before or during the stop, one by an editor that replaces the file, or one it can't read.
     */
    synchronized void acceptLastChange() {
        if (file == null || !Files.exists(file.getNioPath())) return;
        try {
            if (read(file.getNioPath()).isEmpty()) {
                replaceFile(settings);
            } else {
                file.load();
            }
        } catch (ParsingException mistake) {
            ConfigFileTypeHandler.backUpConfig(file);
            LOGGER.warn("[dawnmine] {} can't be read, so the settings in use were saved. The file as it was is kept beside it, ending in -1.toml.bak: {}",
                    file.getNioPath(), mistake.getMessage());
            replaceFile(settings);
        }
    }

    /** Uses the file after someone changed it. While it stays incomplete the settings in use are kept. */
    void acceptChange() {
        for (int attempt = 0; attempt < READ_ATTEMPTS; attempt++) {
            synchronized (this) {
                if (file == null) return;
                CommentedConfig changed = readComplete();
                if (changed != null) {
                    use(changed);
                    return;
                }
            }
            if (!pause()) return;
        }
        restoreIfEmpty();
    }

    /** An empty file would become a file of defaults at the next start. */
    private synchronized void restoreIfEmpty() {
        if (file == null || file.getNioPath().toFile().length() > 0) return;
        LOGGER.warn("[dawnmine] {} was emptied. The settings in use were saved to it again", file.getNioPath());
        replaceFile(settings);
    }

    /** Changes one setting in the file and in the game. */
    public synchronized <T> void set(ForgeConfigSpec.ConfigValue<T> setting, T value) {
        if (file == null) {
            setting.set(value);
            return;
        }
        CommentedConfig onDisk = readComplete();
        CommentedConfig changed = onDisk != null ? onDisk : settings;
        List<String> path = setting.getPath();
        Config section = changed.get(path.subList(0, path.size() - 1));
        section.set(path.get(path.size() - 1), value);
        replaceFile(changed);
        use(changed);
    }

    private void use(CommentedConfig next) {
        String saved = write(next);
        config.correct(next);
        if (!write(next).equals(saved)) replaceFile(next);
        settings = next;
        config.acceptConfig(next);
    }

    /**
     * Forge asks this after it has read a changed file, and writes the defaults if the answer is no. For a file
     * that stays empty the answer is yes, because {@link #acceptChange} then puts the settings in use back. It is
     * also yes for a file with a mistake: all that follows the mistake would become a default. The settings in use
     * stay, and the owner can repair the file.
     */
    @Override
    public boolean isCorrect(CommentedConfig data) {
        boolean correct = config.isCorrect(data);
        boolean unreadable = false;
        if (data instanceof CommentedFileConfig changed) {
            for (int attempt = 0; !correct && attempt < READ_ATTEMPTS && pause(); attempt++) {
                try {
                    changed.load();
                    unreadable = false;
                    correct = config.isCorrect(data);
                } catch (ParsingException halfWritten) {
                    unreadable = true; // Read it again; a real mistake is still there after the last attempt.
                }
            }
        }
        return correct || unreadable || data.isEmpty();
    }

    @Override
    public boolean isCorrecting() {
        return config.isCorrecting();
    }

    @Override
    public int correct(CommentedConfig data) {
        return config.correct(data);
    }

    @Override
    public void afterReload() {
        config.afterReload();
    }

    private static boolean pause() {
        try {
            Thread.sleep(READ_PAUSE_MS);
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** The settings in the file, or null while something is still writing it. */
    private CommentedConfig readComplete() {
        try {
            CommentedConfig found = read(file.getNioPath());
            return config.isCorrect(found) ? found : null;
        } catch (ParsingException halfWritten) {
            return null;
        }
    }

    /** The settings in a file, detached from it, so that changing them saves nothing. */
    private static CommentedConfig read(Path path) {
        CommentedConfig found = CommentedConfig.of(LinkedHashMap::new, TomlFormat.instance());
        try {
            TomlFormat.instance().createParser().parse(Files.readString(path), found, ParsingMode.REPLACE);
        } catch (IOException failure) {
            throw new UncheckedIOException("Could not read " + path, failure);
        }
        return found;
    }

    /** Replaces the file in one step, so no reader ever meets an incomplete one, and loads it again. */
    private void replaceFile(UnmodifiableConfig next) {
        Path target = file.getNioPath();
        Path complete = target.resolveSibling(target.getFileName() + ".new");
        try {
            Files.writeString(complete, write(next));
            Files.move(complete, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException failure) {
            throw new UncheckedIOException("Could not write " + target, failure);
        }
        file.load();
    }

    private static String write(UnmodifiableConfig settings) {
        return TomlFormat.instance().createWriter().writeToString(settings);
    }
}
