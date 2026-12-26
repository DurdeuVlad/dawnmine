package com.dwurdy.dawnmine.paper;

import com.dwurdy.dawnmine.cave.CheckpointSites;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** {@code /dawnmine}, with the same words as in the mod. */
@SuppressWarnings("UnstableApiUsage")
final class DawnmineCommand implements BasicCommand {
    private static final List<String> FOR_PLAYERS = List.of("help", "status", "enter", "leave", "progression",
            "checkpoints", "checkpoint", "dispatch");
    private static final List<String> FOR_STAFF = List.of("setup", "teleporter", "config", "reset", "encounters", "recover");

    private final DawnminePlugin plugin;
    private final MineRun run;
    private final Travel travel;
    private final DailyReset schedule;
    private final Settings settings;
    private final TuningCommand tuning;

    DawnmineCommand(DawnminePlugin plugin, MineRun run, Travel travel, DailyReset schedule) {
        this.plugin = plugin;
        this.run = run;
        this.travel = travel;
        this.schedule = schedule;
        settings = plugin.settings();
        tuning = new TuningCommand(plugin.tuning(), plugin.encounters());
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        String verb = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        if (FOR_STAFF.contains(verb) && !sender.hasPermission(DawnminePlugin.ADMIN)) {
            sender.sendPlainMessage("Only staff can use '/dawnmine " + verb + "'.");
            return;
        }
        if (run.world() == null && !verb.equals("help") && !verb.equals("config")) {
            sender.sendPlainMessage("The mine's world is missing on this server; the log says more.");
            return;
        }
        // The one the command is for, so that "/execute as <player> run dawnmine enter" works.
        Player player = source.getExecutor() instanceof Player executor ? executor : null;
        switch (verb) {
            case "help" -> help(sender);
            case "status" -> status(sender);
            case "enter", "leave", "exit", "checkpoint", "dispatch" -> {
                if (player == null) {
                    sender.sendPlainMessage("Only a player in the game can do that.");
                } else if (verb.equals("enter")) {
                    travel.enter(player);
                } else if (verb.equals("dispatch")) {
                    plugin.dispatch().open(player);
                } else if (!verb.equals("checkpoint")) {
                    leave(player);
                } else if (args.length < 2) {
                    checkpoints(sender, player);
                } else {
                    travel.toCheckpoint(player, args[1]);
                }
            }
            case "checkpoints" -> checkpoints(sender, player);
            case "progression" -> Guide.lines(settings.resetDays()).forEach(sender::sendMessage);
            case "setup" -> setup(sender, word(args, 1));
            case "teleporter" -> teleporter(sender, player, args);
            case "config" -> config(sender, args);
            case "reset" -> reset(sender, word(args, 1));
            case "encounters" -> encounters(sender, player, args);
            case "recover" -> recover(sender, word(args, 1));
            default -> sender.sendPlainMessage("Unknown: '/dawnmine " + verb + "'. '/dawnmine help' lists everything.");
        }
    }

    private static String word(String[] args, int index) {
        return index < args.length ? args[index].toLowerCase(Locale.ROOT) : "";
    }

    private void help(CommandSender sender) {
        tell(sender, "=== Dawnmine ===", "One mine shared by everyone on the server, new " + settings.resetDays().rhythm() + ".",
                "  /dawnmine status - is the mine open, and where is the Foreman?",
                "  /dawnmine enter - go into the mine",
                travel.lodestone() == null ? null : "    or right-click the entry lodestone on the surface",
                "  /dawnmine leave - back to the surface with everything you carry",
                "  /dawnmine progression - which layer holds what, and the pickaxe it takes",
                "  /dawnmine checkpoints - the nearest way down, and the checkpoints you can travel to",
                "  /dawnmine checkpoint <id> - travel to one of them",
                "  /dawnmine dispatch - open your private storage, the Foreman's Dispatch, in the hub or at a checkpoint");
        if (sender.hasPermission(DawnminePlugin.ADMIN)) {
            tell(sender, "Staff (permission " + DawnminePlugin.ADMIN + "):",
                    "  /dawnmine setup initialize - create the mine",
                    "  /dawnmine teleporter bind [x y z] - link a lodestone in the overworld as the way in",
                    "  /dawnmine teleporter unbind - remove that link",
                    "  /dawnmine config - every setting; then get, set, add, remove, reset or reload",
                    "  /dawnmine config ore|density|mobs|difficulty|loot - change what the layers hold",
                    "  /dawnmine config overrides - all of those changes",
                    "  /dawnmine encounters - monsters; 'encounters wake' wakes those around you",
                    "  /dawnmine reset status - when the next reset is",
                    "  /dawnmine reset now - make a new mine now",
                    "  /dawnmine recover check - count the blocks that differ from the plan",
                    "  /dawnmine recover repair - make this mine again as it was planned");
        }
    }

