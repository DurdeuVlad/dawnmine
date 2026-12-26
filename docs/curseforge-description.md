![Dawnmine](https://media.forgecdn.net/attachments/2500/255/dawnmine-banner-versions-png.png)

**Dawnmine gives your whole server one shared mine that is rebuilt every dawn.** Players right-click a lodestone and arrive in a mine in its own dimension. Everyone online explores the same mine that day: four layers deep, with your pack's ores in the walls, mobs that get stronger the deeper you go, guarded vaults, and one boss at the bottom. At 06:00 everyone is moved out with their gear and a brand new mine is built.

Most mining mods add more caves to the overworld, where the good ores near spawn are gone in a week. Dawnmine resets the mine every day, so there is always fresh ore, and puts every player in the same mine, so mining becomes something your server does together.

## How a day in the mine works

| | |
|---|---|
| **Enter** | Players type `/dawnmine enter`, or right-click an overworld lodestone that staff linked with `/dawnmine teleporter bind x y z`, and arrive in a timbered mining camp facing the Mine Gate. |
| **Explore** | Caverns, tunnels, rail mineshafts and foreman's offices, plus mineshafts and mod structures fitted into each run. All of it is generated before entry opens, so nothing loads in while you explore. |
| **Descend** | Upper Galleries, Middle Descent, Chaos Depths and a netherrack layer at the bottom. Lamp trails lead from the Mine Gate to the staircases of the first layer, and `/dawnmine checkpoints` points to the nearest way down on every layer. Every staircase foot is a checkpoint you can travel back to. |
| **Leave** | `/dawnmine leave` takes you back to the surface with everything you carry. At reset you are evacuated automatically, inventory included. |

## Deeper means richer, and deadlier

- **Four layers:** stone caverns in the Upper Galleries, deepslate halls in the Middle Descent, blackstone and quartz in the Chaos Depths, then netherrack and basalt at the very bottom.
- **Your pack's ores:** all vanilla ores, plus the ores of every installed mod that uses the common ore tags (`c:ores`). The pickaxe an ore needs decides its layer. End ores and ores that need more than a diamond pickaxe stay out, so the mine never replaces your pack's late game.
- **Leveled mobs:** mine encounters carry a colored `Lv. N` nametag (yellow up to 5, gold up to 8, red beyond). From level 3 they gain health, damage and speed, up to +120% health, +100% damage and +40% speed. Teams are the intended way to push the deepest layers.
- **The Foreman:** one boss per run, in the widest cavern of the Nether Layer. He telegraphs a ground slam, calls the night shift when he is hurt, and gets tougher with every player who joins. Everyone who fought gets their own loot. `/dawnmine status` says where he is.
- **Loot along the routes:** crates and barrels in the caverns, and gold-trimmed vault chests guarded by higher-level mobs.

## A new mine, every day

- The mine resets daily at **06:00** by default. Hour, minute, time zone and the days it resets on are settings: every day, only on some weekdays, or only when you say so.
- Players inside get warnings **15, 5 and 1 minute** before, then entry locks.
- Everyone is moved to the surface **with their full inventory**, the old mine is cleared and exactly one new mine is built.
- When the new mine is ready, everyone on the server is told.
- After server downtime, Dawnmine catches up with exactly one reset instead of several.
- Your **Foreman's Dispatch** is personal storage that survives every reset. Open it in the hub, at any checkpoint, or on the surface where the mine lets you out.

## A camp at the top, checkpoints on the way down

- **The hub** is a timbered mining camp. Players arrive facing the Mine Gate, with the Surface Lift back to the overworld, the Foreman's Dispatch booth and a Depth Board that shows all four layers.
- **Checkpoints** sit at every staircase foot on the Middle Descent, Chaos Depths and Nether Layer: a lit timber pad with a Dispatch barrel and a lodestone home. The first player to step on one opens it for the whole server. `/dawnmine checkpoints` lists the ones found today, and `/dawnmine checkpoint <id>` takes you there.
- **Structures in the mine.** Each run fits vanilla mineshafts onto open cave floors, and places structures from Valhelsia Structures and YUNG's Better Dungeons when those mods are installed. Tread softly in Valhelsia's deep spawner rooms: their sculk shrieker can call a warden. You can add structures of other mods, as long as they fit into one cave layer, about 30 blocks high. The list is the `structureSites` setting, and structure chests use the layer's own loot table.

## Fair play by default, your rules if you want them

Out of the box only ores can be broken, only torches and ladders can be placed, and players can't hurt each other in the mine. Since 1.1.0 every one of these is a setting:

- **PvP:** off, everywhere, or only in some layers, for example only in the two deepest. After a hit nobody can teleport out of the fight by command for 10 seconds.
- **Building:** choose which blocks can be broken and placed, and whether creepers, TNT, buckets and fire work.
- **The Foreman:** his health, damage and crew.
- **The mine itself:** size, number of staircases, how open the caves are, and how many side chambers, loot crates and mobs there are. A changed layout arrives with the next mine.
- **And more:** what mobs drop, checkpoint travel, storage size and reset days.

The hub and the checkpoints always stay safe. All settings are explained in the [settings list](https://github.com/DurdeuVlad/dawnmine/blob/main/docs/settings.md).

## For server owners and modpack makers

- **Works in any NeoForge 1.21.1 or Forge 1.20.1 pack.** No required mods. Ores, chests and rewards adapt to what is installed, and an updated mod list starts a fresh mine by itself.
- **Server side only.** Players join with a normal client and install nothing. It also runs in single player, where the host can set it up without cheats.
- **No setup needed if you want none.** Set `autoSetup = true` and ship the file with your pack: every new world gets its mine without a command.
- **Grave mods work.** Graves inside the mine can be opened and broken by players.
- **Touches nothing else.** Everything lives in the `dawnmine:mine` dimension. The overworld, spawn and your other dimensions are never edited, and the mod never builds overworld blocks.
- **Guided setup.** `/dawnmine setup guide` marks each step `[done]`, `[next]` or `[todo]` and names the exact command to run.
- **Self-healing.** If a boot interrupts setup or a reset halts, `/dawnmine recover check` explains it and `/dawnmine recover repair` fixes only mine-owned state.
- **Everything in game or in a file.** `/dawnmine config` lists every setting and marks what you changed. Change them there or in the file `config/dawnmine-server.toml` (on 1.20.1: `serverconfig/dawnmine-server.toml` in the world folder). Permission nodes for LuckPerms: `dawnmine.admin`, `dawnmine.enter`, `dawnmine.checkpoint`.

| Command | Who | What it does |
| --- | --- | --- |
| `/dawnmine enter` | anyone | Go into today's mine |
| `/dawnmine leave` | anyone | Return to the surface with your inventory |
| `/dawnmine dispatch` | anyone | Open your Foreman's Dispatch in the hub, at a checkpoint or at the surface exit |
| `/dawnmine checkpoints` | anyone | Direction and distance to the nearest way down, and the checkpoints found today |
| `/dawnmine checkpoint id` | anyone | Travel to a checkpoint someone has found |
| `/dawnmine progression` | anyone | See which ores each layer holds, the pickaxe they need and what is worth making |
| `/dawnmine status` | anyone | Is the mine open, and where the Foreman is |
| `/dawnmine setup guide` | op 2 | Step-by-step setup with the next command to run |
| `/dawnmine teleporter bind x y z` | op 2 | Make an overworld lodestone the way in |
| `/dawnmine reset status`, `now` or `retry` | op 2 | Inspect or run the daily reset |
| `/dawnmine config` with `get`, `set`, `reset`, `add` or `remove` | op 2 | Read or change any setting |
| `/dawnmine recover check` or `repair` | op 2 | Diagnose and repair mine-owned state |

## Setup

1. Put `dawnmine-<version>.jar` in the server's `mods/` folder and start the server once.
2. Run `/dawnmine setup guide` and follow it: `setup validate`, then `setup initialize`, then `status`.
3. The first mine takes about 10 to 20 minutes to build, in the background, without lagging the server. Everyone is told when it opens.
4. Optional: place a lodestone where players should enter and run `/dawnmine teleporter bind <x> <y> <z>` on it.

From then on the mine rebuilds itself every day. A mine takes about 100 MB of disk space.

## Requirements

- Minecraft **1.21.1** with NeoForge **21.1** and Java 21, or Minecraft **1.20.1** with Forge **47.1.10** or newer (or NeoForge 47.1) and Java 17. Take the file made for your version.
- Needed on the server only. In single player, put it in your own `mods/` folder.
- No other mods are needed. On 1.21.1 it is tested alone, beside 42 popular mods (Create, Farmer's Delight, Lootr, Corpse, Lithium, ModernFix, Mowzie's Mobs and others), and built on the Rustic Craft 2 pack. On 1.20.1 it is tested alone and beside Create, Mekanism, Valhelsia Structures and YUNG's Better Dungeons.

## FAQ

**Do players lose items at reset?** No. Everyone inside is moved to the surface with their inventory, and the Foreman's Dispatch is kept across resets.

**Does it change my overworld?** No. Everything happens in `dawnmine:mine`. Even the entry lodestone is one your staff places.

**Is it hard?** The upper layer is gentle near the camp and lit along the way to every staircase. Below it there are no lamps, so bring torches. Mobs scale up with depth, and the deepest layers are meant for groups.

**What if I die in there?** Death works as it does everywhere else in your world. Dawnmine tells you the coordinates and how long your things stay before the next reset.

**Can I keep an ore out, or add one?** Yes. `oreDiscoveryExcluded` takes `modid:block` or `modid:*`, `oreDiscovery = false` turns the search off, and a data pack with an `ore_catalog` file places any ore exactly where you want it.

**Can I change the boss loot?** Yes, it is the loot table `dawnmine:gameplay/foreman`. The chests are `dawnmine:chests/upper_crate`, `middle_crate`, `chaos_crate` and `nether_crate`.

***

Source and issues: [https://github.com/DurdeuVlad/dawnmine](https://github.com/DurdeuVlad/dawnmine). License: LGPL-3.0.

Modpacks: free to include in any modpack, public or private. No need to ask.

Found a bug, or have an idea for this mod? Tell us in the [Dwurdy Workshop Discord](https://discord.gg/JEEffxDDMW), where we maintain it. Developers, testers, 3D modellers and 2D artists are welcome, and any help is appreciated.

We also maintain: [Create: Contour](https://www.curseforge.com/minecraft/mc-mods/create-contour), [Dungeon World](https://www.curseforge.com/minecraft/mc-mods/dungeon-world), [Dwurdy Sharks](https://www.curseforge.com/minecraft/mc-mods/dwurdy-sharks), [Gatehouse](https://www.curseforge.com/minecraft/mc-mods/gatehousemc), [HeapHammer](https://www.curseforge.com/minecraft/mc-mods/heaphammer), [ItemGraph](https://www.curseforge.com/minecraft/mc-mods/itemgraph), [Lifepath](https://www.curseforge.com/minecraft/mc-mods/lifepath), [Straja](https://www.curseforge.com/minecraft/mc-mods/straja).
