package com.dwurdy.dawnmine.paper;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;

/**
 * Hands the server the data pack inside the plugin jar, before worlds are created. The pack declares the
 * dimension {@code dawnmine:mine}: 480 blocks high, which no world made through Bukkit's own API can be.
 */
@SuppressWarnings("UnstableApiUsage")
public final class DawnmineBootstrap implements PluginBootstrap {
    @Override
    public void bootstrap(BootstrapContext context) {
        context.getLifecycleManager().registerEventHandler(LifecycleEvents.DATAPACK_DISCOVERY, event -> {
            try {
                URI pack = getClass().getResource("/mine_pack").toURI();
                event.registrar().discoverPack(pack, "mine", options -> options.autoEnableOnServerStart(true));
            } catch (URISyntaxException | IOException e) {
                throw new IllegalStateException("The mine's data pack could not be read from the plugin jar", e);
            }
        });
    }
}
