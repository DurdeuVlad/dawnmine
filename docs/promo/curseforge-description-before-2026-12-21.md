<!-- CurseForge description of Dawnmine (project 1787774) as it was on 2026-12-21, before the marketing revamp. Blank lines normalized; the long link table is shortened to mod names. -->
<!-- Old summary: "A shared daily mine for your server. Every 24 hours a new cave world is generated, and every player enters the same one." Old gallery: empty. -->

# Dawnmine

A server-side mod that gives your server one shared underground mine. A new mine is generated every 24 hours in its own dimension, and every player enters the same one.

## How it works

Players enter from a teleporter bound to a lodestone and arrive in a hub. From there they follow cave tunnels, caverns and mineshafts, mine ores by depth, and bank their loot at checkpoints. The deeper they go, the rarer the ores and the tougher the mobs. Every day at 06:00 (configurable) players are evacuated with their inventories intact, the old mine is removed and a new one is generated.

The whole mine, about 16,000 chunk columns, is generated before entry opens, so nothing loads while players explore. Generation also runs ahead of players as they move.

## Features

*   One seed per day, shared by all players.
*   Terrain uses vanilla noise caves, carvers, aquifers and mineshafts.
*   Three depth bands: Upper Galleries, Middle Descent and Chaos Depths. Lower bands have rarer ores, quartz, lava pockets and tougher encounters.
*   Checkpoints are safe spots to rest, travel between, and store loot in your personal Foreman's Dispatch. The Dispatch persists across resets.
*   Reset time, warnings and evacuation are configurable.
*   Server-side only. Players join with a normal client and install nothing.
*   The mine is its own dimension (`dawnmine:mine`). The Overworld, spawn and your other dimensions are never changed.

## Structure integrations

Dawnmine can place structures from these mods inside the mine. Set them in `structureSites` in `dawnmine-common.toml` as `modid:structure_id=count`. Placement is deterministic per run and only happens deep underground. A structure is rejected if it would touch corridors, rooms, the hub, checkpoints, safe zones or ore veins, so it never cuts into the mine. Missing mods are skipped. Vanilla mineshafts are always included, and structure loot chests are restocked with ores that suit the area.

| Mod | Link |
| --- | --- |
| YUNG's Better Mineshafts (NeoForge) | https://www.curseforge.com/minecraft/mc-mods/yungs-better-mineshafts-neoforge |
| YUNG's Better Dungeons (NeoForge) | https://www.curseforge.com/minecraft/mc-mods/yungs-better-dungeons-neoforge |
| Repurposed Structures (NeoForge/Forge) | https://www.curseforge.com/minecraft/mc-mods/repurposed-structures |
| YUNG's API (NeoForge), required library | https://www.curseforge.com/minecraft/mc-mods/yungs-api-neoforge |
| Valhelsia Structures | https://www.curseforge.com/minecraft/mc-mods/valhelsia-structures |

## Setup (server admins)

1.  Put `dawnmine-<version>.jar` in the server's `mods/` folder and start the server once.
2.  Run `/dawnmine setup guide`. It walks you through `validate`, `initialize` and `status`.
3.  Stand near a lodestone and run `/dawnmine teleporter bind <x> <y> <z>`. Players touch it to descend.
4.  The mine now resets daily at 06:00 and regenerates itself.

## Player commands

*   `/dawnmine enter`: go into the shared mine (or touch the surface teleporter).
*   `/dawnmine checkpoints` and `/dawnmine checkpoint <id>`: travel between safe zones.
*   `/dawnmine dispatch`: open your Foreman's Dispatch at a checkpoint.
*   `/dawnmine leave`: return to the surface.
*   `/dawnmine progression`: see what your finds can be forged into.

## Requirements

*   Minecraft 1.21.1, NeoForge 21.1.248 or newer, Java 21.
*   Server-side only. No client install.
*   Built and tested on the Rustic Craft 2 pack. The ore catalog and structure list are set in config, so other NeoForge 1.21.1 packs can use them.

## FAQ

**Does it change the Overworld or other dimensions?** No. Everything lives in `dawnmine:mine`.

**Do players lose items on reset?** No. Evacuation keeps inventories, and the Foreman's Dispatch persists across resets.

**Can I use it without Rustic Craft 2?** It was built and tested on Rustic Craft 2. Other NeoForge 1.21.1 packs can map the ore catalog in config. That is untested, so reports are welcome.

***

Source and issues: [https://github.com/DurdeuVlad/dawnmine](https://github.com/DurdeuVlad/dawnmine). License: LGPL-3.0.

Found a bug, or have an idea for this mod? Tell us in the [Dwurdy Workshop Discord](https://discord.gg/JEEffxDDMW), where we maintain it. Developers, testers, 3D modellers and 2D artists are welcome, and any help is appreciated.

We also maintain: [Create: Contour](https://www.curseforge.com/minecraft/mc-mods/create-contour), [Dungeon World](https://www.curseforge.com/minecraft/mc-mods/dungeon-world), [Dwurdy Sharks](https://www.curseforge.com/minecraft/mc-mods/dwurdy-sharks), [Gatehouse](https://www.curseforge.com/minecraft/mc-mods/gatehousemc), [HeapHammer](https://www.curseforge.com/minecraft/mc-mods/heaphammer), [ItemGraph](https://www.curseforge.com/minecraft/mc-mods/itemgraph), [Lifepath](https://www.curseforge.com/minecraft/mc-mods/lifepath), [Straja](https://www.curseforge.com/minecraft/mc-mods/straja).
