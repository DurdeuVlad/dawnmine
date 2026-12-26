# Decision log

Status labels: accepted decisions are user-approved; proposals guide discovery but are not locked product requirements; open decisions need evidence or owner input before their milestone.

## Accepted decisions

### Codex is product owner

- Status: Accepted by owner.
- Decision: Codex owns the product direction, issue/milestone acceptance, and reversible defaults while the server owner is hands-off.
- Consequence: Devin may choose implementation details that satisfy the contract; product-scope changes and acceptance are decided by Codex. Server operators receive only bounded in-game configuration controls. Production deployment remains separately unauthorized.

### Progress across days through persistent capability

- Status: Accepted by owner direction (“leave with useful items so you can go even deeper the next time”).
- Decision: Daily terrain, mobs, loose drops, and run-local progress reset; carried equipment, mined progression materials, and private Dispatch contents survive. Gear should make earlier threats manageable while deeper regions introduce new problems.
- Consequence: Build the economy from actual pack recipes/items and test it across repeat runs. Do not assume an unverified steel/silver progression.

### Skill-based depth escalation and team-required endgame

- Status: Accepted by owner direction.
- Decision: Progression rewards mining, PvE, exploration, quick tactical decisions, equipment preparation, and group coordination. Early depth teaches; later difficulty comes from changing readable mechanics and threats. Deepest intended content requires coordinated players in actual playtests.
- Consequence: High mob health/damage alone is not evidence of depth difficulty or team dependency.

### Operator onboarding and Netherrack default

- Status: Accepted by owner direction.
- Decision: Provide friendly in-game help and permission-gated setup/config/status/validation/recovery commands. Netherrack is absent by default; if enabled, allow at most one placement attempt per 256 eligible 16×16 chunk columns in the deepest configured region, with a cluster up to three blocks. Operators may only make it rarer, up to a 65,536-column interval.
- Consequence: Config defaults, server-side permission checks, targeted messages, and safe failure behavior are acceptance requirements.

### Use a standalone server-side NeoForge mod

- Status: Accepted by owner.
- Context: Existing mine scripts are not the desired implementation; the workspace has only test-lab Java prototypes, not the feature's mod source project.
- Decision: Build a separate mod repository.
- Consequence: Do not modify the KubeJS faction-mine implementation.

### Share one Crystal Hollows-style mine

- Status: Accepted by owner.
- Decision: Everyone explores the same active generated world and run seed.
- Consequence: Generation, reset, checkpoint run progress, and resource availability are shared for the active run.

### Generate the environment procedurally

- Status: Accepted by owner.
- Decision: Build connected caves, tunnels, landmarks, stations, and hazards from code-generated block layouts. Do not require prefab structure files.

### Include every ore in the modpack

- Status: Accepted by owner.
- Decision: Account for all ores in the actual pack and assign them to depth tiers; include quartz in the Chaos Depths. Netherrack remains off by default under the bounded option above.
- Consequence: Runtime tags alone are insufficient proof. A pack artifact/catalog audit must identify untagged ores and explicitly include them.

### Integrate Born in Chaos and preserve outside behavior

- Status: Accepted by owner.
- Decision: Use verified Born in Chaos entities for mine encounters and depth progression. Limit mine-specific rewards and spawning to the mine.

### Daily morning reset and evacuation

- Status: Accepted by owner.
- Decision: Warn and teleport players still inside to the surface, clear/reseed the shared mine, and preserve player inventories and Dispatch storage.
- Product default: configurable 06:00 in the configured server timezone; operators can change it through the supported in-game configuration command.
- Durable player equipment/material progression and private Dispatch contents are outside reset-owned state and must persist.

### Checkpoints and personal Dispatch storage

- Status: Accepted by owner.
- Decision: Checkpoints support teleporting into/out of the shared mine and accessing a personal persistent item locker at checkpoints and outside. Locker capacity must exceed a vanilla Ender Chest.
- Product default: at least 54 slots in v1; expansion behavior is deferred.

### Preserve native death and inventory behavior in v1

- Status: Accepted by owner.
- Decision: Preserve the existing vanilla/server-pack death, respawn, and unbanked inventory behavior. Add no Public Mines death penalty.
- Consequence: Expedition tension comes from route, encounter, hazard, time, and bank-or-push choices; any future change to death or item loss requires a new product decision.

