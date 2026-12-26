package com.dwurdy.dawnmine.command;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.dwurdy.dawnmine.config.DawnmineConfig;
import com.dwurdy.dawnmine.dispatch.DispatchManager;
import com.dwurdy.dawnmine.generation.MineShellGeometry;
import com.dwurdy.dawnmine.generation.OreCatalog;
import com.dwurdy.dawnmine.progression.ProgressionGraph;
import com.dwurdy.dawnmine.encounter.MineRewardCatalog;
import com.dwurdy.dawnmine.run.MineDailyReset;
import com.dwurdy.dawnmine.run.MineManager;
import com.dwurdy.dawnmine.run.MineRunData;
import com.dwurdy.dawnmine.run.OwnedVolume;
import com.dwurdy.dawnmine.run.RunStatus;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.server.level.ServerPlayer;

/**
 * The {@code /dawnmine} command tree.
 *
 * <p>Player commands (help, status player view, enter, leave, exit) are open
 * to everyone. Setup, config writes, and recovery require permission level 2
 * (the vanilla game-master/operator threshold), checked server-side on every
 * invocation; the console passes automatically. Admin diagnostics are never
 * shown to players without that level.
 */
public final class DawnmineCommand {
    /** Vanilla operator/game-master threshold required for all mutations and staff diagnostics. */
    public static final int ADMIN_LEVEL = Commands.LEVEL_GAMEMASTERS;

    private DawnmineCommand() {}

    private static final SuggestionProvider<CommandSourceStack> CONFIG_KEYS =
            (context, builder) -> SharedSuggestionProvider.suggest(ConfigKeys.names(), builder);
    private static final SuggestionProvider<CommandSourceStack> CONFIG_LISTS =
            (context, builder) -> SharedSuggestionProvider.suggest(ConfigKeys.listNames(), builder);
    /** The entries a list holds now. The argument is a rest-of-line one, so ids are matched as plain text. */
    private static final SuggestionProvider<CommandSourceStack> CONFIG_ENTRIES = (context, builder) -> {
        if (ConfigKeys.find(StringArgumentType.getString(context, "key")).orElse(null) instanceof ConfigKeys.ListKey list) {
            list.entries().stream().filter(entry -> entry.contains(builder.getRemaining())).forEach(builder::suggest);
        }
        return builder.buildFuture();
    };
    private static final SuggestionProvider<CommandSourceStack> CONFIG_VALUES = (context, builder) -> {
        ConfigKeys.find(StringArgumentType.getString(context, "key")).ifPresent(key -> java.util.stream.Stream
                .of(key.get(), key.example, key.defaultValue()).distinct()
                .filter(value -> !value.startsWith("(") && value.startsWith(builder.getRemaining()))
                .forEach(builder::suggest));
        return builder.buildFuture();
    };
    private static final SuggestionProvider<CommandSourceStack> CHECKPOINT_IDS =
            (context, builder) -> SharedSuggestionProvider.suggest(MineManager
                    .get(context.getSource().getServer()).data().checkpointStations().stream()
                    .map(MineRunData.CheckpointStation::id).toList(), builder);
    /** M14b: the four real cave-layer regions, lowercase, matching every /dawnmine config
     * subcommand that takes a <layer> argument. */
    private static final List<String> LAYER_NAMES = List.of("upper", "middle", "chaos", "nether");
    private static final SuggestionProvider<CommandSourceStack> LAYERS =
            (context, builder) -> SharedSuggestionProvider.suggest(LAYER_NAMES, builder);
    private static final SuggestionProvider<CommandSourceStack> DIFFICULTY_BANDS =
            (context, builder) -> SharedSuggestionProvider.suggest(
                    com.dwurdy.dawnmine.encounter.MobLevelScaling.BAND_IDS, builder);
    private static final SuggestionProvider<CommandSourceStack> ORE_BLOCK_IDS =
            (context, builder) -> SharedSuggestionProvider.suggest(
                    OreCatalog.active().entries().keySet().stream()
                            .map(net.minecraft.resources.ResourceLocation::toString), builder);
    private static final SuggestionProvider<CommandSourceStack> ENTITY_IDS =
            (context, builder) -> SharedSuggestionProvider.suggest(
                    net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.keySet().stream()
                            .map(net.minecraft.resources.ResourceLocation::toString), builder);
    private static final SuggestionProvider<CommandSourceStack> ITEM_IDS =
            (context, builder) -> SharedSuggestionProvider.suggest(
                    net.minecraft.core.registries.BuiltInRegistries.ITEM.keySet().stream()
                            .map(net.minecraft.resources.ResourceLocation::toString), builder);

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = literal("dawnmine")
                .executes(ctx -> help(ctx.getSource()));

