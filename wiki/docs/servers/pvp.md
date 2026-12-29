---
title: PvP and building
description: From a peaceful mine to a war zone, with commands to copy.
keywords: [pvp, fight, war, faction, build, break blocks, place, cobweb, tnt, creeper, grief, protection]
---

At first the mine is peaceful. Nobody can hurt another player, only ores can be broken, and only torches, soul torches and ladders can be placed. The camp and the checkpoints stay like that whatever you set.

## Fights in the deep layers

```text
/dawnmine config set pvp chaos,nether
```

The first two layers stay peaceful, and the diamonds are worth a fight. `all` allows it everywhere, `off` nowhere. If `pvp=false` is in `server.properties`, nobody fights anywhere.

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

`#` stands for a tag, `*` for every block. With `*`, players can dig their own tunnels. The next morning everything is whole again.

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

All of them are explained in [All settings](settings.md).