    private void status(CommandSender sender) {
        String closed = travel.closed();
        sender.sendPlainMessage(closed != null ? closed : "The Dawnmine is open! Use '/dawnmine enter'"
                + (travel.lodestone() == null ? "." : " or right-click the lodestone on the surface."));
        String foreman = plugin.foreman().whereabouts();
        if (!foreman.isEmpty()) {
            sender.sendPlainMessage(foreman);
        }
        if (sender.hasPermission(DawnminePlugin.ADMIN)) {
            List<Player> inside = run.world().getPlayers();
            tell(sender, "[staff] " + run.describe(),
                    "[staff] Players inside: " + inside.size() + (inside.isEmpty() ? "" : " ("
                            + String.join(", ", inside.stream().map(Player::getName).toList()) + ")"),
                    "[staff] Checkpoints found: " + run.found().size()
                            + (run.planned() ? " of " + run.terrain().checkpoints.sites().size() : ""),
                    "[staff] Next reset: " + schedule.describe());
        }
    }

    private void leave(Player player) {
        if (!travel.isInside(player)) {
            player.sendPlainMessage("You are not in the Dawnmine.");
            return;
        }
        travel.surface(player);
    }

    private void checkpoints(CommandSender sender, Player player) {
        String closed = travel.closed();
        if (closed != null) {
            sender.sendPlainMessage(closed);
            return;
        }
        if (player != null && travel.isInside(player)) {
            sender.sendPlainMessage(travel.wayDown(player));
        }
        if (settings.word("checkpointTravel").equals("off")) {
            sender.sendPlainMessage("Travel to checkpoints is switched off on this server; you have to walk.");
            return;
        }
        List<CheckpointSites.Site> open = travel.destinations();
        if (open.isEmpty()) {
            sender.sendPlainMessage("Nobody has reached a checkpoint yet this run. Every staircase down ends at one: "
                    + "a timber pad with a barrel and a lodestone. The first player to step on it opens it for "
                    + "everyone.");
            return;
        }
        sender.sendPlainMessage("Checkpoints open to everyone:");
        open.stream()
                .sorted(Comparator.comparingInt(Travel::depth).thenComparing(CheckpointSites.Site::id))
                .forEach(site -> sender.sendPlainMessage("  " + site.label() + ", about " + Travel.depth(site)
                        + " blocks below the hub: /dawnmine checkpoint " + site.id()));
    }

    private void setup(CommandSender sender, String what) {
        if (!what.equals("initialize")) {
            tell(sender, run.status() == MineRun.Status.UNINITIALIZED
                            ? "1. '/dawnmine setup initialize' creates the mine. It takes several minutes in the "
                            + "background; everyone is told when it opens."
                            : "1. Done: the mine exists. " + run.describe(),
                    travel.lodestone() == null
                            ? "2. If you want a way in without a command: place a lodestone in the overworld, look at it "
                            + "and run '/dawnmine teleporter bind'."
                            : "2. Done: the lodestone at " + Travel.blockPos(travel.lodestone()) + " is linked.",
                    "3. '/dawnmine config' shows every rule you can change. Next reset: " + schedule.describe());
        } else if (run.status() != MineRun.Status.UNINITIALIZED) {
            sender.sendPlainMessage("The mine exists already. " + run.describe());
        } else {
            run.start(MineRun.Work.GENERATE);
            sender.sendPlainMessage("The mine is now built in the background, which takes several minutes; you can keep "
                    + "playing. Everyone is told when it opens, and '/dawnmine status' shows the progress.");
        }
    }

