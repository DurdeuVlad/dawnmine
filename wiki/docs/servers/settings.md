---
title: All settings
description: Every rule of the mine with its default.
keywords: [config, configuration, toml, options, default, size, time, reset, crate, stairs]
---

In the game or the console, `/dawnmine config` lists everything and marks what you changed.

```text
/dawnmine config get resetHour
/dawnmine config set resetHour 4
/dawnmine config reset resetHour
/dawnmine config add breakableBlocks minecraft:cobweb
/dawnmine config remove breakableBlocks minecraft:cobweb
```

Each change is saved to the file at once.

| Version | File |
|---|---|
| NeoForge 1.21.1 | `config/dawnmine-server.toml`. A copy in `<world>/serverconfig/` wins for that world |
| Forge 1.20.1 | `<world>/serverconfig/dawnmine-server.toml` |
| Dawnmine Lite | `plugins/DawnmineLite/config.yml` |

!!! warning "Forge 1.20.1 with a version older than 1.1.2"
    Stop the server before you edit the file by hand. Otherwise Forge can put every setting back to its default. Changes by command are safe in every version.

The camp and the checkpoints are always safe. No setting allows fights or building there.

## Rules in the mine

These work at once.

{{ settings("Rules in the mine") }}

## The Foreman

These count from his next fight.

{{ settings("The Foreman") }}

## Shape of the mine

The mine that is open keeps its shape, also after a restart. The next one gets the new values. `/dawnmine reset now` starts it.

{{ settings("Shape of the mine") }}

The four layers, their rock and the camp cannot be changed.

## Reset, ores and setup

{{ settings("Reset, ores and setup") }}

Monsters, ore amounts and chests have [commands of their own](content.md).
