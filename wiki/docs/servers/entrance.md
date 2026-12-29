---
title: A way in without commands
description: Link a lodestone in your world. Players click it and stand in the mine.
keywords: [lodestone, teleporter, portal, bind, entrance, spawn, unbind, npc]
---

{{ shot("15-teleporter", "One lodestone in your world is the way in.") }}

1. Place a lodestone in the overworld, for example at your spawn. Leave a solid floor with two free blocks above it next to the stone.
2. Stand within 6 blocks of it and type its position:

    ```text
    /dawnmine teleporter bind <x> <y> <z>
    ```

    Look at the stone and press Tab, then the game fills in the numbers.

3. Right click it. You are in the camp.

Players who leave the mine arrive at the same stone, and can open their [private storage](../play/dispatch.md) there.

{{ picture("entrance", "An entrance in the middle of a village.", "Four lanterns surround a lodestone on a stone brick platform between village houses.") }}

Build around it whatever you like. Dawnmine never changes blocks in your world. There is one entrance at a time. `/dawnmine teleporter unbind` removes the link, and players come out at the world spawn again.

## It does not bind?

| Message | What to do |
|---|---|
| there is no lodestone at ... | Check the numbers. They are those of the stone, not yours. |
| stand within 6 blocks | Go closer. |
| no safe landing next to that lodestone | Make a solid floor beside it with two free blocks above. |
