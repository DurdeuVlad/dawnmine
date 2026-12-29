---
title: Dawnmine Lite, the plugin for Paper
description: Dawnmine Lite is the same mine as a plugin. Set it up, and what is different.
keywords: [lite, paper, plugin, spigot, purpur, bukkit, viaversion, 1.21.11, 26.1.2, 26.3, beta]
---

**Dawnmine Lite** brings the mine to servers without mods. Layers, checkpoints, the Foreman, the storage and the daily reset are the same.

!!! warning "This is a beta"
    It was tested with up to 20 bots at once, and not yet by a large group of people. Try it on a copy of your server first.

## Set it up

1. Get the file from [CurseForge](https://www.curseforge.com/minecraft/bukkit-plugins/dawnmine-lite) and put it into `plugins`. Start the server.
2. Type `/dawnmine setup initialize`. The mine is built in 5 to 10 minutes, and everybody is told when it opens.
3. For an entrance, look at a lodestone in your world and type `/dawnmine teleporter bind`.

| Paper | Java |
|---|---|
| 1.21.11 | 21 |
| 26.1.2 and 26.3 | 25 |

One file works on all three. **Spigot does not work.** Players on other versions can join if you have ViaVersion and ViaBackwards. That was tried with 1.20.4 and 1.21.1 on a server with 1.21.11.

## What is different from the mod

| | Mod | Lite |
|---|---|---|
| Ores, monsters and buildings of other mods | yes | no, only those of Minecraft |
| Mineshafts | those of the game | our own, without cave spider spawners |
| Settings | `config/dawnmine-server.toml` | `plugins/DawnmineLite/config.yml` |
| Ores, monsters and chests | `/dawnmine config overrides save` | saved in `plugins/DawnmineLite/overrides.yml` |
| [`structureSites`](../servers/settings.md#structuresites) | any structure | only `minecraft:mineshaft=<number>` |

All other pages of this wiki count for both. The permissions have the same names: `dawnmine.enter`, `dawnmine.checkpoint` and `dawnmine.admin`.

{{ shot("plugin-mineshaft", "A mineshaft of Dawnmine Lite in the deepest layer.") }}

## From version 1.1.0 or 1.1.1

The plugin was called Dawnmine then.

1. Stop the server.
2. Take the old `dawnmine-paper` file out of `plugins`, and put the `dawnmine-lite` file in.
3. Start it. The mine, the settings and the private storage are kept.

If both files are there, Dawnmine Lite stays off and says so in the log.

## Remove it

Stop the server and take the file out. Your other worlds are not touched. The world of the mine stays on the disk, and is found again if you put the plugin back.

!!! note "Only if you ran version 1.1.0"
    After that version, Paper 1.21.11 does not start without the plugin and says *Failed to load datapacks*. Put in a newer version, start and stop the server once, then remove it.

## The log is full of dead monsters

Minecraft writes a line for every monster with a name. Set `log-named-deaths: false` in `spigot.yml`.