    private void teleporter(CommandSender sender, Player player, String[] args) {
        switch (word(args, 1)) {
            case "bind" -> {
                if (player == null) {
                    sender.sendPlainMessage("Only a player next to the lodestone can link it.");
                    return;
                }
                Block looked = player.getTargetBlockExact(6);
                try {
                    int[] at = args.length >= 5
                            ? Stream.of(args).skip(2).limit(3).mapToInt(Integer::parseInt).toArray()
                            : looked == null ? null : new int[] {looked.getX(), looked.getY(), looked.getZ()};
                    sender.sendPlainMessage(at == null ? "Look at the lodestone, or name its place: "
                            + "/dawnmine teleporter bind <x> <y> <z>" : travel.bind(player, at[0], at[1], at[2]));
                } catch (NumberFormatException e) {
                    sender.sendPlainMessage("Write the place as three whole numbers: "
                            + "/dawnmine teleporter bind <x> <y> <z>");
                }
            }
            case "unbind" -> sender.sendPlainMessage(travel.unbind());
            default -> sender.sendPlainMessage(travel.lodestone() == null
                    ? "No lodestone is linked. Look at one in the overworld and run '/dawnmine teleporter bind'."
                    : "Linked lodestone: " + Travel.blockPos(travel.lodestone()) + ".");
        }
    }

    private void config(CommandSender sender, String[] args) {
        String action = word(args, 1);
        if (action.isEmpty() || action.equals("get") && args.length < 3) {
            for (String name : Settings.names()) {
                sender.sendPlainMessage("  " + name + " = " + settings.shown(Settings.find(name)));
            }
            sender.sendPlainMessage("'/dawnmine config get <name>' explains one of them.");
            return;
        }
        if (action.equals("reload")) {
            settings.load();
            sender.sendPlainMessage("config.yml is read again. Wrong values are named in the server log.");
            return;
        }
        if (TuningCommand.TOPICS.contains(action)) {
            tuning.tell(sender, List.of(args).subList(1, args.length).toArray(String[]::new));
            return;
        }
        Settings.Key key = args.length < 3 ? null : Settings.find(args[2]);
        if (key == null) {
            sender.sendPlainMessage(args.length < 3 ? "Usage: /dawnmine config get|set|add|remove|reset <name> [value]"
                    : "There is no setting '" + args[2] + "'. '/dawnmine config' lists them all.");
            return;
        }
        String value = args.length < 4 ? "" : String.join(" ", List.of(args).subList(3, args.length));
        try {
            switch (action) {
                case "get" -> tell(sender, key.name() + " = " + settings.shown(key) + ": " + key.doc() + ".",
                        "Allowed: " + key.allowed() + ". " + key.timing().text);
                case "set" -> {
                    if (value.isEmpty()) {
                        sender.sendPlainMessage("Which value? Allowed: " + key.allowed() + ".");
                        return;
                    }
                    settings.set(key, value);
                    changed(sender, key);
                }
                case "reset" -> {
                    settings.reset(key);
                    changed(sender, key);
                }
                case "add", "remove" -> {
                    if (!key.isList() || value.isEmpty()) {
                        sender.sendPlainMessage(key.isList() ? "Which entry?" : key.name()
                                + " is not a list; use '/dawnmine config set " + key.name() + " <value>'.");
                    } else if (settings.change(key, value, action.equals("add"))) {
                        changed(sender, key);
                    } else {
                        sender.sendPlainMessage("Nothing to do: " + key.name() + " = " + settings.shown(key) + ".");
                    }
                }
                default -> sender.sendPlainMessage("Use get, set, add, remove, reset or reload.");
            }
        } catch (IllegalArgumentException e) {
            sender.sendPlainMessage("Not changed: " + e.getMessage() + ". Allowed: " + key.allowed() + ".");
        }
    }

