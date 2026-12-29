---
title: Ores, monsters and loot
description: Change what is in the walls, who lives there and what the chests hold.
keywords: [ore, vein, weight, density, mobs, spawn, difficulty, loot table, crate, datapack, mod ores, overrides, tag]
---

The layers are called `upper`, `middle`, `chaos` and `nether` in every command.

!!! warning "Save when you are done"
    Changes on this page are lost at the next restart until you type `/dawnmine config overrides save`. That does not count for the [normal settings](settings.md), which are saved at once.

## Ores of other mods

They come by themselves, if the mod marks them with the common tag `c:ores`. The pickaxe an ore needs decides its layer. Ores from the End, and ores that need more than a diamond pickaxe, stay out.

See what was found:

```text
/dawnmine progression
```

Leave out one ore, or a whole mod. This counts after a restart:

```text
/dawnmine config add oreDiscoveryExcluded create:zinc_ore
/dawnmine config add oreDiscoveryExcluded create:*
```

## More or less ore

| Command | Does |
|---|---|
| `/dawnmine config ore upper list` | Shows the ores of a layer with their weight |
| `/dawnmine config ore upper set minecraft:iron_ore weight 10` | Makes iron more common than the others. The weight is 1 to 1000 |
| `/dawnmine config ore upper set minecraft:iron_ore veinsize 2 6` | Sets how many blocks lie together, 1 to 64 |
| `/dawnmine config ore upper reset minecraft:iron_ore` | Back to the default |
| `/dawnmine config density upper get` | Shows how many veins there are |
| `/dawnmine config density upper set 3` | Changes it for the whole layer |

These count from the next mine.

## Monsters

| Command | Does |
|---|---|
| `/dawnmine config mobs chaos list` | Shows who lives there |
| `/dawnmine config mobs chaos add minecraft:creeper` | Adds a monster |
| `/dawnmine config mobs chaos remove minecraft:blaze` | Takes one out |
| `/dawnmine config mobs chaos reset` | Back to the default |

They count for the next group that appears.

How strong they are goes by [level](../layers/monsters.md). The groups are `1-2`, `3-5`, `6-8` and `9+`, and the number is the bonus. 0.5 means 50% more:

```text
/dawnmine config difficulty list
/dawnmine config difficulty 9+ set health 0.5
/dawnmine config difficulty 9+ reset
```

You can set `health`, `damage` and `speed`, from 0 to 10.

## Chests

```text
/dawnmine config loot upper list
/dawnmine config loot upper add minecraft:bread 4 1 3
/dawnmine config loot upper remove minecraft:torch
/dawnmine config loot upper reset
```

The three numbers are the weight, the least and the most. Save, then type `/reload`.

## With a data pack

| What | File |
|---|---|
| Chests | loot tables `dawnmine:chests/upper_crate`, `middle_crate`, `chaos_crate`, `nether_crate` |
| The Foreman's loot | loot table `dawnmine:gameplay/foreman` |
| Exact place of an ore | `data/<your pack>/ore_catalog/<name>.json`, in the form of [our own file](https://github.com/DurdeuVlad/dawnmine/blob/v{{ version() }}/src/main/resources/data/dawnmine/ore_catalog/standard.json) |

## Structures

Mineshafts are placed into the caves, and buildings of Valhelsia Structures and YUNG's Better Dungeons if you have them. The list is [`structureSites`](settings.md#structuresites). A structure must fit into one cave layer, which is about 30 blocks high.

{{ shot("10-structures", "A mineshaft inside the mine.") }}
