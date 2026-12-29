---
title: Checkpoints and stairs
description: How to find the way down, and how to come back to where you were.
keywords: [checkpoint, stairs, staircase, down, travel, teleport, fast travel, lost, direction, compass]
---

Every staircase down ends at a checkpoint: a wooden floor with lamps, a storage barrel and a lodestone. It is a safe place, like the camp.

{{ shot("11-checkpoint", "The barrel opens your storage, the lodestone takes you to the surface.") }}

## Find the way down

```text
/dawnmine checkpoints
```

This tells you the direction and distance to the nearest stairs, on every layer. Normally there are eight staircases on each layer. On the first one, lamps lead to all of them.

## Travel to one

{{ picture("checkpoint", "Step on the lodestone once, and everybody can travel here.", "At the foot of stone stairs, a player steps on a patterned block set into a wooden floor beside lanterns and a barrel.") }}

The first player who steps on a checkpoint opens it for the whole server. After that anybody can go there, also from the surface:

```text
/dawnmine checkpoint <id>
```

`/dawnmine checkpoints` shows the names to put there. Press Tab to complete them.

Checkpoints are found again every day, because the mine is a new one.

## It does not work?

| What you see | Why |
|---|---|
| Nobody has reached a checkpoint yet | Be the first. Take the stairs. |
| Travel by command is switched off | The owner of the server wants you to walk. The checkpoints themselves work. |
| You were just in a fight with a player | Wait 10 seconds, or use a lodestone. |
