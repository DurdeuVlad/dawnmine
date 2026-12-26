# Dawnmine settings

For server owners and modpack makers. Every rule below can be changed in the config file or in game, and the defaults are the mine as it always was.

- **In game** (operators, or the permission `dawnmine.admin`): `/dawnmine config` lists everything and marks what you changed. `/dawnmine config get <key>` explains one setting. `set <key> <value>` changes it, `reset <key>` puts the default back, and `add` or `remove <key> <entry>` changes one entry of a list. Changes are saved to the file at once.
- **The file**: on 1.21.1 it is `config/dawnmine-server.toml`; a copy in the world's `serverconfig/` folder wins for that world. On 1.20.1 it is `serverconfig/dawnmine-server.toml` in the world folder, and modpacks ship `defaultconfigs/dawnmine-server.toml`. You can edit the file while the server runs. On 1.20.1 that needs Dawnmine 1.1.2 or newer; with older versions Forge can put every setting back to its default or undo your change when the server stops, so stop the server first.
- **Permissions**: with a permissions mod such as LuckPerms you can grant or take away `dawnmine.admin` (staff commands), `dawnmine.enter` (entering the mine) and `dawnmine.checkpoint` (travel to checkpoints by command). Without one, operators are staff and everyone may enter and travel.

The hub and the checkpoints are safe zones whatever you set: no fights and no building there.

## Rules in the mine (apply immediately)

| Key | Default | What it does |
|---|---|---|
| `pvp` | `off` | Where players may fight: `off`, `all`, or layers out of `upper`, `middle`, `chaos`, `nether`, for example `chaos,nether`. `pvp=false` in `server.properties` still wins. |
| `pvpTravelLockSeconds` | `10` | After a hit between players, how long both cannot use `/dawnmine leave` or `/dawnmine checkpoint`. The lodestones always work. 0 to 300. |
| `breakableBlocks` | empty | Blocks players may break besides the ores: `minecraft:cobweb`, `#minecraft:planks`, or `*` for all. |
| `placeableBlocks` | torch, soul torch, ladder | Blocks players may place, written the same way. |
| `allowHazardItems` | `false` | Buckets, flint and steel, fire charges, minecarts, end crystals and spawn eggs. |
| `explosionsBreakBlocks` | `false` | Creepers and TNT break blocks. |
| `mobsBreakBlocks` | `false` | Endermen, ravagers and the like change blocks, and mobs pick up items. |
| `mobDrops` | `normal` | What the mine's mobs drop: `normal`, `ore` (ore of their layer instead, more from higher levels) or `both`. |
| `checkpointTravel` | `discovered` | Travel by command to checkpoints somebody has found, to `all` of them, or `off`. |
| `dispatchRows` | `6` | Rows in everyone's private storage, 1 to 6. Things in rows you switch off are kept and come back with the rows. |

## The Foreman (applies to his next fight)

| Key | Default | What it does |
|---|---|---|
| `foremanBoss` | `true` | One boss per run in the deepest layer. |
| `foremanHealth` | `300` | Health against one player, 20 to 1024. |
| `foremanHealthPerPlayer` | `150` | Health for every further player in the fight. |
| `foremanMaxHealth` | `1000` | The most health he can have. Minecraft allows 1024. |
| `foremanDamagePercent` | `100` | Damage of his pickaxe and his ground slam, 0 to 500. |
| `foremanCrew` | `6` | The most miners he calls at a time, 0 to 20. |

## Shape of the mine (shows in the next run)

The open mine keeps its shape, also after a restart. `/dawnmine reset now` starts the next one.

| Key | Default | What it does |
|---|---|---|
| `mineRegionRadiusChunks` | `64` | Half the width in chunks, 48 to 96. 96 has 2.3 times the ground of 64 and takes that much longer to build. |
| `staircasesPerLayer` | `8` | Staircases down from every layer, 2 to 12, each with a checkpoint. |
| `cavePercent` | `100` | How much of the rock is open cavern, 50 (tunnels) to 150 (wide halls). |
| `landmarkPercent` | `100` | Side chambers such as geodes, ruins and camps, 0 to 110. |
| `cratePercent` | `100` | Loot crates, 0 to 140. |
| `patrolPercent` | `100` | Places in the caves where mobs wait, 0 to 130. |
| `lampTrails` | `true` | Lamps from the hub to every staircase of the first layer. |
| `structureSites` | five entries | Structures placed in the caves, as `modid:structure=count`. |

The number of layers, their rock and the hub are not settings.

## Reset, ores and setup

| Key | Default | What it does |
|---|---|---|
| `resetDays` | `every` | `every`, weekdays such as `saturday` or `monday,thursday`, or `never` (only `/dawnmine reset now`). |
| `resetHour`, `resetMinute`, `resetTimeZone` | `6`, `0`, `server` | When the mine resets on those days. |
| `resetWarningMinutes` | `15,5,1` | When players inside are warned. |
| `oreDiscovery`, `oreDiscoveryExcluded` | `true`, empty | Take in the ores of other mods, and which to leave out. After a restart. |
| `netherrackEnabled`, `netherrackColumnInterval` | `false`, `256` | A little Netherrack in the depths; a larger interval is rarer. |
| `autoSetup` | `false` | Build the mine by itself in a new world. |
| `joinHint` | `true` | Tell each player once how to get to the mine. |

Which mobs live on a layer, their difficulty, ore amounts and chest contents have their own commands: `/dawnmine config mobs`, `difficulty`, `ore`, `density` and `loot`.

## Example: a server with wars

```
/dawnmine config set pvp chaos,nether
/dawnmine config set pvpTravelLockSeconds 30
/dawnmine config add placeableBlocks minecraft:cobweb
/dawnmine config add breakableBlocks minecraft:cobweb
```

The two upper layers stay peaceful, the two lower ones do not.
