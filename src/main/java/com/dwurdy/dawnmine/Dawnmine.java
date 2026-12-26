package com.dwurdy.dawnmine;

import com.mojang.logging.LogUtils;
import com.dwurdy.dawnmine.command.DawnmineCommand;
import com.dwurdy.dawnmine.command.OreBreakAuditCommand;
import com.dwurdy.dawnmine.command.MineEncounterAuditCommand;
import com.dwurdy.dawnmine.command.MineProgressionAuditCommand;
import com.dwurdy.dawnmine.config.DawnmineConfig;
import com.dwurdy.dawnmine.dispatch.DispatchManager;
import com.dwurdy.dawnmine.dispatch.DispatchGameTests;
import com.dwurdy.dawnmine.generation.MineGenerator;
import com.dwurdy.dawnmine.generation.OreCatalog;
import com.dwurdy.dawnmine.gametest.TeleporterGameTests;
import com.dwurdy.dawnmine.gametest.MineLifecycleGameTests;
import com.dwurdy.dawnmine.gametest.OreBreakGameTests;
import com.dwurdy.dawnmine.generation.DawnmineWorldgen;
import com.dwurdy.dawnmine.encounter.MineEncounterCatalog;
import com.dwurdy.dawnmine.encounter.MineRewardCatalog;
import com.dwurdy.dawnmine.encounter.MineEncounterManager;
import com.dwurdy.dawnmine.progression.ProgressionGraph;
import com.dwurdy.dawnmine.protection.MineProtectionEvents;
import com.dwurdy.dawnmine.run.MineDailyReset;
import com.dwurdy.dawnmine.run.MineManager;
import com.dwurdy.dawnmine.run.MineProtectionGameTests;
import com.dwurdy.dawnmine.run.SurfaceLandingGameTests;
import com.dwurdy.dawnmine.run.MineProgressionGameTests;
import com.dwurdy.dawnmine.run.MineEncounterGameTests;
import com.dwurdy.dawnmine.topology.TopologyProfiles;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.common.MinecraftForge;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.RegisterGameTestsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.event.TickEvent.ServerTickEvent;
import org.slf4j.Logger;

/**
 * Server-safe entry point for the Dawnmine mod.
 *
 * <p>Owns mod registration and dispatches lifecycle, generation, and command
 * events to their domain components. Later milestones add ore placement,
 * encounters, rewards, checkpoint travel, Dispatch storage, and reset timing.
 */
@Mod(Dawnmine.MOD_ID)
public class Dawnmine {
    public static final String MOD_ID = "dawnmine";
    private static final Logger LOGGER = LogUtils.getLogger();

