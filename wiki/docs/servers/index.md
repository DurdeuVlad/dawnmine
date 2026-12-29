---
title: Set it up
description: One file, one command, and about 15 minutes for the first mine.
keywords: [install, setup, initialize, guide, requirements, java, forge, neoforge, start]
---

| | Minecraft 1.21.1 | Minecraft 1.20.1 |
|---|---|---|
| Loader | NeoForge 21.1 | Forge 47.1.10 or newer, or NeoForge 47.1 |
| Java | 21 | 17 |
| Other mods needed | none | none |
| Players need | nothing | nothing |

For a Paper server see [Dawnmine Lite](../lite/index.md).

## Three steps

1. Put the file from [CurseForge](https://www.curseforge.com/minecraft/mc-mods/dawnmine) into `mods` and start the server.
2. Type as an operator, or in the console:

    ```text
    /dawnmine setup initialize
    ```

3. Wait 10 to 20 minutes. The mine is built in the background, and everybody is told when it opens.

Not sure what is missing? This lists every step with `[done]`, `[next]` or `[todo]` and the command for it:

```text
/dawnmine setup guide
```

## Then

- **[Make an entrance](entrance.md)**, a lodestone at your spawn that players click.
- **Choose the time of the reset.** It is 06:00 in the time zone of the server. For another one:

    ```text
    /dawnmine config set resetHour 4
    /dawnmine config set resetTimeZone Europe/Berlin
    ```

- **Decide what is allowed.** At first nobody can fight or build. See [PvP and building](pvp.md).

## Who may do what

Without a permission mod, everybody may enter and operators from level 2 are staff. With one, such as LuckPerms, there are three permissions:

| Permission | Allows |
|---|---|
| `dawnmine.enter` | Entering the mine |
| `dawnmine.checkpoint` | Travelling to checkpoints by command |
| `dawnmine.admin` | All staff commands and settings |

To keep new players out until they have earned it:

```text
/lp group default permission set dawnmine.enter false
```

## Singleplayer

Works the same, and the owner of the world can run the setup even without cheats.
