# Dawnmine promo capture, 2026-12-21

34 screenshots in `raw/` were taken in game on Minecraft 1.21.1, NeoForge, with Dawnmine v0.6.1 (the jar shipped in the Rustic Craft 2 "2.2.3 testing" instance), single player, run with `/dawnmine` admin commands.

Hub and lobby shots (`dm_03_*`, `dm_04_*`) are kept here but left out of the CurseForge gallery until the hub rebuild lands.

## Bugs and rough edges found during the capture

Ordered by how much a server owner or player would notice them.

1. **Checkpoint stations are never created.** In v0.6.1 checkpoints only register on `node:` route segments, and generation never produces one, so no checkpoint ever appears. **Fixed in 0.7.0** (PR #94): every staircase foot below the top layer is a station, now on the CurseForge page.
2. **Changing the reset hour to a time already passed today resets immediately, with no warnings.** `/dawnmine config set resetHour <hour earlier than now>` evacuates everyone inside at once and skips the 15/5/1 minute warnings. **Fixed in 0.7.0** (PR #94).
3. **Entry stays closed about 2.5 minutes after a server restart**, while the status message already says preparation is 100% done. **Fixed in 0.7.0** (PR #94).
4. **The setup guide stops at step 3** ("initialize") and never tells the admin to bind the teleporter, which is the step players actually need. **Fixed in 0.7.0** (PR #94).
5. **Internal milestone names leak into player text** (for example "M2b" and "M3"). The welcome message does not mention the return console. **Fixed in 0.7.0** (PR #94).
6. **Encounters are very lethal** for a fresh player on the first layer.
7. **The nether layer has no encounter region of its own.** The log shows `No safe surface for encounter 'chaos_imp_and_pursuers'`. **Fixed in 0.7.0** (PR #94).
8. **Vault loot is thin** compared with the guard levels in front of it.
9. **Structure integrations are dead config.** `structureSites` and `MineMineshaftPlacer` have no callers in v0.6.1 or on `main`, so structure mods configured there are never placed. **Fixed in 0.7.0** (PR #94): structures are placed once per run, now on the CurseForge page.
10. Smaller issues:
    - `/dawnmine census` refuses to run with "753 MB free" on a 10 GB heap.
    - Mined cobblestone briefly desyncs on the client.
    - The hub is plain. **Fixed in 0.7.0** (PR #93, timbered mining camp).
    - No contained lava was seen in any layer.
11. Log noise from other mods in the pack, unrelated to Dawnmine.
