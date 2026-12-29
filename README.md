# Dawnmine

A standalone server-side NeoForge mod that gives every player on the server **one shared mine, fresh each dawn**.

The mine is a large procedurally generated expedition inside its own dimension (`dawnmine:mine`), enclosed in a bedrock shell. All online players share the same daily run: they explore caverns and mineshafts, mine the pack's ores, fight mobs that get stronger with depth, and choose when to bank or push deeper. Checkpoints provide safe travel and private persistent **Foreman's Dispatch** storage.

**[Read the wiki](https://durdeuvlad.github.io/dawnmine/)**: how to survive the mine, and how to run it on a server.

- **Shared run, one seed.** Everyone descends the same mine; it is fully prepared before the first player enters, without lagging the server.
- **Deeper is richer and deadlier.** Four layers: Upper Galleries, Middle Descent, Chaos Depths, Nether Layer.
- **Your pack's ores.** Vanilla ores plus the ores of every installed mod that uses the `c:ores` tags, layered by the pickaxe they need.
- **The Foreman.** One boss per run in the deepest layer, scaled to the group, with loot for everyone who fought.
- **Daily 06:00 reset.** Configurable time and time zone, warnings, entry lock, evacuation with inventories, then exactly one new run.
- **Fair play enforced server-side.** By default there is no PvP in the mine and only ores can be broken. Both are settings; the hub and the checkpoints always stay safe.
- **Your rules.** PvP by layer, building, boss strength, storage, reset days, size and shape of the mine: all in the config and in `/dawnmine config`. See [docs/settings.md](docs/settings.md).
- **Nothing outside the mine is ever touched.** Cleanup is limited to the mine's own dimension and recorded volume.

## Requirements

- Minecraft **1.21.1**, NeoForge **21.1**, Java **21**. No other mods.
- The Minecraft **1.20.1** version (Forge 47.1.10 or newer, Java 17) lives on the branch `ver/1.20.1`.
- **Paper servers** (1.21.11, 26.1.2 and 26.3) have a plugin with the same mine, [Dawnmine Lite](https://www.curseforge.com/minecraft/bukkit-plugins/dawnmine-lite), in beta: see its [guide](paper/README.md).
- Needed on the server only. Clients need no install; for single player, put it in your own `mods/` folder.

## Install

1. Get the jar from [CurseForge](https://www.curseforge.com/minecraft/mc-mods/dawnmine) and put it in the server's `mods/` folder.
2. Run **`/dawnmine setup guide`** in game or in the console. It marks each step `[done]`, `[next]` or `[todo]` and names the exact command. The short path is `/dawnmine setup initialize`. The host of a single-player world can run it without cheats.
3. The first mine builds in the background for about 10 to 20 minutes. Everyone is told when it opens.

Modpacks can ship `config/dawnmine-server.toml` with `autoSetup = true`; every new world then gets its mine without a command.

Players use `/dawnmine enter`, `leave`, `checkpoints`, `checkpoint <id>`, `dispatch`, `progression`, `status`, `help`.

## Operations

- **Daily reset**: `resetHour:resetMinute` in `resetTimeZone` (default `06:00` host zone) on `resetDays` (every day by default, or weekdays, or never). Warnings at `resetWarningMinutes` (default `15,5,1`) go only to mine occupants; entry locks; occupants are evacuated with their inventories; recorded mine-owned terrain is restored and exactly one new run is created. Downtime produces exactly one catch-up reset. Staff: `reset status|now|retry`.
- **Config**: `config/dawnmine-server.toml` or `/dawnmine config get|set|reset|add|remove` (validated with bounds); every key is in [docs/settings.md](docs/settings.md). Netherrack is off by default and can only be made *rarer* (interval floor 256 columns, cluster ≤3).
- **Recovery**: if a boot interrupts setup or a reset halts, `/dawnmine recover check` explains it and `/dawnmine recover repair` fixes only mine-owned state.
- **Ores of other mods** are found by tag (`oreDiscovery`, `oreDiscoveryExcluded`). To place one exactly, ship a data pack with `data/<any>/ore_catalog/<any>.json` in the format of `data/dawnmine/ore_catalog/standard.json`.
- **Loot tables** are `dawnmine:chests/{upper,middle,chaos,nether}_crate` and `dawnmine:gameplay/foreman`.
- **Changed mods or data packs** start a fresh run by themselves when the ores or layout they produce differ from the saved run.
- Staff commands require operator level 2+; player commands are read-only/help + travel.

## Project docs

- `Business.md` / `Progression.md`: the experience contract and progression design
- `Milestones.md` / `docs/issues/`: milestone plan and per-issue contracts with acceptance evidence
- `docs/settings.md`: every setting, its default and its range
- `docs/architecture/`: how the run lifecycle, generation, protection, reset, dispatch, and progression work
- `docs/art/` + `docs/concept-art/`: builder handoff concept art for the entrance hub and safe zones

## Contributing & license

Contributions welcome: see [CONTRIBUTING.md](CONTRIBUTING.md). Security reports: [SECURITY.md](SECURITY.md). Licensed **LGPL-3.0-only** ([LICENSE](LICENSE)); the mod id is `dawnmine`, the dimension key is `dawnmine:mine`, and saved data lives in `dawnmine_run.dat`/`dawnmine_dispatch.dat`. The 0.3 rename is a breaking change, see `docs/Dawnmine-0.3-upgrade.md` before replacing a 0.2 install.