    public Dawnmine() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, DawnmineConfig.SPEC);
        modEventBus.addListener(com.dwurdy.dawnmine.config.ConfigFile::onLoad);
        modEventBus.addListener(com.dwurdy.dawnmine.config.ConfigFile::onUnload);
        DawnmineWorldgen.register(modEventBus);
        MineProtectionEvents.register();
        MineEncounterManager.register();
        com.dwurdy.dawnmine.teleporter.TeleporterManager.register();
        com.dwurdy.dawnmine.command.Permissions.register();
        modEventBus.addListener(this::onRegisterGameTests);
        MinecraftForge.EVENT_BUS.addListener(com.dwurdy.dawnmine.encounter.MineLootManager::onLootTableLoad);
        MinecraftForge.EVENT_BUS.addListener(this::onRegisterCommands);
        MinecraftForge.EVENT_BUS.addListener(this::onAddReloadListeners);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopped);
        MinecraftForge.EVENT_BUS.addListener(this::onServerAboutToStart);
        MinecraftForge.EVENT_BUS.addListener(this::onTagsUpdated);
        com.dwurdy.dawnmine.encounter.ForemanBoss.register();
        MinecraftForge.EVENT_BUS.addListener(this::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerLoggedOut);
        // Securing an open menu's carried stack must run before any listener
        // that force-closes menus on travel; delivery happens once the level
        // swap has actually completed.
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.HIGHEST,
                (net.minecraftforge.event.entity.EntityTravelToDimensionEvent e) -> {
                    if (e.getEntity() instanceof ServerPlayer player && player.getServer() != null) {
                        DispatchManager.get(player.getServer()).secureCarriedForTravel(player);
                    }
                });
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer player && player.getServer() != null) {
                DispatchManager.get(player.getServer()).deliverTravelEscrow(player);
            }
        });
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        DawnmineCommand.register(event.getDispatcher());
        OreBreakAuditCommand.register(event.getDispatcher());
        MineEncounterAuditCommand.register(event.getDispatcher());
        MineProgressionAuditCommand.register(event.getDispatcher());
    }

    private void onRegisterGameTests(RegisterGameTestsEvent event) {
        event.register(MineLifecycleGameTests.class);
        event.register(SurfaceLandingGameTests.class);
        event.register(MineProtectionGameTests.class);
        event.register(MineEncounterGameTests.class);
        event.register(MineProgressionGameTests.class);
        event.register(OreBreakGameTests.class);
        event.register(DispatchGameTests.class);
        event.register(TeleporterGameTests.class);
    }

    private void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new TopologyProfiles());
        event.addListener(new MineEncounterCatalog());
        event.addListener(new MineRewardCatalog());
        event.addListener(new com.dwurdy.dawnmine.generation.LandmarkCatalog());
        event.addListener(new com.dwurdy.dawnmine.generation.MotifCatalog());
        event.addListener(OreCatalog.createReloadListener());
        event.addListener(ProgressionGraph.createReloadListener());
    }

    private void onServerStopping(ServerStoppingEvent event) {
        com.dwurdy.dawnmine.teleporter.TeleporterManager.clearSessionState();
        com.dwurdy.dawnmine.census.CensusService.clear();
        MineGenerator.get(event.getServer()).onServerStopping();
        com.dwurdy.dawnmine.run.ShutdownGuard.finishChunkWork(event.getServer());
    }

    /** Every per-server object goes with its server; otherwise a closed single-player world stays in memory. */
    private void onServerStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        com.dwurdy.dawnmine.encounter.ForemanBoss.clear();
        MineGenerator.clear();
        MineDailyReset.clear();
        DispatchManager.clear();
        MineManager.clear();
        com.dwurdy.dawnmine.generation.CaveTerrain.clear();
    }

    /** The server config is readable from here on; data packs were loaded before it. */
    private void onServerAboutToStart(net.minecraftforge.event.server.ServerAboutToStartEvent event) {
        resolveOres();
        ProgressionGraph.logIntegrity();
    }

    /** Block tags are bound: the ore catalog can look at the ores of the installed mods. */
    private void onTagsUpdated(net.minecraftforge.event.TagsUpdatedEvent event) {
        if (event.getUpdateCause() == net.minecraftforge.event.TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) {
            resolveOres();
        }
    }

    private static void resolveOres() {
        OreCatalog.resolveForInstalledMods(DawnmineConfig.oreDiscovery(), DawnmineConfig.oreDiscoveryExcluded());
    }

    private void onServerStarted(ServerStartedEvent event) {
        com.dwurdy.dawnmine.config.DawnmineOverrides.load(event.getServer());
        // M14b follow-up (found by independent review): loot tables load via LootTableLoadEvent
        // during server resource init, which runs before this event - so on a fresh boot, the
        // very first load of this mod's own chest tables would see an empty override store even
        // though a previous session's overrides are now loaded into memory. Forcing one resource
        // reload here, with overrides already present, makes a restart behave the same as an
        // admin running '/reload' by hand, instead of silently needing that extra step.
        if (!com.dwurdy.dawnmine.config.DawnmineOverrides.isEmpty()) {
            event.getServer().reloadResources(event.getServer().getPackRepository().getSelectedIds());
        }
        MineEncounterManager.validateEntityRegistry();
        MineManager.get(event.getServer()).onServerStarted();
        if (DawnmineConfig.autoSetup()
                && MineManager.get(event.getServer()).data().status() == com.dwurdy.dawnmine.run.RunStatus.UNINITIALIZED) {
            LOGGER.info("[dawnmine] autoSetup is on and this world has no mine yet: creating it.");
            for (MineManager.Step step : MineManager.get(event.getServer()).initialize()) {
                LOGGER.info("[dawnmine] setup {}: {} ({})", step.name(), step.ok() ? "ok" : "FAILED", step.detail());
            }
        }
        MineDailyReset.get(event.getServer()).onServerStarted();
        MineGenerator.get(event.getServer()).onServerStarted();
        LOGGER.info("Dawnmine loaded (server lifecycle, generation, daily reset, and ore catalog ready)");
    }

    private void onServerTick(ServerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
        DispatchManager.get(event.getServer()).tick();
        com.dwurdy.dawnmine.census.CensusService.onServerTick(event.getServer());
        MineEncounterManager.wakeNearby(event.getServer());
        com.dwurdy.dawnmine.encounter.ForemanBoss.tick(event.getServer());
        com.dwurdy.dawnmine.run.MineManager.get(event.getServer()).tickCheckpointDiscovery(event.getServer());
        com.dwurdy.dawnmine.encounter.MineLootManager.resolveNearby(event.getServer());
        MineDailyReset.get(event.getServer()).onServerTick(event);
        MineGenerator.get(event.getServer()).onServerTick(event);
    }

    private void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            MineManager.get(player.getServer()).evacuateUnsafeMineLogin(player);
            hintOnce(player);
        }
    }

    private static final String HINT_TAG = "dawnmineHinted";

    private static final String SETUP_HINT_TAG = "dawnmineSetupHinted";

    /** One line, once per player: nothing in the world itself says that there is a mine to go to, or
     * that somebody has to create it first. */
    private static void hintOnce(ServerPlayer player) {
        if (!DawnmineConfig.joinHint()) return;
        MineManager manager = MineManager.get(player.getServer());
        com.dwurdy.dawnmine.run.RunStatus status = manager.data().status();
        if (status == com.dwurdy.dawnmine.run.RunStatus.UNINITIALIZED) {
            if (com.dwurdy.dawnmine.command.DawnmineCommand.mayRunSetup(player.createCommandSourceStack())) {
                tellOnce(player, SETUP_HINT_TAG, "Dawnmine is installed, but this world has no mine yet. "
                        + "'/dawnmine setup initialize' creates it.");
            }
        } else if (status == com.dwurdy.dawnmine.run.RunStatus.READY && !manager.data().resetInProgress()
                && manager.preparationComplete()) {
            tellOnce(player, HINT_TAG, "This world has a Dawnmine: one mine shared by everyone, new "
                    + DawnmineConfig.resetDays().rhythm() + ". "
                    + "'/dawnmine enter' takes you there, '/dawnmine help' explains it.");
        }
    }

    private static void tellOnce(ServerPlayer player, String tag, String text) {
        net.minecraft.nbt.CompoundTag kept = player.getPersistentData()
                .getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG);
        if (kept.getBoolean(tag)) return;
        kept.putBoolean(tag, true);
        player.getPersistentData().put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG, kept);
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(text));
    }

    private void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            DispatchManager.get(player.getServer()).onPlayerLogout(player);
            com.dwurdy.dawnmine.teleporter.TeleporterManager.clearSessionState(player.getUUID());
        }
    }
}