    private void changed(CommandSender sender, Settings.Key key) {
        plugin.getSLF4JLogger().info("{} set {} to {}", sender.getName(), key.name(), settings.shown(key));
        sender.sendPlainMessage(key.name() + " = " + settings.shown(key) + ". " + key.timing().text);
    }

    private void encounters(CommandSender sender, Player player, String[] args) {
        if (!run.open()) {
            sender.sendPlainMessage(travel.closed());
        } else if (!word(args, 1).equals("wake")) {
            plugin.encounters().describe().forEach(sender::sendPlainMessage);
        } else if (player == null || !travel.isInside(player)) {
            sender.sendPlainMessage("Stand in the mine to wake the monsters around you.");
        } else {
            sender.sendPlainMessage("Woke " + plugin.encounters().wake(player.getLocation(), Integer.MAX_VALUE)
                    + " place(s).");
        }
    }

    private void recover(CommandSender sender, String what) {
        if (!what.equals("check") && !what.equals("repair")) {
            tell(sender, run.describe(), "'/dawnmine recover check' counts the blocks that are not as planned.",
                    "'/dawnmine recover repair' makes this mine again: same caves, all ores, chests and monsters back.");
        } else if (run.busy() || !run.open()) {
            sender.sendPlainMessage("Not now. " + run.describe());
        } else if (what.equals("check")) {
            run.start(MineRun.Work.VERIFY);
            sender.sendPlainMessage("Comparing the mine with its plan; the result comes in a minute or two.");
        } else {
            sender.sendPlainMessage("Repairing the mine; everyone inside is brought to the surface.");
            plugin.reset("A repair by " + sender.getName(), true);
        }
    }

    private void reset(CommandSender sender, String what) {
        if (!what.equals("now")) {
            tell(sender, "Next reset: " + schedule.describe() + ".", run.describe());
        } else if (run.status() != MineRun.Status.READY || run.busy()) {
            sender.sendPlainMessage("Not now. " + run.describe());
        } else {
            sender.sendPlainMessage("Making a new mine.");
            plugin.reset("A reset by " + sender.getName(), false);
        }
    }

    private static void tell(CommandSender sender, String... lines) {
        for (String line : lines) {
            if (line != null) {
                sender.sendPlainMessage(line);
            }
        }
    }

    @Override
    public Collection<String> suggest(CommandSourceStack source, String[] args) {
        boolean staff = source.getSender().hasPermission(DawnminePlugin.ADMIN);
        List<String> options = new ArrayList<>();
        if (args.length <= 1) {
            options.addAll(FOR_PLAYERS);
            if (staff) {
                options.addAll(FOR_STAFF);
            }
        } else if (args.length == 2 && word(args, 0).equals("checkpoint")) {
            if (run.open()) {
                travel.destinations().forEach(site -> options.add(site.id()));
            }
        } else if (staff) {
            options.addAll(forStaff(args));
        }
        String typed = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(option -> option.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }

    private static Collection<String> forStaff(String[] args) {
        String verb = word(args, 0);
        if (args.length == 2) {
            return switch (verb) {
                case "setup" -> List.of("initialize");
                case "teleporter" -> List.of("bind", "unbind", "status");
                case "reset" -> List.of("status", "now");
                case "encounters" -> List.of("status", "wake");
                case "recover" -> List.of("check", "repair");
                case "config" -> Stream.concat(Stream.of("get", "set", "add", "remove", "reset", "reload"),
                        TuningCommand.TOPICS.stream()).toList();
                default -> List.of();
            };
        }
        if (!verb.equals("config")) {
            return List.of();
        }
        if (TuningCommand.TOPICS.contains(args[1])) {
            return TuningCommand.suggest(List.of(args).subList(1, args.length).toArray(String[]::new));
        }
        if (args.length == 3) {
            boolean lists = args[1].equals("add") || args[1].equals("remove");
            return Settings.names().stream().filter(name -> !lists || Settings.find(name).isList()).toList();
        }
        Settings.Key key = Settings.find(args[2]);
        return args.length == 4 && args[1].equals("set") && key != null && key.standard() instanceof Boolean
                ? List.of("true", "false") : List.of();
    }
}
