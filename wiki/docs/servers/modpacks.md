---
title: For modpack makers
description: A mine in every new world, without a command.
keywords: [modpack, pack, autosetup, defaultconfigs, include, license, compatible, mods]
---

You may include Dawnmine in any pack, public or private, without asking.

## A mine without setup

Ship a settings file with `autoSetup` turned on. Every new world then builds its mine by itself.

| Version | Put it here |
|---|---|
| NeoForge 1.21.1 | `config/dawnmine-server.toml` |
| Forge 1.20.1 | `defaultconfigs/dawnmine-server.toml` |

The easiest way to make the file: start your pack once, set everything with `/dawnmine config set`, for example `/dawnmine config set autoSetup true`, and copy the file it wrote.

Players still need a way in. They can type `/dawnmine enter`, and [`joinHint`](settings.md#joinhint) tells them so once.

## It fits to your pack

- **Ores** of your mods are found by their tags and sorted by the pickaxe they need. Nothing stronger than diamond is placed, so your late game stays special.
- **Chests** can hold a few things from Create, Werewolves and some others, if they are installed.
- **Born in Chaos** adds its monsters to the groups in the first three layers.
- **Valhelsia Structures** and **YUNG's Better Dungeons** add their buildings. Valhelsia's deep spawner rooms have a sculk shrieker that can call a warden.
- **Grave mods** work. Players can open a grave in the mine.

Tested with 42 popular mods on 1.21.1, among them Create, Farmer's Delight, Lootr, Corpse, Lithium, ModernFix and Mowzie's Mobs, and beside Create and Mekanism on 1.20.1.

## When you update the pack

If mods add or remove ores, a new mine is built at the next start. Nobody has to do anything.

To change ores, monsters and chests, see [Ores, monsters and loot](content.md).
