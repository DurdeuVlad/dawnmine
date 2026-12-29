---
title: Staff commands
description: Everything an operator can type.
keywords: [admin, operator, command, reset now, setup, recover, rewards, overrides]
---

They need operator level 2 or the permission `dawnmine.admin`, and work in the console too. [Player commands](../play/commands.md) are on another page.

| Command | What it does |
|---|---|
| `/dawnmine setup guide` | Shows every step of the setup and what is left |
| `/dawnmine setup validate` | Checks if something is missing |
| `/dawnmine setup initialize` | Builds the first mine. Typing it again does no harm |
| `/dawnmine teleporter bind <x> <y> <z>` | [Links a lodestone](entrance.md) as the entrance |
| `/dawnmine teleporter unbind` | Removes the link |
| `/dawnmine status` | For staff with all details of the current mine |
| `/dawnmine reset status` | When the next reset is |
| `/dawnmine reset now` | Starts a new mine at once. Players inside are brought out |
| `/dawnmine reset retry` | Continues a reset that stopped |
| `/dawnmine config` | [All settings](settings.md), with `get`, `set`, `reset`, `add` and `remove` |
| `/dawnmine config ore`, `density`, `mobs`, `difficulty`, `loot` | [Ores, monsters and loot](content.md) |
| `/dawnmine config overrides show` | Lists your changes to ores, monsters and loot |
| `/dawnmine config overrides save` | Keeps them after a restart |
| `/dawnmine config overrides reload` | Reads them from the file again |
| `/dawnmine rewards` | What monsters drop as an extra |
| `/dawnmine recover check` | Looks for problems, changes nothing |
| `/dawnmine recover repair` | [Repairs the mine](repair.md) |
