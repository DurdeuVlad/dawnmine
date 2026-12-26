# Dawnmine for Paper

The mine as a plugin for Paper servers. Minecraft 1.21.11, Java 21. **Work in progress: a test build.**

It is a Gradle build of its own that shares the cave planner (`cave/`, `topology/`, `OreRarity`) and the ore
catalogue with the mod, so a seed gives the same caves in both. It uses only Paper's public API.

    cd paper && ../gradlew build      # paper/build/libs/dawnmine-paper-<version>.jar

| Part | How |
|---|---|
| The world `dawnmine:mine`, y -160 to 320 | a data pack inside the jar (`mine_pack`), found by `DawnmineBootstrap` |
| Rock, caves, ore, landmarks, checkpoints | `MineTerrain`, a pure function of the run's seed |
| New chunks | a `BlockPopulator` |
| Reset | `MineRun` compares each chunk in the background and writes only the blocks that differ, 15 ms per tick |

Commands so far: `/dawnmine status`, `enter`, `leave`; for operators `generate`, `reset`, `verify`
(`verify` compares the whole mine with what its seed should give).

Not in it yet: the hub, daily schedule and warnings, block and combat rules, mobs, the Foreman, loot, checkpoint
travel, Dispatch storage, optional structures, settings.
