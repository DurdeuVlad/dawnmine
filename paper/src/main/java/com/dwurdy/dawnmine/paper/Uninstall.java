package com.dwurdy.dawnmine.paper;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldLoadEvent;
import org.slf4j.Logger;

/**
 * Lets an owner take the plugin away again. Up to 1.21.11 Minecraft writes every dimension into the
 * {@code level.dat} of every world, and refuses to start when it no longer knows one of them. The mine's
 * dimension comes from the plugin's data pack at every start, so it is left out of those files.
 *
 * <p>Paper has no API for this. It is the only place in the plugin that reaches into the server, by name, so that
 * one jar still runs on versions where the names are gone. Minecraft 26.1 and later don't write that list.
 */
final class Uninstall implements Listener {
    private final Logger logger;

    Uninstall(Logger logger) {
        this.logger = logger;
    }

    /** Last, so that a plugin that writes the list anew for its own dimensions can't bring the mine back. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onWorldLoad(WorldLoadEvent event) {
        if (!Bukkit.getMinecraftVersion().startsWith("1.")) {
            return;
        }
        try {
            leaveMineOut(event.getWorld());
        } catch (ReflectiveOperationException | RuntimeException e) {
            logger.error("The mine could not be left out of the level.dat of {}. Keep this plugin installed: without it "
                    + "the server may refuse to start.", event.getWorld().getName(), e);
        }
    }

    private static void leaveMineOut(World world) throws ReflectiveOperationException {
        Object level = world.getClass().getMethod("getHandle").invoke(world);
        Object data = level.getClass().getField("serverLevelData").get(level);
        Object registries = level.getClass().getMethod("registryAccess").invoke(level);
        Object stems = type("net.minecraft.core.registries.Registries").getField("LEVEL_STEM").get(null);
        Class<?> keyType = type("net.minecraft.resources.ResourceKey");

        var dimensions = data.getClass().getField("customDimensions");
        Object all = dimensions.get(data);
        if (all == null) {
            all = type("net.minecraft.core.RegistryAccess").getMethod("lookupOrThrow", keyType)
                    .invoke(registries, stems);
        }
        Class<?> lifecycle = type("com.mojang.serialization.Lifecycle");
        Class<?> registryType = type("net.minecraft.core.MappedRegistry");
        Object others = registryType.getConstructor(keyType, lifecycle)
                .newInstance(stems, lifecycle.getMethod("stable").invoke(null));
        Class<?> info = type("net.minecraft.core.RegistrationInfo");
        Method register = registryType.getMethod("register", keyType, Object.class, info);
        Method name = keyType.getMethod("identifier");
        for (Object each : (Iterable<?>) type("net.minecraft.core.Registry").getMethod("entrySet").invoke(all)) {
            var entry = (Map.Entry<?, ?>) each;
            if (!name.invoke(entry.getKey()).toString().equals(MineRun.MINE.asString())) {
                register.invoke(others, entry.getKey(), entry.getValue(), info.getField("BUILT_IN").get(null));
            }
        }
        dimensions.set(data, registryType.getMethod("freeze").invoke(others));

        // The file was already written once in this start, before any plugin ran.
        Object storage = level.getClass().getField("levelStorageAccess").get(level);
        Method save = Arrays.stream(storage.getClass().getMethods())
                .filter(method -> method.getName().equals("saveDataTag") && method.getParameterCount() == 2)
                .findFirst().orElseThrow(NoSuchMethodException::new);
        save.invoke(storage, registries, data);
    }

    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, true, Bukkit.getServer().getClass().getClassLoader());
    }
}