### Mod identity for the standalone mod

- Status: Implementation decision recorded for M0.
- Decision: The mod uses mod ID `publicmines`, package `com.rusticcraft.publicmines`, display name `Dawnmine`, and initial version `0.1.0`. The audit-only helper mod `publicmines_auditprobe` lives under `tools/audit/runtime-tag-probe` and is installed only in disposable audit servers, never shipped to the live pack.
- Evidence: a scan of all 300 mod descriptor files across the pinned 283-JAR Rustic Craft 2 2.2.2 server set found no other `publicmines*` mod ID; both JARs load on the exact-pack dedicated server. See [docs/reports/M0-runtime-audit.md](docs/reports/M0-runtime-audit.md).

### Place the shared mine in a dedicated dimension

- Status: Accepted for M1, backed by the dedicated-server prototype.
- Decision: The daily shared run lives in its own dimension `publicmines:public_mine`, shipped as a datapack `dimension`/`dimension_type` with overworld-like rules and a flat minimal generator for M1 (procedural geometry arrives in M2).
- Tradeoffs: a separate dimension gives the mine its own world directory, an unambiguous ownership boundary, and isolation from the factions mine and overworld, at the cost of custom-dimension datapack plumbing and no GameTest-server coverage for dimension paths (verified on a real dedicated server instead). The alternative — carving a reserved region of the overworld — was rejected because it couples cleanup to overworld block state, risks overlap with player/faction builds, and makes "mine-owned" a fuzzy predicate rather than a recorded fact.
- Bounds: a 128x128 chunk-column active region centred on the arrival point (configurable 16-512 via `mineRegionRadiusChunks`), plus the arrival pad, are the only volumes ever eligible for cleanup; both are recorded in the run record before entry opens.
- Recovery: setup validates dimension, run record, ownership, arrival, and exit; a stop mid-initialization is flagged `FAILED` on the next boot with a plain-language last error; `/publicmine recover repair` rebuilds only mine-owned state and never touches other dimensions or the factions mine.
- Evidence: [docs/reports/M1-dedicated-server-lifecycle-evidence.md](docs/reports/M1-dedicated-server-lifecycle-evidence.md) — shared run id/seed across players, restart recovery, partial-init recovery, ownership listing, and zero GameTest failures on a live dedicated server.
- Revisit: if pack integration shows dimension-registration conflicts or unacceptable world-size cost, revisit before M2 commits to in-dimension generation.

### Persist the shared run as SavedData, not world JSON

- Status: Accepted for M1.
- Decision: The authoritative run record is a NeoForge/Minecraft `SavedData` instance (`publicmines_run.dat`) in the overworld data folder. It stores lifecycle status, run id, shared seed, day identity, bounds, owned volumes, arrival/exit anchors, per-player return points, and the last error.
- Rationale: `SavedData` gives atomic write-on-markDirty semantics, automatic migration-safe NBT, and reload parity with the level — exactly what a cross-restart lifecycle needs — without inventing a file format or racing the chunk system.
- Evidence: persisted NBT dump and restart-recovery evidence in [docs/reports/M1-dedicated-server-lifecycle-evidence.md](docs/reports/M1-dedicated-server-lifecycle-evidence.md).

## Proposed technical defaults

### Use runtime/configured ore catalog, not name guessing

- Status: Proposed pending M0 pack audit.
- Proposal: Start from NeoForge common ore tags, compare with all installed mod artifacts, and add explicit resource IDs for missing ores. Assign tiers from a reviewed catalog; unknown entries must be surfaced in logs/reports rather than silently dropped.
- Rationale: Registry names are not a reliable ore taxonomy by themselves.

### Keep mob integration behind verified entity IDs

- Status: Proposed pending M0 artifact inspection.
- Proposal: Use public registry identifiers from the exact Born in Chaos jar; spawn selected mobs only through mine encounter logic.
- Rationale: Avoid a compile-time dependency on internal mod implementation classes and avoid changing global entity behavior.

### Use procedural block geometry for landmarks and stations

- Status: Proposed.
- Proposal: Build recognizable cave regions and service stations from block palettes and deterministic geometry algorithms.
- Rationale: Matches the user's no-prefab requirement while retaining visual variety.

## Open decisions

