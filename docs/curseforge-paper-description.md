**Dawnmine Lite gives your whole server one shared mine that is rebuilt every dawn. It is the plugin version of the Dawnmine mod: players need nothing installed.** Everyone explores the same mine that day, in a world of its own: four layers deep, with ores in the walls, monsters that get stronger the deeper you go, guarded chests, and one boss at the bottom. At 06:00 everyone is moved out with their gear and a brand new mine is built.

Your overworld stays whole: players dig in the mine, and the mine comes back.

## How a day in the mine works

| | |
|---|---|
| **Enter** | Type `/dawnmine enter`, or right-click a lodestone that staff linked. You arrive in a timbered mining camp facing the Mine Gate. |
| **Explore** | Caverns, tunnels, mineshafts, geodes, ruins and camps. The whole mine is made before it opens, so nothing loads in while you explore. |
| **Descend** | Upper Galleries, Middle Descent, Chaos Depths and the Nether Layer. Every staircase ends at a checkpoint that the whole server can travel to once somebody has found it. |
| **Fight** | Monsters carry a level, and the Foreman waits in the deepest layer. He grows with the number of players, and everyone who fought him gets their own loot. |
| **Leave** | `/dawnmine leave` takes you back with everything you carry. At the reset you are brought out automatically. |

Everybody also has a private storage, the Foreman's Dispatch, which survives every reset.

## Your rules

Out of the box only ores can be broken, only torches and ladders can be placed, and players can't hurt each other. All of it can be changed in `config.yml` or in game with `/dawnmine config`:

- **PvP:** off, everywhere, or only in some layers, with a lock that keeps players from teleporting out of a fight.
- **Building:** which blocks can be broken and placed, explosions, buckets and fire.
- **The mine:** its size, stairs, caves, mineshafts, chests and monsters, and the ores of each layer.
- **The reset:** every day, only on some weekdays, or only when you say so.
- **The Foreman, monsters and loot:** health, damage, which monsters live where, and what is in the chests.

The hub and the checkpoints always stay safe.

## Set it up

1. Put the jar in `plugins/` and start the server.
2. Run `/dawnmine setup initialize`. The mine is built in the background in about 5 to 10 minutes, and everybody is told when it opens.
3. For a way in without a command, look at a lodestone in the overworld and run `/dawnmine teleporter bind`.

Permissions: `dawnmine.enter`, `dawnmine.checkpoint` and `dawnmine.admin`.

## Good to know

- **Needs Paper** or a server based on it, not Spigot. One jar runs on Paper 1.21.11, 26.1.2 and 26.3.
- **Players on other versions** can join through ViaVersion and ViaBackwards. Tested with 1.20.4 and 1.21.1 on a 1.21.11 server.
- **This is a beta.** It was tested with up to 20 bot players at once, and not yet by a group of real people. Try it on a copy of your server first, and tell us what you find.
- **No integration with other mods or plugins.** The [Dawnmine mod](https://www.curseforge.com/minecraft/mc-mods/dawnmine) for NeoForge and Forge adds the ores, monsters and structures of other mods to the mine. Dawnmine Lite has the vanilla ones. The mod and the plugin build the same mine, and most pictures here were taken with the mod.
- **You can take it away again:** stop the server and remove the jar. Your other worlds are not touched.
- **A reset** takes about 100 seconds on four cores and works in small steps of about 15 ms per tick, so the rest of the server plays on.

***

Setup and all differences from the mod: [plugin guide](https://github.com/DurdeuVlad/dawnmine/blob/main/paper/README.md). All settings: [settings list](https://github.com/DurdeuVlad/dawnmine/blob/main/docs/settings.md). Source: [https://github.com/DurdeuVlad/dawnmine](https://github.com/DurdeuVlad/dawnmine). License: LGPL-3.0.

Found a bug, or have an idea? Tell us in the [Dwurdy Workshop Discord](https://discord.gg/JEEffxDDMW), where we maintain it.
