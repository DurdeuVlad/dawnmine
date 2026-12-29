---
title: PvP and building
description: Allow fights, building and explosions, with commands to copy.
keywords: [pvp, fight, war, faction, build, break blocks, place, cobweb, tnt, creeper, grief, protection]
---

At first nobody can hurt another player, only ores can be broken, and only torches, soul torches and ladders can be placed. The camp and the checkpoints always stay like that.

## Fights in the deep layers

```text
/dawnmine config set pvp chaos,nether
```

The first two layers stay peaceful. `all` allows it everywhere, `off` nowhere. If `pvp=false` is in `server.properties`, nobody fights anywhere.

After a hit, both players cannot leave by command for 10 seconds. The lodestones always work. To make that longer:

```text
/dawnmine config set pvpTravelLockSeconds 30
```

## Let players break and place more

```text
/dawnmine config add breakableBlocks minecraft:cobweb
/dawnmine config add placeableBlocks minecraft:cobweb
/dawnmine config add placeableBlocks #minecraft:planks
/dawnmine config set breakableBlocks *
```

`#` stands for a tag, `*` for every block. With `*`, players can dig their own tunnels.

## Explosions, water and fire

| You want | Type |
|---|---|
| Creepers and TNT break blocks | `/dawnmine config set explosionsBreakBlocks true` |
| Buckets, flint and steel, minecarts | `/dawnmine config set allowHazardItems true` |
| Endermen and ravagers change blocks | `/dawnmine config set mobsBreakBlocks true` |

## Other ideas

| Server | Settings |
|---|---|
| Hard, nobody jumps ahead | `checkpointTravel` to `off`, so everybody walks down |
| Friendly, for a short evening | `checkpointTravel` to `all`, so every checkpoint is open from the start |
| Event at the weekend | `resetDays` to `saturday` |

[All settings](settings.md)