        root.then(literal("help").executes(ctx -> help(ctx.getSource())));
        root.then(literal("status").executes(ctx -> status(ctx.getSource())));
        root.then(literal("rewards").requires(Permissions::isAdmin)
                .executes(ctx -> rewardStatus(ctx.getSource())));
        root.then(literal("enter").executes(ctx -> enter(ctx)));
        root.then(literal("leave").executes(ctx -> leave(ctx)));
        root.then(literal("exit").executes(ctx -> leave(ctx)));
        root.then(literal("checkpoints").executes(ctx -> checkpoints(ctx.getSource())));
        root.then(literal("progression").executes(ctx -> progression(ctx.getSource())));
        root.then(literal("checkpoint")
                .then(argument("id", StringArgumentType.word()).suggests(CHECKPOINT_IDS)
                        .executes(ctx -> checkpoint(ctx.getSource(),
                                StringArgumentType.getString(ctx, "id")))));
        root.then(literal("dispatch").executes(DawnmineCommand::dispatch));
        root.then(literal("teleporter")
                .then(literal("bind").requires(DawnmineCommand::mayRunSetup)
                        .then(net.minecraft.commands.Commands.argument("pos",
                                        net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                .executes(ctx -> teleporterBind(ctx,
                                        net.minecraft.commands.arguments.coordinates.BlockPosArgument
                                                .getLoadedBlockPos(ctx, "pos")))))
                .then(literal("status").executes(ctx -> teleporterStatus(ctx.getSource())))
                .then(literal("unbind").requires(DawnmineCommand::mayRunSetup)
                        .executes(ctx -> teleporterUnbind(ctx.getSource()))));

        root.then(literal("setup").requires(DawnmineCommand::mayRunSetup)
                .executes(ctx -> setupUsage(ctx.getSource()))
                .then(literal("guide").executes(ctx -> setupGuide(ctx.getSource())))
                .then(literal("validate").executes(ctx -> validate(ctx.getSource())))
                .then(literal("initialize").executes(ctx -> initialize(ctx.getSource()))));

        root.then(literal("config").requires(Permissions::isAdmin)
                .executes(ctx -> configGetAll(ctx.getSource()))
                .then(literal("get")
                        .executes(ctx -> configGetAll(ctx.getSource()))
                        .then(argument("key", StringArgumentType.word())
                                .suggests(CONFIG_KEYS)
                                .executes(ctx -> configGet(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "key")))))
                .then(literal("set")
                        .then(argument("key", StringArgumentType.word())
                                .suggests(CONFIG_KEYS)
                                .then(argument("value", StringArgumentType.greedyString())
                                        .suggests(CONFIG_VALUES)
                                        .executes(ctx -> configSet(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "key"),
                                                StringArgumentType.getString(ctx, "value"))))))
                .then(literal("reset")
                        .then(argument("key", StringArgumentType.word())
                                .suggests(CONFIG_KEYS)
                                .executes(ctx -> configChange(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "key"), key -> {
                                            key.reset();
                                            return java.util.Optional.empty();
                                        }))))
                .then(literal("add")
                        .then(argument("key", StringArgumentType.word())
                                .suggests(CONFIG_LISTS)
                                .then(argument("entry", StringArgumentType.greedyString())
                                        .executes(ctx -> configList(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "key"),
                                                StringArgumentType.getString(ctx, "entry"), true)))))
                .then(literal("remove")
                        .then(argument("key", StringArgumentType.word())
                                .suggests(CONFIG_LISTS)
                                .then(argument("entry", StringArgumentType.greedyString())
                                        .suggests(CONFIG_ENTRIES)
                                        .executes(ctx -> configList(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "key"),
                                                StringArgumentType.getString(ctx, "entry"), false)))))
                .then(oreOverrideCommand())
                .then(densityOverrideCommand())
                .then(mobsOverrideCommand())
                .then(difficultyOverrideCommand())
                .then(lootOverrideCommand())
                .then(literal("overrides")
                        .executes(ctx -> overridesShow(ctx.getSource()))
                        .then(literal("show").executes(ctx -> overridesShow(ctx.getSource())))
                        .then(literal("save").executes(ctx -> overridesSave(ctx.getSource())))
                        .then(literal("reload").executes(ctx -> overridesReload(ctx.getSource())))));

        root.then(literal("recover").requires(DawnmineCommand::mayRunSetup)
                .executes(ctx -> recoverCheck(ctx.getSource()))
                .then(literal("check").executes(ctx -> recoverCheck(ctx.getSource())))
                .then(literal("repair").executes(ctx -> recoverRepair(ctx.getSource()))));

        root.then(literal("encounters").requires(Permissions::isAdmin)
                .then(literal("status").executes(ctx -> {
                    MineMessages.tellLines(ctx.getSource(),
                            com.dwurdy.dawnmine.encounter.MineEncounterManager.statusLines(ctx.getSource().getServer()));
                    return 1;
                }))
                .then(literal("wake")
                        .then(Commands.argument("x", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                .then(Commands.argument("y", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                        .then(Commands.argument("z", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                                .executes(ctx -> {
                                                    int n = com.dwurdy.dawnmine.encounter.MineEncounterManager.adminWake(
                                                            ctx.getSource().getServer(),
                                                            new net.minecraft.core.BlockPos(
                                                                    com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "x"),
                                                                    com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "y"),
                                                                    com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "z")));
                                                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                                                            "Woke " + n + " encounter site(s)."), false);
                                                    return n;
                                                }))))));

        root.then(literal("census").requires(Permissions::isAdmin)
                .executes(ctx -> census(ctx.getSource())));

        root.then(literal("reset").requires(Permissions::isAdmin)
                .executes(ctx -> resetStatus(ctx.getSource()))
                .then(literal("status").executes(ctx -> resetStatus(ctx.getSource())))
                .then(literal("now").executes(ctx -> resetNow(ctx.getSource())))
                .then(literal("retry").executes(ctx -> resetRetry(ctx.getSource()))));

        dispatcher.register(root);
    }

    // ------------------------------------------------------------------
    // help / status
    // ------------------------------------------------------------------

    /** Operators, and the host of a single-player world even without cheats: nobody else could open
     * the mine there, and setup and recovery give the player nothing. */
    public static boolean mayRunSetup(CommandSourceStack src) {
        return Permissions.isAdmin(src) || src.getEntity() instanceof ServerPlayer player
                && src.getServer().isSingleplayerOwner(player.getGameProfile());
    }

    private static int help(CommandSourceStack src) {
        List<String> lines = new ArrayList<>();
        boolean admin = Permissions.isAdmin(src);
        lines.add("=== Dawnmine ===");
        lines.add("One mine shared by everyone on the server, new " + DawnmineConfig.resetDays().rhythm() + ".");
        lines.add("");
        lines.add("Player commands (everyone):");
        lines.add("  /dawnmine status - is the mine open, and where is the Foreman?");
        lines.add("  /dawnmine enter - go into the mine");
        if (MineManager.get(src.getServer()).teleporterLanding().isPresent()) {
            lines.add("    or right-click the entry lodestone on the surface");
        }
        lines.add("  /dawnmine leave - back to the surface with everything you carry");
        lines.add("  /dawnmine progression - which layer holds what, and the pickaxe it takes");
        lines.add("  /dawnmine checkpoints - the nearest way down, and the checkpoints you can travel to");
        lines.add("  /dawnmine checkpoint <id> - travel to one of them");
        lines.add("  /dawnmine dispatch - open your private storage, the Foreman's Dispatch, in the hub or at a checkpoint");
        if (admin) {
            lines.add("");
            lines.add("Staff commands (operator level " + ADMIN_LEVEL + "+, or the permission dawnmine.admin):");
            lines.add("  /dawnmine status            - full run diagnostics");
            lines.add("  /dawnmine rewards           - show depth combat bonus rates and purposes");
            lines.add("  /dawnmine progression       - progression graph diagnostics");
            lines.add("  /dawnmine setup guide       - walk through first-time setup step by step");
            lines.add("  /dawnmine setup validate    - check what is missing");
            lines.add("  /dawnmine setup initialize  - create or repair the mine (safe to re-run)");
            lines.add("  /dawnmine teleporter bind <x> <y> <z> - link a nearby overworld lodestone");
            lines.add("  /dawnmine teleporter unbind - remove the link without changing world blocks");
            lines.add("  /dawnmine config get [key]  - show settings");
            lines.add("  /dawnmine config set <key> <value> - change a setting (pvp, building rules, size of the mine, ...)");
            lines.add("  /dawnmine config reset <key> - put its default back");
            lines.add("  /dawnmine config add|remove <key> <entry> - change one entry of a list");
            lines.add("  /dawnmine config ore <layer> list|set <block> weight <n>|set <block> veinsize <min> <max>|reset <block>");
            lines.add("  /dawnmine config density <layer> get|set <veinsPerCell>|reset");
            lines.add("  /dawnmine config mobs <layer> list|add <entity>|remove <entity>|reset");
            lines.add("  /dawnmine config difficulty list|<band> set health|damage|speed <n>|<band> reset");
            lines.add("  /dawnmine config loot <layer> list|add <item> <weight> <min> <max>|remove <item>|reset");
            lines.add("  /dawnmine config overrides show|save|reload  - the above overrides as a whole");
            lines.add("  /dawnmine recover check     - inspect saved state");
            lines.add("  /dawnmine recover repair    - fix a failed/partial setup");
            lines.add("  /dawnmine reset status      - reset schedule and progress");
            lines.add("  /dawnmine reset now         - run the reset cycle immediately");
            lines.add("  /dawnmine reset retry       - re-arm a halted reset");
            lines.add("");
            lines.add("First-time setup: run '/dawnmine setup guide' and follow the steps,");
            lines.add("or run '/dawnmine setup validate', fix any blockers,");
            lines.add("then '/dawnmine setup initialize' and '/dawnmine status' to confirm.");
            lines.add("If anything goes wrong, '/dawnmine recover repair' is the safe fix.");
        } else {
            lines.add("");
            lines.add(mayRunSetup(src) ? "If this world has no mine yet, run '/dawnmine setup initialize'."
                    : "If the mine is closed, ask a server operator to run setup.");
        }
        MineMessages.tellLines(src, lines);
        return 1;
    }

    private static int status(CommandSourceStack src) {
        MineManager manager = MineManager.get(src.getServer());
        if (!Permissions.isAdmin(src)) {
            statusForPlayer(src, manager);
            return 1;
        }
        MineRunData data = manager.data();
        List<String> lines = new ArrayList<>();
        lines.add("=== Dawnmine status (staff view) ===");
        lines.add("Run: " + (data.runId().isEmpty() ? "(none yet)" : data.runId())
                + "  status: " + data.status());
        if (data.status() == RunStatus.FAILED) {
            lines.add("Last error: " + data.lastError());
        }
        lines.add("Day: " + (data.dayId().isEmpty() ? "(none)" : data.dayId())
                + "  seed: " + data.seed());
        lines.add("Topology: " + (data.topologyFingerprint().isEmpty()
                ? "(not planned)"
                : data.topologyNodes() + " nodes / " + data.topologyEdges() + " segments, profile "
                        + data.topologyProfile() + ", fingerprint "
                        + data.topologyFingerprintPrefix()));
        lines.add("Geometry: " + data.completedGenerationSegments().size() + " segments complete, "
                + data.pendingGenerationSegments().size() + " queued, active "
                + (data.activeGenerationSegment().isEmpty() ? "(none)"
                        : data.activeGenerationSegment() + " at operation " + data.activeGenerationCursor()));
        var prep = manager.preparationProgress();
        lines.add("Preparation: " + (manager.preparationComplete() ? "complete - all " + prep.expected()
                + " expected segments generated and the whole shell pregenerated; entry open"
                : prep.expected() == 0 ? "not started or unavailable (entry closed)"
                        : "in progress: " + prep.completed() + "/" + prep.expected()
                                + " segments, terrain " + manager.pregenPercent()
                                + "% pregenerated; entry closed until both finish"));
        lines.add("Shared checkpoints: " + data.checkpointStations().size());
        lines.add("Size of this run: " + data.radiusChunks() + " chunks from the middle to the bedrock wall");
        if (!data.runId().isEmpty() && (data.radiusChunks() != DawnmineConfig.mineRegionRadiusChunks()
                || !data.layout().equals(DawnmineConfig.layout()))) {
            lines.add("The size or layout in the config has changed: the next run gets it.");
        }
        OreCatalog.Completeness oreCatalog = manager.mineLevel() == null ? null
                : OreCatalog.active().completeness(manager.mineLevel());
        lines.add("Ore catalog: " + (oreCatalog == null ? "not validated (mine dimension unavailable)"
                : OreCatalog.describe(oreCatalog)));
        ProgressionGraph.ProgressionSnapshot graph = ProgressionGraph.active();
        lines.add("Progression graph: " + graph.adminSummary()
                + (graph.completeness().complete() ? " (integrity ok)" : " (integrity issues, see '/dawnmine progression')"));
        lines.add("Active region: chunks [" + data.boundMinChunkX() + ", " + data.boundMinChunkZ()
                + "] to [" + data.boundMaxChunkX() + ", " + data.boundMaxChunkZ() + "]");
        lines.add("Arrival: " + (data.mineArrival() == null ? "(not set)" : MineManager.describePos(data.mineArrival()))
                + " in " + MineManager.MINE_DIMENSION.location()
                + "  |  Surface exit: " + (data.surfaceExit() == null ? "(not set)" : MineManager.describePos(data.surfaceExit())));
        lines.add("Owned volumes (" + data.ownedVolumes().size() + "):");
        for (OwnedVolume volume : data.ownedVolumes()) {
            lines.add("  - " + volume.describe());
        }
        List<ServerPlayer> inside = manager.occupants();
        lines.add("Players inside: " + inside.size()
                + (inside.isEmpty() ? "" : " (" + names(inside) + ")"));
        // Entry is open only when the run admits it AND no reset transaction
        // still owns the mine - enter() enforces the same two conditions.
        lines.add("Entry: " + (data.status().entryAllowed() && !data.resetInProgress()
                && manager.preparationComplete() ? "open" : "closed"));
        MineDailyReset reset = MineDailyReset.get(src.getServer());
        lines.add("Reset: " + manager.effectiveResetDescription()
                + "  |  next: " + reset.nextResetDescription());
        lines.add("Reset progress: " + (data.resetInProgress()
                ? data.resetPhase() + " '" + data.resetDue() + "' at column " + data.resetCursor()
                        + " (" + data.resetAttempts() + " attempts)"
                : "none running; last finished: "
                        + data.lastResetFinished(DawnmineConfig.resetZoneId())));
        lines.add("Netherrack: " + (DawnmineConfig.netherrackEnabled()
                ? "enabled, 1 attempt per " + DawnmineConfig.netherrackColumnInterval() + " eligible columns (deepest region only)"
                : "off (default)"));
        String foreman = com.dwurdy.dawnmine.encounter.ForemanBoss.whereabouts(src.getServer());
        if (!foreman.isEmpty()) {
            lines.add(foreman);
        }
        lines.add("Next steps: '/dawnmine setup validate' for checks, '/dawnmine help' for commands.");
        MineMessages.tellLines(src, lines);
        return 1;
    }

    private static int rewardStatus(CommandSourceStack src) {
        MineMessages.tell(src, "Configured mine combat bonuses: " + MineRewardCatalog.adminSummary());
        MineMessages.tell(src, "A data pack can change these rates per layer.");
        return 1;
    }

    private static int progression(CommandSourceStack src) {
        ProgressionGraph.ProgressionSnapshot graph = ProgressionGraph.active();
        if (graph.materials().isEmpty()) {
            MineMessages.tell(src, "The mine progression graph failed to load; staff can check the server log.");
            return 0;
        }
        for (net.minecraft.network.chat.Component line : MineGuide.lines()) {
            src.sendSystemMessage(line);
        }
        if (Permissions.isAdmin(src)) {
            List<String> lines = new ArrayList<>();
            lines.add("");
            lines.add("[staff] Progression data");
            lines.add("Graph: " + graph.adminSummary());
            ProgressionGraph.Completeness completeness = graph.completeness();
            if (completeness.complete()) {
                lines.add("Integrity: all sources, drops, rewards, and items resolved.");
            } else {
                lines.add("Integrity issues:");
                if (!completeness.unavailableItems().isEmpty()) {
                    lines.add("  unavailable items: " + completeness.unavailableItems());
                }
                if (!completeness.unknownMiningBlocks().isEmpty()) {
                    lines.add("  unknown mining blocks: " + completeness.unknownMiningBlocks());
                }
                if (!completeness.miningDropMismatches().isEmpty()) {
                    lines.add("  mining drop mismatches: " + completeness.miningDropMismatches());
                }
                if (!completeness.unknownRewardTiers().isEmpty()) {
                    lines.add("  unknown reward tiers: " + completeness.unknownRewardTiers());
                }
                if (!completeness.rewardItemMismatches().isEmpty()) {
                    lines.add("  reward item mismatches: " + completeness.rewardItemMismatches());
                }
                if (!completeness.unavailableSourceEntities().isEmpty()) {
                    lines.add("  unavailable source entities: " + completeness.unavailableSourceEntities());
                }
                if (!completeness.errors().isEmpty()) {
                    lines.add("  load errors: " + completeness.errors());
                }
            }
            if (!graph.blocked().isEmpty()) {
                lines.add("Blocked (verified pack gaps, not fabricated):");
                for (ProgressionGraph.BlockedNode node : graph.blocked()) {
                    lines.add("  - " + node.item() + ": " + node.reason());
                }
            }
            MineMessages.tellLines(src, lines);
        }
        return 1;
    }

    private static int checkpoints(CommandSourceStack src) {
        MineRunData data = MineManager.get(src.getServer()).data();
        if (!data.status().entryAllowed()) {
            MineMessages.tell(src, "The mine is closed right now. '/dawnmine status' says more.");
            return 0;
        }
        List<MineRunData.CheckpointStation> stations = data.checkpointStations();
        if (Permissions.isAdmin(src)) {
            com.dwurdy.dawnmine.cave.CheckpointSites planned = MineManager.get(src.getServer()).plannedCheckpoints();
            if (planned != null) {
                List<String> missing = new ArrayList<>();
                for (com.dwurdy.dawnmine.cave.CheckpointSites.Site site : planned.sites()) {
                    if (data.checkpointStation(site.id()) == null) {
                        missing.add(site.label() + " at y " + site.y());
                    }
                }
                MineMessages.tell(src, "[staff] " + stations.size() + " of " + planned.sites().size()
                        + " checkpoints found this run." + (missing.isEmpty() ? "" : " Not found yet, first "
                        + Math.min(6, missing.size()) + ":"));
                for (String line : missing.subList(0, Math.min(6, missing.size()))) {
                    MineMessages.tell(src, "[staff]   " + line);
                }
            }
        }
        ServerPlayer player = src.getPlayer();
        if (player != null && player.level().dimension().equals(MineManager.MINE_DIMENSION)) {
            String wayDown = MineManager.get(src.getServer()).wayDown(player.blockPosition());
            if (!wayDown.isEmpty()) MineMessages.tell(src, wayDown);
        }
        if (!DawnmineConfig.checkpointTravel()) {
            MineMessages.tell(src, "Travel to checkpoints by command is switched off on this server. Every staircase "
                    + "down ends at one, with your private storage and a lodestone to the surface.");
            return 1;
        }
        if (stations.isEmpty()) {
            MineMessages.tell(src, "Nobody has reached a checkpoint yet this run. Every staircase down "
                    + "ends at one: a timber pad with a barrel and a lodestone. The first player to step on it "
                    + "opens it for everyone.");
            return 1;
        }
        MineMessages.tell(src, DawnmineConfig.allCheckpointsOpen() ? "Checkpoints, open to everyone:"
                : "Shared checkpoints (found this run, open to everyone):");
        stations = stations.stream()
                .sorted(java.util.Comparator.comparingInt(MineRunData.CheckpointStation::depth)
                        .thenComparing(MineRunData.CheckpointStation::id))
                .toList();
        for (MineRunData.CheckpointStation station : stations) {
            MineMessages.tell(src, "  " + station.label() + ", about " + station.depth()
                    + " blocks below the hub: /dawnmine checkpoint " + station.id());
        }
        MineMessages.tell(src, "'/dawnmine leave' takes you to the surface with your finds.");
        return 1;
    }

    private static int checkpoint(CommandSourceStack src, String id) {
        ServerPlayer player = src.getPlayer();
        if (player == null) {
            MineMessages.tell(src, "Only in-game players can travel to a checkpoint.");
            return 0;
        }
        String locked = com.dwurdy.dawnmine.protection.TravelLock.reason(player);
        if (!locked.isEmpty()) {
            MineMessages.tell(src, locked);
            return 0;
        }
        if (!Permissions.mayTravel(player)) {
            MineMessages.tell(src, "You are not allowed to travel to checkpoints by command on this server.");
            return 0;
        }
        MineManager.CheckpointOutcome outcome = MineManager.get(src.getServer()).travelToCheckpoint(player, id);
        if (outcome.result() == MineManager.CheckpointResult.TRAVELED) {
            MineMessages.tell(src, outcome.detail());
            return 1;
        }
        MineMessages.tell(src, outcome.detail());
        return 0;
    }

    private static void statusForPlayer(CommandSourceStack src, MineManager manager) {
        RunStatus status = manager.data().status();
        if (status.entryAllowed() && !manager.data().resetInProgress()) {
            if (!manager.preparationComplete()) {
                MineMessages.tell(src, "The Dawnmine is still being prepared for the next run - "
                        + manager.preparationPercent() + "% done."
                        + " It opens automatically when preparation finishes.");
                return;
            }
            MineMessages.tell(src, "The Dawnmine is open! Use '/dawnmine enter'"
                    + (manager.teleporterLanding().isPresent() ? " or right-click the surface teleporter." : "."));
            String foreman = com.dwurdy.dawnmine.encounter.ForemanBoss.whereabouts(src.getServer());
            if (!foreman.isEmpty()) {
                MineMessages.tell(src, foreman);
            }
        } else if (status == RunStatus.RESETTING) {
            MineMessages.tell(src, "The Dawnmine is resetting for a new run - "
                    + "a fresh run opens when the new caves are ready, and everyone is told.");
        } else {
            MineMessages.tell(src, "The Dawnmine isn't open right now. "
                    + "A server operator can open it with '/dawnmine setup initialize'.");
        }
    }

    private static String names(List<ServerPlayer> players) {
        List<String> names = new ArrayList<>();
        for (ServerPlayer player : players) {
            names.add(player.getGameProfile().getName());
        }
        return String.join(", ", names);
    }

    // ------------------------------------------------------------------
    // enter / leave
    // ------------------------------------------------------------------

    private static int enter(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer player = src.getPlayer();
        if (player == null) {
            MineMessages.tell(src, "Only in-game players can enter the mine.");
            return 0;
        }
        if (!Permissions.mayEnter(player)) {
            MineMessages.tell(src, "You are not allowed to enter the mine on this server.");
            return 0;
        }
        MineManager.EnterOutcome outcome = MineManager.get(src.getServer()).enter(player);
        switch (outcome.result()) {
            case ENTERED -> {
                MineMessages.tell(src, outcome.detail());
            }
            case ALREADY_INSIDE -> MineMessages.tell(src, "You're already inside the Dawnmine. "
                    + "Use '/dawnmine leave' to head back.");
            case NOT_READY -> MineMessages.tell(src, "The Dawnmine isn't open right now: "
                    + outcome.detail() + ".");
            case ARRIVAL_UNSAFE -> {
                MineMessages.tell(src, "The mine entrance isn't safe at the moment - please try again soon.");
                MineMessages.notifyAdmins(src.getServer(),
                        "Mine arrival pad failed its safety check for " + player.getGameProfile().getName()
                                + "; run '/dawnmine recover repair'");
            }
            case FAILED -> {
                MineMessages.tell(src, "Something went wrong entering the mine - staff have been notified.");
                MineMessages.notifyAdmins(src.getServer(),
                        "Enter teleport failed for " + player.getGameProfile().getName()
                                + ": " + outcome.detail());
            }
        }
        return outcome.ok() ? 1 : 0;
    }

    private static int leave(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer player = src.getPlayer();
        if (player == null) {
            MineMessages.tell(src, "Only in-game players can use this command.");
            return 0;
        }
        String locked = com.dwurdy.dawnmine.protection.TravelLock.reason(player);
        if (!locked.isEmpty()) {
            MineMessages.tell(src, locked);
            return 0;
        }
        return switch (MineManager.get(src.getServer()).leave(player)) {
            case LEFT -> {
                MineMessages.tell(src, "Welcome back to the surface! See you in the next run.");
                yield 1;
            }
            case NOT_INSIDE -> {
                MineMessages.tell(src, "You're not inside the Dawnmine.");
                yield 0;
            }
            case FAILED -> {
                MineMessages.tell(src, "Something went wrong leaving the mine - staff have been notified.");
                MineMessages.notifyAdmins(src.getServer(),
                        "Leave teleport failed for " + player.getGameProfile().getName()
                                + "; they are still inside the mine (run "
                                + MineManager.get(src.getServer()).data().runId() + ")");
                yield 0;
            }
        };
    }

    private static int teleporterBind(CommandContext<CommandSourceStack> ctx,
                                      net.minecraft.core.BlockPos lodestone) {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer player = src.getPlayer();
        if (player == null || src.getLevel().dimension() != net.minecraft.world.level.Level.OVERWORLD) {
            MineMessages.tell(src, "teleporter bind must be run by a player in the overworld");
            return 0;
        }
        net.minecraft.server.level.ServerLevel level = src.getLevel();
        if (player.blockPosition().distSqr(lodestone) > 36) {
            MineMessages.tell(src, "stand within 6 blocks of the lodestone you want to bind");
            return 0;
        }
        if (!level.isLoaded(lodestone)) {
            MineMessages.tell(src, "that position is not in a loaded chunk - move closer and retry");
            return 0;
        }
        if (!level.getBlockState(lodestone).is(net.minecraft.world.level.block.Blocks.LODESTONE)) {
            MineMessages.tell(src, "there is no lodestone at " + lodestone.getX() + " "
                    + lodestone.getY() + " " + lodestone.getZ() + " - staff place it themselves");
            return 0;
        }
        var data = com.dwurdy.dawnmine.run.TeleporterData.get(src.getServer());
        var existing = data.binding();
        if (existing != null) {
            if (existing.lodestone().equals(lodestone)) {
                MineMessages.tell(src, "that lodestone is already bound");
                return 0;
            }
            MineMessages.tell(src, "a teleporter is already bound at "
                    + existing.lodestone().toShortString() + " - unbind it first");
            return 0;
        }
        net.minecraft.core.BlockPos landing =
                com.dwurdy.dawnmine.teleporter.TeleporterManager.deriveLanding(level, lodestone);
        if (landing == null) {
            MineMessages.tell(src, "no safe landing next to that lodestone - clear a solid floor "
                    + "with two open blocks beside or above it");
            return 0;
        }
        if (!data.bind(lodestone, landing)) {
            MineMessages.tell(src, "could not bind that lodestone");
            return 0;
        }
        if (!MineManager.get(src.getServer()).bindSurfaceExit(landing)) {
            // Atomic policy: never leave a binding whose exit zone failed.
            data.unbind();
            MineMessages.tell(src, "could not update the surface exit safe zone - "
                    + "binding rolled back, previous surface exit retained");
            return 0;
        }
        MineMessages.tell(src, "teleporter bound at " + lodestone.toShortString()
                + " (landing " + landing.toShortString() + "); right-click it to enter the mine");
        return 1;
    }

    private static int teleporterStatus(CommandSourceStack src) {
        var binding = com.dwurdy.dawnmine.run.TeleporterData.get(src.getServer()).binding();
        if (binding == null) {
            MineMessages.tell(src, "teleporter: not bound (staff place a lodestone in the "
                    + "overworld, then run '/dawnmine teleporter bind <x> <y> <z>')");
        } else if (Permissions.isAdmin(src)) {
            MineMessages.tell(src, "teleporter: bound lodestone at "
                    + binding.lodestone().toShortString() + ", landing at "
                    + binding.safeLanding().toShortString());
        } else {
            MineMessages.tell(src, "teleporter: linked - right-click the "
                    + "surface lodestone to enter the mine once it is prepared");
        }
        return 1;
    }

    private static int teleporterUnbind(CommandSourceStack src) {
        var data = com.dwurdy.dawnmine.run.TeleporterData.get(src.getServer());
        if (data.binding() == null) {
            MineMessages.tell(src, "teleporter: nothing is bound");
            return 0;
        }
        boolean zone = MineManager.get(src.getServer()).bindSurfaceExit(
                src.getServer().overworld().getSharedSpawnPos());
        if (zone) {
            data.unbind();
            MineMessages.tell(src, "teleporter binding cleared; surface exit safe zone "
                    + "restored to the shared spawn (world blocks were not touched)");
        } else {
            MineMessages.tell(src, "could not restore the surface exit safe zone; "
                    + "the existing teleporter binding is unchanged");
            return 0;
        }
        return 1;
    }

    private static int dispatch(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer player = src.getPlayer();
        if (player == null) {
            MineMessages.tell(src, "Only in-game players can open Foreman's Dispatch.");
            return 0;
        }
        return DispatchManager.get(src.getServer()).open(player) ? 1 : 0;
    }

    // ------------------------------------------------------------------
    // setup
    // ------------------------------------------------------------------

    private static int setupUsage(CommandSourceStack src) {
        MineMessages.tellLines(src, List.of(
                "Usage: '/dawnmine setup guide' for a step-by-step walkthrough,",
                "'/dawnmine setup validate' to check readiness,",
                "or '/dawnmine setup initialize' to create/repair the shared mine.",
                "All are safe to re-run and only touch mine-owned state."));
        return 0;
    }

    /** State-aware walkthrough for first-time operators/testers: marks each
     * setup step done/next/todo from the live run state and names the exact
     * command to run, stopping early when a step is still outstanding. */
    private static int setupGuide(CommandSourceStack src) {
        MineManager manager = MineManager.get(src.getServer());
        MineRunData data = manager.data();
        boolean dimensionLoaded = manager.mineLevel() != null;
        long failures = manager.validate().stream()
                .filter(c -> c.severity() == MineManager.Severity.FAIL).count();
        boolean ready = data.status() == RunStatus.READY && !data.resetInProgress()
                && manager.preparationComplete();
        List<String> lines = new ArrayList<>();
        lines.add("=== Dawnmine setup guide ===");
        lines.add("Work down the list; [done] steps are already finished on this server.");
        lines.add("");
        lines.add((dimensionLoaded ? " [done] " : " [next] ")
                + "1. Mod + mine dimension loaded"
                + (dimensionLoaded ? "" : " - mine is NOT registered; check the jar in mods/ and restart"));
        if (!dimensionLoaded) {
            lines.add("         Stop here: the mine cannot initialize without its dimension.");
            MineMessages.tellLines(src, lines);
            return 0;
        }
        lines.add((failures == 0 ? " [done] " : " [next] ")
                + "2. '/dawnmine setup validate' passes"
                + (failures == 0 ? "" : " - " + failures + " [!!] item(s) need the fix each line names"));
        if (failures > 0) {
            lines.add("         Fix them, then re-run '/dawnmine setup guide'. Stuck halfway? '/dawnmine recover repair'.");
            MineMessages.tellLines(src, lines);
            return 0;
        }
        lines.add((ready ? " [done] " : " [next] ")
                + "3. '/dawnmine setup initialize' run READY"
                + (ready ? " (run " + data.runId() + ")" : " - creates the shared mine; safe to re-run"));
        if (!ready) {
            lines.add("         The whole mine is generated before entry - watch '/dawnmine status' until");
            lines.add("         Preparation shows complete (" + manager.preparationPercent()
                    + "% now); players are admitted only afterwards.");
            if (data.status() == RunStatus.FAILED) {
                lines.add("         Run is FAILED: '/dawnmine recover check' then '/dawnmine recover repair'.");
            }
        }
        // Linking the teleporter does not depend on preparation, so it is
        // always listed: admins can do it while the mine is still generating.
        boolean bound = com.dwurdy.dawnmine.run.TeleporterData.get(src.getServer()).binding() != null;
        lines.add((bound ? " [done] " : " [next] ") + "4. Surface teleporter linked"
                + (bound || ready ? "" : " (you can do this while the mine prepares)"));
        if (!bound) {
            lines.add("         Place a lodestone in the overworld with a safe floor and two blocks");
            lines.add("         of air beside it. Stand within six blocks and run in-game:");
            lines.add("         '/dawnmine teleporter bind <x> <y> <z>'. The mod builds no overworld blocks.");
        }
        lines.add(" [todo] 5. Right-click the surface lodestone: arrive INSIDE the underground hub.");
        lines.add("         Try the private Dispatch barrel, follow the east gateway into the caves,");
        lines.add("         and right-click the hub lodestone to return. '/dawnmine leave' is emergency escape.");
        lines.add(" [todo] 6. Check the daily reset is armed: '/dawnmine reset status'.");
        if (!ready || !bound) {
            lines.add("");
            lines.add("Re-run '/dawnmine setup guide' after each step to see what is left.");
            MineMessages.tellLines(src, lines);
            return 0;
        }
        lines.add("");
        lines.add("Setup complete - tell testers to run '/dawnmine help'.");
        lines.add("If anything breaks later: '/dawnmine recover check' then '/dawnmine recover repair'.");
        MineMessages.tellLines(src, lines);
        return 1;
    }

    private static int validate(CommandSourceStack src) {
        MineManager manager = MineManager.get(src.getServer());
        List<MineManager.Check> checks = manager.validate();
        int failures = 0;
        List<String> lines = new ArrayList<>();
        lines.add("=== Dawnmine validation ===");
        for (MineManager.Check check : checks) {
            String marker = switch (check.severity()) {
                case PASS -> " [ok]   ";
                case NOTE -> " [note] ";
                case FAIL -> " [!!]   ";
            };
            lines.add(marker + check.name() + ": " + check.detail());
            if (check.severity() == MineManager.Severity.FAIL) {
                failures++;
            }
        }
        lines.add("");
        if (manager.data().status() == RunStatus.READY && failures == 0
                && manager.preparationComplete() && !manager.data().resetInProgress()) {
            lines.add("The mine is prepared. Link the surface teleporter with "
                    + "'/dawnmine setup guide', then right-click it to enter the hub.");
        } else if (manager.data().status() == RunStatus.READY && failures == 0) {
            lines.add("Initialization is valid, but entry remains closed until preparation/reset finishes.");
        } else if (failures == 0) {
            lines.add("Validation passed. Next step: '/dawnmine setup initialize'.");
        } else {
            lines.add(failures + " item(s) need attention - see the [!!] lines for the fix for each.");
            lines.add("If a previous setup stopped halfway, '/dawnmine recover repair' is the safe retry.");
        }
        MineMessages.tellLines(src, lines);
        return failures == 0 ? 1 : 0;
    }

    private static int initialize(CommandSourceStack src) {
        MineManager manager = MineManager.get(src.getServer());
        List<MineManager.Step> steps = manager.initialize();
        reportSteps(src, "=== Dawnmine setup ===", steps);
        boolean ok = steps.stream().allMatch(MineManager.Step::ok);
        if (ok) {
            MineMessages.tell(src, manager.preparationComplete()
                    ? "The mine is ready. '/dawnmine enter' takes you there."
                    : "Setup finished. The mine is now built in the background, which takes several minutes; "
                            + "you can keep playing. Everyone is told when it opens, and '/dawnmine status' shows the progress.");
            if (!manager.occupants().isEmpty()) {
                MineMessages.notifyMineOccupants(src.getServer(),
                        "The Dawnmine was refreshed by staff. Use '/dawnmine leave' if you need to exit.");
            }
            return 1;
        }
        MineMessages.tell(src, "Setup could not finish - see the failed step above. "
                + "'/dawnmine recover repair' retries safely once the blocker is fixed.");
        return 0;
    }

    // ------------------------------------------------------------------
    // config
    // ------------------------------------------------------------------

    private static int configGetAll(CommandSourceStack src) {
        List<String> lines = new ArrayList<>();
        lines.add("=== Dawnmine config (server) ===");
        for (ConfigKeys.Group group : ConfigKeys.Group.values()) {
            lines.add(group.title + ":");
            for (ConfigKeys.Key key : ConfigKeys.ALL) {
                if (key.group == group) {
                    lines.add("  " + key.name + " = " + key.get()
                            + (key.isDefault() ? "" : "   (default " + key.defaultValue() + ")"));
                }
            }
        }
        lines.add("'/dawnmine config get <key>' explains one, '/dawnmine config set <key> <value>' changes it,");
        lines.add("'/dawnmine config reset <key>' puts the default back. Mobs, ores, difficulty and loot of each");
        lines.add("layer: '/dawnmine config mobs|ore|density|difficulty|loot'.");
        MineMessages.tellLines(src, lines);
        return 1;
    }

    private static int configGet(CommandSourceStack src, String name) {
        return ConfigKeys.find(name).map(key -> {
            MineMessages.tell(src, key.name + " = " + key.get()
                    + (key.isDefault() ? " (the default)" : " (default " + key.defaultValue() + ")"));
            MineMessages.tell(src, "  " + key.doc + ". Valid: " + key.validRange
                    + ". Applies " + key.timing.phrase + ".");
            MineMessages.tell(src, "  Example: /dawnmine config set " + key.name + " " + key.example
                    + (key instanceof ConfigKeys.ListKey ? ". One entry: /dawnmine config add|remove " + key.name
                            + " <entry>" : ""));
            return 1;
        }).orElseGet(() -> {
            MineMessages.tell(src, "Unknown setting '" + name + "'. Valid keys: " + String.join(", ", ConfigKeys.names()));
            return 0;
        });
    }

    private static int configSet(CommandSourceStack src, String name, String raw) {
        return configChange(src, name, key -> key.set(raw));
    }

    private static int configList(CommandSourceStack src, String name, String entry, boolean add) {
        return configChange(src, name, key -> !(key instanceof ConfigKeys.ListKey list)
                ? java.util.Optional.of("it holds one value, not a list")
                : add ? list.add(entry) : list.remove(entry));
    }

    private static int configChange(CommandSourceStack src, String name,
            java.util.function.Function<ConfigKeys.Key, java.util.Optional<String>> change) {
        return ConfigKeys.find(name).map(key -> {
            String before = key.get();
            return change.apply(key).map(error -> {
                MineMessages.tell(src, "Could not set " + key.name + ": " + error + ".");
                MineMessages.tell(src, "Valid: " + key.validRange + ". Example: /dawnmine config set "
                        + key.name + " " + key.example);
                return 0;
            }).orElseGet(() -> {
                MineMessages.tell(src, key.name + " changed: " + before + " -> " + key.get()
                        + " (applies " + key.timing.phrase + "; saved to the server config)");
                if (key.name.equals("pvp") && !key.get().equals("off") && !src.getServer().isPvpAllowed()) {
                    MineMessages.tell(src, "Note: this server has pvp=false in server.properties, "
                            + "so players still cannot fight anywhere.");
                }
                MineMessages.notifyAdmins(src.getServer(),
                        adminName(src) + " set dawnmine config " + key.name + "=" + key.get());
                return 1;
            });
        }).orElseGet(() -> {
            MineMessages.tell(src, "Unknown setting '" + name + "'. Valid keys: " + String.join(", ", ConfigKeys.names()));
            return 0;
        });
    }

    // ------------------------------------------------------------------
    // M14b: overrides (ore, density, mobs, difficulty, loot)
    // ------------------------------------------------------------------

    private static LiteralArgumentBuilder<CommandSourceStack> oreOverrideCommand() {
        var weight = argument("n", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 1000))
                .executes(ctx -> overrideOreWeight(ctx.getSource(), StringArgumentType.getString(ctx, "layer"),
                        StringArgumentType.getString(ctx, "block"),
                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "n")));
        var veinMax = argument("max", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 64))
                .executes(ctx -> overrideOreVeinSize(ctx.getSource(), StringArgumentType.getString(ctx, "layer"),
                        StringArgumentType.getString(ctx, "block"),
                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "min"),
                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "max")));
        var veinMin = argument("min", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 64)).then(veinMax);
        var block = argument("block", StringArgumentType.word()).suggests(ORE_BLOCK_IDS)
                .then(literal("weight").then(weight))
                .then(literal("veinsize").then(veinMin));
        var resetBlock = argument("block", StringArgumentType.word()).suggests(ORE_BLOCK_IDS)
                .executes(ctx -> overrideOreReset(ctx.getSource(), StringArgumentType.getString(ctx, "layer"),
                        StringArgumentType.getString(ctx, "block")));
        var layer = argument("layer", StringArgumentType.word()).suggests(LAYERS)
                .then(literal("list").executes(ctx -> overrideOreList(ctx.getSource(),
                        StringArgumentType.getString(ctx, "layer"))))
                .then(literal("set").then(block))
                .then(literal("reset").then(resetBlock));
        return literal("ore").then(layer);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> densityOverrideCommand() {
        var set = argument("veinsPerCell", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0.1, 100))
                .executes(ctx -> overrideDensitySet(ctx.getSource(), StringArgumentType.getString(ctx, "layer"),
                        com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "veinsPerCell")));
        var layer = argument("layer", StringArgumentType.word()).suggests(LAYERS)
                .then(literal("get").executes(ctx -> overrideDensityGet(ctx.getSource(),
                        StringArgumentType.getString(ctx, "layer"))))
                .then(literal("set").then(set))
                .then(literal("reset").executes(ctx -> overrideDensityReset(ctx.getSource(),
                        StringArgumentType.getString(ctx, "layer"))));
        return literal("density").then(layer);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> mobsOverrideCommand() {
        var add = argument("entity", StringArgumentType.word()).suggests(ENTITY_IDS)
                .executes(ctx -> overrideMobsAdd(ctx.getSource(), StringArgumentType.getString(ctx, "layer"),
                        StringArgumentType.getString(ctx, "entity")));
        var remove = argument("entity", StringArgumentType.word()).suggests(ENTITY_IDS)
                .executes(ctx -> overrideMobsRemove(ctx.getSource(), StringArgumentType.getString(ctx, "layer"),
                        StringArgumentType.getString(ctx, "entity")));
        var layer = argument("layer", StringArgumentType.word()).suggests(LAYERS)
                .then(literal("list").executes(ctx -> overrideMobsList(ctx.getSource(),
                        StringArgumentType.getString(ctx, "layer"))))
                .then(literal("add").then(add))
                .then(literal("remove").then(remove))
                .then(literal("reset").executes(ctx -> overrideMobsReset(ctx.getSource(),
                        StringArgumentType.getString(ctx, "layer"))));
        return literal("mobs").then(layer);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> difficultyOverrideCommand() {
        var multiplier = argument("multiplier", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0, 10))
                .executes(ctx -> overrideDifficultySet(ctx.getSource(), StringArgumentType.getString(ctx, "band"),
                        StringArgumentType.getString(ctx, "stat"),
                        com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "multiplier")));
        var stat = argument("stat", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(List.of("health", "damage", "speed"), b))
                .then(multiplier);
        var band = argument("band", StringArgumentType.word()).suggests(DIFFICULTY_BANDS)
                .then(literal("set").then(stat))
                .then(literal("reset").executes(ctx -> overrideDifficultyReset(ctx.getSource(),
                        StringArgumentType.getString(ctx, "band"))));
        return literal("difficulty")
                .then(literal("list").executes(ctx -> overrideDifficultyList(ctx.getSource())))
                .then(band);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> lootOverrideCommand() {
        var max = argument("max", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 64))
                .executes(ctx -> overrideLootAdd(ctx.getSource(), StringArgumentType.getString(ctx, "layer"),
                        StringArgumentType.getString(ctx, "item"),
                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "weight"),
                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "min"),
                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "max")));
        var min = argument("min", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 64)).then(max);
        var weight = argument("weight", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 1000)).then(min);
        var add = argument("item", StringArgumentType.word()).suggests(ITEM_IDS).then(weight);
        var remove = argument("item", StringArgumentType.word()).suggests(ITEM_IDS)
                .executes(ctx -> overrideLootRemove(ctx.getSource(), StringArgumentType.getString(ctx, "layer"),
                        StringArgumentType.getString(ctx, "item")));
        var layer = argument("layer", StringArgumentType.word()).suggests(LAYERS)
                .then(literal("list").executes(ctx -> overrideLootList(ctx.getSource(),
                        StringArgumentType.getString(ctx, "layer"))))
                .then(literal("add").then(add))
                .then(literal("remove").then(remove))
                .then(literal("reset").executes(ctx -> overrideLootReset(ctx.getSource(),
                        StringArgumentType.getString(ctx, "layer"))));
        return literal("loot").then(layer);
    }

    private static boolean badLayer(CommandSourceStack src, String layer) {
        if (LAYER_NAMES.contains(layer)) {
            return false;
        }
        MineMessages.tell(src, "Unknown layer '" + layer + "'. Valid: " + String.join(", ", LAYER_NAMES));
        return true;
    }

    private static boolean badBand(CommandSourceStack src, String band) {
        if (List.of(com.dwurdy.dawnmine.encounter.MobLevelScaling.BAND_IDS).contains(band)) {
            return false;
        }
        MineMessages.tell(src, "Unknown difficulty band '" + band + "'. Valid: "
                + String.join(", ", com.dwurdy.dawnmine.encounter.MobLevelScaling.BAND_IDS));
        return true;
    }

    private static int overrideOreList(CommandSourceStack src, String layer) {
        if (badLayer(src, layer)) return 0;
        var overrides = com.dwurdy.dawnmine.config.DawnmineOverrides.oreOverridesForLayer(layer);
        if (overrides.isEmpty()) {
            MineMessages.tell(src, "No ore overrides set for " + layer + ".");
            return 1;
        }
        List<String> lines = new ArrayList<>();
        lines.add("=== Ore overrides: " + layer + " ===");
        overrides.forEach((block, o) -> lines.add("  " + block + ": weight=" + o.weight()
                + " veinsize=" + o.veinMin() + ".." + o.veinMax()));
        MineMessages.tellLines(src, lines);
        return 1;
    }

    private static int overrideOreWeight(CommandSourceStack src, String layer, String block, int weight) {
        if (badLayer(src, layer)) return 0;
        com.dwurdy.dawnmine.config.DawnmineOverrides.setOreWeight(layer, block, weight);
        MineMessages.tell(src, block + " weight in " + layer + " set to " + weight
                + " (applies at the next /dawnmine reset; run '/dawnmine config overrides save' to persist)");
        return 1;
    }

    private static int overrideOreVeinSize(CommandSourceStack src, String layer, String block, int min, int max) {
        if (badLayer(src, layer)) return 0;
        if (max < min) {
            MineMessages.tell(src, "max must be >= min");
            return 0;
        }
        com.dwurdy.dawnmine.config.DawnmineOverrides.setOreVeinSize(layer, block, min, max);
        MineMessages.tell(src, block + " vein size in " + layer + " set to " + min + ".." + max
                + " (applies at the next /dawnmine reset; run '/dawnmine config overrides save' to persist)");
        return 1;
    }

    private static int overrideOreReset(CommandSourceStack src, String layer, String block) {
        if (badLayer(src, layer)) return 0;
        com.dwurdy.dawnmine.config.DawnmineOverrides.resetOre(layer, block);
        MineMessages.tell(src, block + " in " + layer + " reset to the shipped default"
                + " (applies at the next /dawnmine reset)");
        return 1;
    }

    private static int overrideDensityGet(CommandSourceStack src, String layer) {
        if (badLayer(src, layer)) return 0;
        var value = com.dwurdy.dawnmine.config.DawnmineOverrides.density(layer);
        MineMessages.tell(src, layer + " density = "
                + (value.isPresent() ? value.get() + " (override)" : "(shipped default)"));
        return 1;
    }

    private static int overrideDensitySet(CommandSourceStack src, String layer, double veinsPerCell) {
        if (badLayer(src, layer)) return 0;
        com.dwurdy.dawnmine.config.DawnmineOverrides.setDensity(layer, veinsPerCell);
        MineMessages.tell(src, layer + " density set to " + veinsPerCell
                + " (applies at the next /dawnmine reset; run '/dawnmine config overrides save' to persist)");
        return 1;
    }

    private static int overrideDensityReset(CommandSourceStack src, String layer) {
        if (badLayer(src, layer)) return 0;
        com.dwurdy.dawnmine.config.DawnmineOverrides.resetDensity(layer);
        MineMessages.tell(src, layer + " density reset to the shipped default (applies at the next /dawnmine reset)");
        return 1;
    }

    private static int overrideMobsList(CommandSourceStack src, String layer) {
        if (badLayer(src, layer)) return 0;
        List<String> lines = new ArrayList<>();
        lines.add("=== Mob roster overrides: " + layer + " ===");
        com.dwurdy.dawnmine.config.DawnmineOverrides.mobAdds(layer).forEach(id -> lines.add("  +" + id));
        com.dwurdy.dawnmine.config.DawnmineOverrides.mobRemovals(layer).forEach(id -> lines.add("  -" + id));
        if (lines.size() == 1) {
            lines.add("  (no overrides set)");
        }
        MineMessages.tellLines(src, lines);
        return 1;
    }

    private static int overrideMobsAdd(CommandSourceStack src, String layer, String entity) {
        if (badLayer(src, layer)) return 0;
        com.dwurdy.dawnmine.config.DawnmineOverrides.addMob(layer, entity);
        MineMessages.tell(src, entity + " added to " + layer + "'s mob roster"
                + " (applies to the next encounter spawned there; run '/dawnmine config overrides save' to persist)");
        return 1;
    }

    private static int overrideMobsRemove(CommandSourceStack src, String layer, String entity) {
        if (badLayer(src, layer)) return 0;
        com.dwurdy.dawnmine.config.DawnmineOverrides.removeMob(layer, entity);
        MineMessages.tell(src, entity + " removed from " + layer + "'s mob roster"
                + " (applies to the next encounter spawned there; a composition that requires this"
                + " entity may simply stop spawning rather than spawn without it)");
        return 1;
    }

    private static int overrideMobsReset(CommandSourceStack src, String layer) {
        if (badLayer(src, layer)) return 0;
        com.dwurdy.dawnmine.config.DawnmineOverrides.resetMobs(layer);
        MineMessages.tell(src, layer + "'s mob roster reset to the shipped default");
        return 1;
    }

    private static int overrideDifficultyList(CommandSourceStack src) {
        List<String> lines = new ArrayList<>();
        lines.add("=== Difficulty band overrides ===");
        for (String band : com.dwurdy.dawnmine.encounter.MobLevelScaling.BAND_IDS) {
            var o = com.dwurdy.dawnmine.config.DawnmineOverrides.difficulty(band);
            lines.add("  " + band + ": "
                    + (o.isPresent() ? "health=" + o.get().health() + " damage=" + o.get().damage()
                            + " speed=" + o.get().speed() : "(shipped default)"));
        }
        MineMessages.tellLines(src, lines);
        return 1;
    }

    private static int overrideDifficultySet(CommandSourceStack src, String band, String stat, double multiplier) {
        if (badBand(src, band)) return 0;
        Double health = stat.equals("health") ? multiplier : null;
        Double damage = stat.equals("damage") ? multiplier : null;
        Double speed = stat.equals("speed") ? multiplier : null;
        if (health == null && damage == null && speed == null) {
            MineMessages.tell(src, "Unknown stat '" + stat + "'. Valid: health, damage, speed");
            return 0;
        }
        com.dwurdy.dawnmine.config.DawnmineOverrides.setDifficulty(band, health, damage, speed);
        MineMessages.tell(src, "band " + band + " " + stat + " set to " + multiplier
                + " (applies to newly-spawned mobs immediately; run '/dawnmine config overrides save' to persist)");
        return 1;
    }

    private static int overrideDifficultyReset(CommandSourceStack src, String band) {
        if (badBand(src, band)) return 0;
        com.dwurdy.dawnmine.config.DawnmineOverrides.resetDifficulty(band);
        MineMessages.tell(src, "band " + band + " reset to the shipped default");
        return 1;
    }

    private static int overrideLootList(CommandSourceStack src, String layer) {
        if (badLayer(src, layer)) return 0;
        List<String> lines = new ArrayList<>();
        lines.add("=== Loot overrides: " + layer + " ===");
        com.dwurdy.dawnmine.config.DawnmineOverrides.lootAdds(layer).forEach(e -> lines.add("  +" + e.item()
                + " weight=" + e.weight() + " count=" + e.min() + ".." + e.max()));
        com.dwurdy.dawnmine.config.DawnmineOverrides.lootRemovals(layer).forEach(id -> lines.add("  -" + id));
        if (lines.size() == 1) {
            lines.add("  (no overrides set)");
        }
        MineMessages.tellLines(src, lines);
        return 1;
    }

    private static int overrideLootAdd(CommandSourceStack src, String layer, String item, int weight, int min, int max) {
        if (badLayer(src, layer)) return 0;
        if (max < min) {
            MineMessages.tell(src, "max must be >= min");
            return 0;
        }
        com.dwurdy.dawnmine.config.DawnmineOverrides.addLoot(layer, item, weight, min, max);
        MineMessages.tell(src, item + " added to " + layer + "'s loot"
                + " (applies after the next '/reload'; run '/dawnmine config overrides save' to persist, then '/reload')");
        return 1;
    }

    private static int overrideLootRemove(CommandSourceStack src, String layer, String item) {
        if (badLayer(src, layer)) return 0;
        com.dwurdy.dawnmine.config.DawnmineOverrides.removeLoot(layer, item);
        MineMessages.tell(src, item + " marked removed from " + layer + "'s loot. This only actually"
                + " takes an admin-added item out - a shipped entry cannot be surgically removed from"
                + " the base table without editing the loot_table JSON directly.");
        return 1;
    }

    private static int overrideLootReset(CommandSourceStack src, String layer) {
        if (badLayer(src, layer)) return 0;
        com.dwurdy.dawnmine.config.DawnmineOverrides.resetLoot(layer);
        MineMessages.tell(src, layer + "'s loot overrides cleared (applies after the next '/reload')");
        return 1;
    }

    private static int overridesShow(CommandSourceStack src) {
        List<String> lines = new ArrayList<>();
        lines.add("=== Dawnmine overrides (in-memory; may differ from the saved file until 'save') ===");
        lines.addAll(com.dwurdy.dawnmine.config.DawnmineOverrides.describe());
        MineMessages.tellLines(src, lines);
        return 1;
    }

    private static int overridesSave(CommandSourceStack src) {
        com.dwurdy.dawnmine.config.DawnmineOverrides.save(src.getServer());
        MineMessages.tell(src, "Overrides saved.");
        MineMessages.notifyAdmins(src.getServer(), adminName(src) + " saved dawnmine config overrides");
        return 1;
    }

    private static int overridesReload(CommandSourceStack src) {
        com.dwurdy.dawnmine.config.DawnmineOverrides.load(src.getServer());
        MineMessages.tell(src, "Overrides reloaded from disk; any unsaved in-memory change is discarded.");
        return 1;
    }

    private static String adminName(CommandSourceStack src) {
        return src.getTextName();
    }

    // ------------------------------------------------------------------
    // recover
    // ------------------------------------------------------------------

    private static int recoverCheck(CommandSourceStack src) {
        MineManager manager = MineManager.get(src.getServer());
        MineRunData data = manager.data();
        List<String> lines = new ArrayList<>();
        lines.add("=== Dawnmine recovery check ===");
        lines.add("Status: " + data.status() + "  run: " + (data.runId().isEmpty() ? "(none)" : data.runId()));
        if (data.status() == RunStatus.FAILED) {
            lines.add("Last error: " + data.lastError());
        }
        lines.add("Owned volumes: " + data.ownedVolumes().size()
                + "  frontier regions: " + data.frontierRegions());
        switch (data.status()) {
            case READY -> lines.add("The run looks healthy. If players report a broken entrance, "
                    + "'/dawnmine recover repair' re-checks the arrival pad.");
            case UNINITIALIZED -> lines.add("No run exists. '/dawnmine setup initialize' creates one.");
            case FAILED -> lines.add("Setup failed earlier. '/dawnmine recover repair' retries it safely "
                    + "(only mine-owned state is touched).");
            case RESETTING -> lines.add("A daily reset is in progress; it finishes on its own. "
                    + "'/dawnmine reset status' shows progress and '/dawnmine reset retry' re-arms a halt.");
            case INITIALIZING -> lines.add("A setup was left unfinished - usually after a restart. "
                    + "'/dawnmine recover repair' completes it.");
        }
        lines.add("Recovery never clears blocks outside recorded mine-owned volumes and");
        lines.add("never touches the factions mine or other dimensions.");
        MineMessages.tellLines(src, lines);
        return 1;
    }

    private static int recoverRepair(CommandSourceStack src) {
        MineManager manager = MineManager.get(src.getServer());
        List<MineManager.Step> steps = manager.recoverRepair();
        reportSteps(src, "=== Dawnmine recovery ===", steps);
        boolean ok = steps.stream().allMatch(MineManager.Step::ok);
        MineMessages.tell(src, ok
                ? "Recovery finished - confirm with '/dawnmine setup validate' and '/dawnmine status'."
                : "Recovery could not finish - fix the failed step's blocker, then retry.");
        return ok ? 1 : 0;
    }

    // ------------------------------------------------------------------
    // daily reset (M7)
    // ------------------------------------------------------------------

    private static int census(CommandSourceStack src) {
        String refusal = com.dwurdy.dawnmine.census.CensusService.start(src);
        if (refusal != null) {
            src.sendFailure(net.minecraft.network.chat.Component.literal(refusal));
            return 0;
        }
        return 1;
    }

    private static int resetStatus(CommandSourceStack src) {
        MineMessages.tellLines(src, MineDailyReset.get(src.getServer()).statusLines());
        return 1;
    }

    private static int resetNow(CommandSourceStack src) {
        return switch (MineDailyReset.get(src.getServer()).requestManualReset()) {
            case STARTED -> {
                MineMessages.tell(src, "Daily reset started: entry is locked, occupants are evacuated, "
                        + "and mine-owned state is being restored. Track with '/dawnmine reset status'.");
                yield 1;
            }
            case ALREADY_RUNNING -> {
                MineMessages.tell(src, "A daily reset is already running - see '/dawnmine reset status'.");
                yield 0;
            }
            case REJECTED -> {
                MineMessages.tell(src, "No run exists to reset yet; '/dawnmine setup initialize' creates one.");
                yield 0;
            }
        };
    }

    private static int resetRetry(CommandSourceStack src) {
        if (MineDailyReset.get(src.getServer()).retryReset()) {
            MineMessages.tell(src, "Daily reset retries re-armed; the scheduler continues automatically. "
                    + "Watch '/dawnmine reset status'.");
            return 1;
        }
        MineMessages.tell(src, "No daily reset is in progress right now.");
        return 0;
    }

    private static void reportSteps(CommandSourceStack src, String header, List<MineManager.Step> steps) {
        List<String> lines = new ArrayList<>();
        lines.add(header);
        for (MineManager.Step step : steps) {
            lines.add((step.ok() ? " [ok]   " : " [!!]   ") + step.name() + ": " + step.detail());
        }
        MineMessages.tellLines(src, lines);
    }
}
