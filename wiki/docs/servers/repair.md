---
title: When something is stuck
description: The mine does not open, a reset stopped, or players are in the wrong place.
keywords: [stuck, repair, recover, failed, reset halted, not open, broken, crash, preparing, remove, uninstall]
---

These two are always safe. They only touch the mine, never your world:

```text
/dawnmine recover check
/dawnmine recover repair
```

The first explains what is wrong, the second repairs it.

| Problem | What to do |
|---|---|
| The mine was never built | `/dawnmine setup guide` names the next step. |
| It says preparing for a long time | `/dawnmine status` shows the percentage. 10 to 20 minutes are normal, a mine with `mineRegionRadiusChunks` 96 needs more than twice that. |
| The server crashed during the setup or the reset | Start it, then `recover check` and `recover repair`. |
| A reset stopped | `/dawnmine reset status` says why, `/dawnmine reset retry` goes on. |
| No reset at 06:00 | Look at `resetTimeZone`. `server` means the clock of the machine, which is often in another country. |
| I changed the size and nothing happened | The next mine gets it. `/dawnmine reset now` starts it. |
| New mods, but no new ores | Restart the server. When the ores changed, a new mine is built by itself. |
| My ore changes are gone | They need `/dawnmine config overrides save`. |

Still stuck? Write to us on [GitHub](https://github.com/DurdeuVlad/dawnmine/issues) with the answer of `/dawnmine recover check` and the file `logs/latest.log`.
