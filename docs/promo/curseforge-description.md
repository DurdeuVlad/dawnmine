![Dawnmine](https://media.forgecdn.net/attachments/2449/840/banner-png.png)

**Dawnmine gives your whole server one shared mine that is rebuilt every dawn.** Players right-click a lodestone and arrive in a mine in its own dimension. Everyone online explores the same mine that day: four layers deep, with your pack's ores in the walls, mobs that get stronger the deeper you go, and guarded vaults. At 06:00 everyone is moved out with their gear and a brand new mine is built.

Most mining mods add more caves to the overworld, where the good ores near spawn are gone in a week. Dawnmine resets the mine every day, so there is always fresh ore, and puts every player in the same mine, so mining becomes something your server does together.

## How a day in the mine works

| | |
|---|---|
| **Enter** | Staff bind one overworld lodestone with `/dawnmine teleporter bind x y z`. Players right-click it, or use `/dawnmine enter`, and arrive in a timbered mining camp facing the Mine Gate. |
| **Explore** | Caverns, tunnels, rail mineshafts and foreman's offices, plus mineshafts and mod structures fitted into each run. All of it is generated before entry opens, so nothing loads in while you explore. |
| **Descend** | Upper Galleries, Middle Descent, Chaos Depths and a netherrack layer at the bottom. Each layer connects to the next through a main descent, and every staircase foot is a checkpoint you can travel back to. |
| **Leave** | `/dawnmine leave` takes you back to the surface with everything you carry. At reset you are evacuated automatically, inventory included. |

## Deeper means richer, and deadlier

- **Four layers:** stone caverns in the Upper Galleries, deepslate halls in the Middle Descent, blackstone and quartz in the Chaos Depths, then netherrack and basalt at the very bottom.
- **36 ore types:** built against the Rustic Craft 2 pack, where every ore it ships, vanilla and modded, is placed by depth and rarity. The ore catalog lives in config.
- **Leveled mobs:** mine encounters carry a colored `Lv. N` nametag (yellow up to 5, gold up to 8, red beyond). From level 3 they gain health, damage and speed, up to +120% health, +100% damage and +40% speed. Teams are the intended way to push the deepest layers.
- **Loot along the routes:** crates and barrels in the caverns, and gold-trimmed vault chests guarded by higher-level mobs.

## A new mine, every day

- The mine resets daily at **06:00** by default. Hour, minute and time zone are config values.
- Players inside get warnings **15, 5 and 1 minute** before, then entry locks.
- Everyone is moved to the surface **with their full inventory**, the old mine is cleared and exactly one new mine is built.
- After server downtime, Dawnmine catches up with exactly one reset instead of several.
- Your **Foreman's Dispatch** is personal storage that survives every reset. Open it at the hub, at any checkpoint or at the surface depot.

## A camp at the top, checkpoints on the way down

- **The hub** is a timbered mining camp. Players arrive facing the Mine Gate, with the Surface Lift back to the overworld, the Foreman's Dispatch booth and a Depth Board that shows all four layers.
- **Checkpoints** sit at every staircase foot on the Middle Descent, Chaos Depths and Nether Layer: a lit timber pad with a Dispatch barrel and a lodestone home. The first player to step on one opens it for the whole server. `/dawnmine checkpoints` lists the ones found today, and `/dawnmine checkpoint <id>` takes you there.
- **Structures in the mine.** Each run fits vanilla mineshafts onto open cave floors, and places structures from Valhelsia Structures, YUNG's Better Mineshafts, YUNG's Better Dungeons and Repurposed Structures when those mods are installed. The list lives in the `structureSites` config, and structure chests use the layer's own loot table.

## Fair play, enforced on the server

- Only the mine's generated ores can be broken. Walls, floors and rooms can't be dug through.
- Only ordinary and soul torches and ladders can be placed.
- No PvP anywhere in the mine.

## For server owners and modpack makers

- **Server side only.** Players join with a normal client and install nothing.
- **Touches nothing else.** Everything lives in the `dawnmine:mine` dimension. The overworld, spawn and your other dimensions are never edited, and the mod never builds overworld blocks.
- **Guided setup.** `/dawnmine setup guide` marks each step `[done]`, `[next]` or `[todo]` and names the exact command to run.
- **Self-healing.** If a boot interrupts setup or a reset halts, `/dawnmine recover check` explains it and `/dawnmine recover repair` fixes only mine-owned state.
- **Config with bounds.** `/dawnmine config get` or `set` or `world/serverconfig/dawnmine-server.toml`, validated on every change.

| Command | Who | What it does |
| --- | --- | --- |
| `/dawnmine enter` | anyone | Go into today's mine |
| `/dawnmine leave` | anyone | Return to the surface with your inventory |
| `/dawnmine dispatch` | anyone | Open your Foreman's Dispatch at the hub, a checkpoint or the surface depot |
| `/dawnmine checkpoints` | anyone | List the checkpoints found today |
| `/dawnmine checkpoint id` | anyone | Travel to a checkpoint someone has found |
| `/dawnmine progression` | anyone | See what your finds can be turned into |
| `/dawnmine status` | anyone | Today's run, entry state and the next reset |
| `/dawnmine setup guide` | op 2 | Step-by-step setup with the next command to run |
| `/dawnmine teleporter bind x y z` | op 2 | Make an overworld lodestone the way in |
| `/dawnmine reset status`, `now` or `retry` | op 2 | Inspect or run the daily reset |
| `/dawnmine config get` or `set` | op 2 | Read or change config with validation |
| `/dawnmine recover check` or `repair` | op 2 | Diagnose and repair mine-owned state |

## Setup

1. Put `dawnmine-<version>.jar` in the server's `mods/` folder and start the server once.
2. Run `/dawnmine setup guide` and follow it: `setup validate`, then `setup initialize`, then `status`.
3. Place a lodestone where players should enter and run `/dawnmine teleporter bind <x> <y> <z>` on it.
4. Wait until `/dawnmine status` shows entry open. From then on the mine rebuilds itself every day.

## Requirements

- Minecraft **1.21.1**, NeoForge **21.1.248+**, Java 21.
- Server side only. No client install.
- Built and tested on the **Rustic Craft 2** pack (2.2.2 and the 2.2.3 test build). Other NeoForge 1.21.1 packs can map their own ores in the catalog config; that is untested, so reports are welcome.

## FAQ

**Do players lose items at reset?** No. Everyone inside is moved to the surface with their inventory, and the Foreman's Dispatch is kept across resets.

**Does it change my overworld?** No. Everything happens in `dawnmine:mine`. Even the entry lodestone is one your staff places.

**Is it hard?** The upper layer is gentle. Mobs scale up with depth, and the deepest layers are meant for groups.

***

Source and issues: [https://github.com/DurdeuVlad/dawnmine](https://github.com/DurdeuVlad/dawnmine). License: LGPL-3.0.

Modpacks: free to include in any modpack, public or private. No need to ask.

Found a bug, or have an idea for this mod? Tell us in the [Dwurdy Workshop Discord](https://discord.gg/JEEffxDDMW), where we maintain it. Developers, testers, 3D modellers and 2D artists are welcome, and any help is appreciated.

We also maintain: [Create: Contour](https://www.curseforge.com/minecraft/mc-mods/create-contour), [Dungeon World](https://www.curseforge.com/minecraft/mc-mods/dungeon-world), [Dwurdy Sharks](https://www.curseforge.com/minecraft/mc-mods/dwurdy-sharks), [Gatehouse](https://www.curseforge.com/minecraft/mc-mods/gatehousemc), [HeapHammer](https://www.curseforge.com/minecraft/mc-mods/heaphammer), [ItemGraph](https://www.curseforge.com/minecraft/mc-mods/itemgraph), [Lifepath](https://www.curseforge.com/minecraft/mc-mods/lifepath), [Straja](https://www.curseforge.com/minecraft/mc-mods/straja).