- Reset schedule: implement a configurable 06:00 server-timezone default and expose the effective schedule; adjust only if server playtests or operational evidence show a need.
- ~~Dimension versus isolated region placement, world bounds, maximum generation frontier, and cleanup strategy: M0/M1 technical decision backed by a disposable server prototype.~~ Resolved for M1: dedicated dimension + SavedData run record, 128x128 chunk active region, cleanup limited to recorded mine-owned volumes — see "Place the shared mine in a dedicated dimension" above.
- Dispatch expansion model beyond the 54-slot minimum: deferred; test usability and storage costs before adding upgrades.
- Which Born in Chaos mobs fit each depth tier and which special encounters are safe in confined geometry: verify from the exact 1.7.6 jar and test in M4.
- Exact upgrade chain, recipes/materials, and encounter/group thresholds: resolve from the M0 pack audit and multiplayer playtests; do not infer from item names.

## Revisit conditions

Revisit a decision only when pack evidence, a dedicated-server prototype, compatibility results, or player testing demonstrates that the current choice fails a stated goal or server safety limit. Record the evidence and owner approval here before changing the contract.

### Checkpoints are shared when generated

- Status: Accepted product decision based on the shared-world requirement.
- Decision: A checkpoint becomes usable by every player once it has been generated in the active shared run. Each Dispatch locker remains private to its player.
- Rationale: This matches a shared exploration world, lets players benefit from group progress, and avoids separate checkpoint-unlock state that would conflict with the shared map.

### Every rule is a setting, with the old rule as its default (1.1.0)

- Status: Accepted. Owner request of 2026-12-26: admins and pack makers customize as much as possible, in files and with commands.
- Decision: Rules that were fixed in the code are settings in `dawnmine-server.toml` and `/dawnmine config`. An update changes nothing for a server that sets nothing. `ConfigKeysTest` fails when the file and the command know different keys.
- Safe zones are not a setting. The hub and the checkpoint pads hold the way out and everyone's storage, so no rule reaches them, and lodestones work during a fight.
- Shape and size belong to a run, not to the server: `MineRunData` saves them with the seed, `SeedLayouts` gives them to the chunk threads, and a reset reserves them together with the next seed. Otherwise a restart after a config change would generate chunks that do not fit the open mine.
- `mobDrops` defaults to `normal`. The code meant mobs to drop ore since M12c, but the death event closed the mob's record before the drops were made, so no release ever did it (measured on 1.0.2). What servers play with counts, not what was meant.
- Fixed on purpose: four layers, their rock, and the hub. Below 48 chunks the staircases do not fit around the hub; above 96 the planner's arrays end.

## Research references

- NeoForge 1.21.1 getting started and Java 21 requirement: https://docs.neoforged.net/docs/1.21.1/gettingstarted/
- NeoForge tags and common namespace guidance: https://docs.neoforged.net/docs/1.21.1/resources/server/tags/
- Born in Chaos version/platform listing: https://modrinth.com/mod/borninchaos/versions
- NeoForge 1.21.1 config system and server config behavior: https://docs.neoforged.net/docs/1.21.1/misc/config/
- NeoForge command registration and server permission predicates: https://docs.neoforged.net/docs/misc/commands/
- Target pack manifest: rustic-craft-2-modpack (sibling private repo)\modpack.json
- Target pack mod catalog: rustic-craft-2-modpack (sibling private repo)\catalog\mods.json


## Dawnmine 0.3
The 0.3 product/design contract is `docs/Dawnmine-0.3-adventure-contract.md` (Dawnmine identity, whole-run pre-generation, underground hub arrival, lodestone teleporter). It supersedes the exploration/frontier generation approach: the mine is fully prepared before admission, players spawn inside a generated 45x45 underground hub, and travel is by right-clicking a staff-bound surface lodestone. Historical Public Mines reports in `docs/reports/` are legacy 0.2 evidence only.

ADR-0.3-001 (accepted, in implementation): Dawnmine identity (`com.dwurdy.dawnmine`, `dawnmine:mine`, `/dawnmine`, `dawnmine_*` saved data, `dawnmine-server.toml`, `dawnmine-0.3.0.jar`, no `/publicmine` alias); whole-run preparation via persisted plan with entry closed until every expected segment completes; generated underground hub arrival (floor Y41, spawn 0,42,8, gateway east to entrance 28,42,0); staff-bound overworld lodestone teleporter (`dawnmine_teleporter`) replacing the surface pad and exterior connector.
