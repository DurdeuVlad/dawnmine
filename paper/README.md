# Dawnmine Lite

Dawnmine Lite is the [Dawnmine mod](../README.md) as a plugin for Paper servers: one shared mine for
everybody, new every day. One jar for Paper 1.21.11 (Java 21), 26.1.2 and 26.3 (both Java 25). Players need nothing
installed.
This is a beta.

## Set it up

1. Get the jar from [CurseForge](https://www.curseforge.com/minecraft/bukkit-plugins/dawnmine-lite), put it in `plugins/` and start the server.
2. Run `/dawnmine setup initialize`. The mine is built in the background, which takes 5 to 10 minutes on four
   cores, and everybody is told when it opens.
3. For a way in without a command, look at a lodestone in the overworld and run `/dawnmine teleporter bind`.

`/dawnmine help` lists every command. `dawnmine.enter` lets players in and
`dawnmine.checkpoint` lets them travel to checkpoints (both on by default); `dawnmine.admin` is for staff.

## Coming from 1.1.0 or 1.1.1

Up to 1.1.1 the plugin was called Dawnmine. Stop the server, take the old `dawnmine-paper` jar out of `plugins/`, put
the `dawnmine-lite` jar in and start it. The plugin renames its folder `plugins/Dawnmine` to `plugins/DawnmineLite`, so
the mine, the settings and the private storage stay. Commands and permissions are the same. If the old jar is
still there, Dawnmine Lite stays off and says so in the log.

## Take it away again

Stop the server and take the jar out of `plugins/`. The mine's world stays on the disk, and the plugin finds it again
if you put it back. After version 1.1.0, Paper 1.21.11 doesn't start without the plugin ("Failed to load
datapacks"): put in 1.1.1 or newer, start and stop the server once, then take it away.

## Change the rules

| What | Where |
|---|---|
| Reset days, time and warnings, PvP, blocks players can break or place, explosions, checkpoints, storage, what monsters drop, the Foreman, mineshafts, the size and layout of the mine | `plugins/DawnmineLite/config.yml` or `/dawnmine config set <name> <value>` |
| Ores, monsters, their strength, chest loot | `/dawnmine config ore`, `density`, `mobs`, `difficulty`, `loot`; saved in `plugins/DawnmineLite/overrides.yml` |

The names, values and defaults are the mod's: see [docs/settings.md](../docs/settings.md). In `config.yml` they have
no groups, and `structureSites` takes only `minecraft:mineshaft=<count>`.
`/dawnmine config get <name>` says what a setting does, what it accepts, and when a change applies.

## What differs from the mod

- No integration with other mods: no ores, monsters or structures from them, and no Create machines.
- The mineshafts are drawn by the plugin itself, because plugins cannot move the game's own into the rock. They have
  no cave spider spawners. The structures of other mods in `structureSites` do not exist here.
- The mod's developer reports (`/dawnmine census`, `rewards`) and its settings for old mines are left out.

Minecraft logs a line for each monster with a name that dies. `log-named-deaths: false` in `spigot.yml` stops that.

## How it works

It is a Gradle build of its own that shares the cave planner (`cave/`, `topology/`, `OreRarity`) and the ore,
monster and loot data with the mod, so a seed gives the same caves in both. It uses only Paper's
public API, except in `Uninstall`, which keeps the mine out of `level.dat`.

    cd paper && ../gradlew build      # paper/build/libs/dawnmine-lite-<version>.jar
    ./remove-plugin-test.sh 1.21.11 build/libs/dawnmine-lite-<version>.jar   # real servers, with and without it

Its version is `paper_plugin_version` in `gradle.properties`.

| Part | How |
|---|---|
| The world `dawnmine:mine`, y -160 to 320 | a data pack inside the jar (`mine_pack`), found by `DawnmineBootstrap` |
| Every block of the mine | `MineTerrain`, a pure function of the run's seed and the owner's ore and mineshaft settings |
| New chunks | a `BlockPopulator` |
| Reset | `MineRun` compares each chunk in the background and writes only the blocks that differ, 15 ms per tick |
| A run's state | `run.yml`: an interrupted setup or reset goes on after a restart |
| Private storage | `dispatch/<player id>.yml` |
