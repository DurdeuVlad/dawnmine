package com.dwurdy.dawnmine.dispatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

class DispatchDataTest {
    @Test
    void rejectsDuplicateConcurrentSessionAndReleasesForReconnect() {
        DispatchData data = new DispatchData();
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();

        assertTrue(data.acquire(owner));
        assertFalse(data.acquire(owner));
        // A second player's simultaneous session is independent and must succeed.
        assertTrue(data.acquire(other));
        data.release(owner);
        assertTrue(data.acquire(owner));
        data.release(other);
    }

    @Test
    void retainSessionsDropsOrphanedLocksAndKeepsOpenOnes() {
        DispatchData data = new DispatchData();
        UUID open = UUID.randomUUID();
        UUID orphaned = UUID.randomUUID();
        assertTrue(data.acquire(open));
        assertTrue(data.acquire(orphaned));

        // Simulate a disconnect where removed() never ran for the orphaned menu.
        data.retainSessions(java.util.Set.of(open));
        assertFalse(data.acquire(open));
        assertTrue(data.acquire(orphaned));
    }

    @Test
    void malformedAndFutureSchemaFailClosedWithoutChangingSavedBytes() {
        CompoundTag malformed = new CompoundTag();
        malformed.putInt("schema", 1);
        malformed.putString("players", "not a list");
        assertPreserved(malformed);

        CompoundTag wrongElementType = new CompoundTag();
        wrongElementType.putInt("schema", 1);
        net.minecraft.nbt.ListTag strings = new net.minecraft.nbt.ListTag();
        strings.add(StringTag.valueOf("not a player record"));
        wrongElementType.put("players", strings);
        assertPreserved(wrongElementType);

        CompoundTag future = new CompoundTag();
        future.putInt("schema", 99);
        future.put("opaque", StringTag.valueOf("future value"));
        assertPreserved(future);
    }

    /** The file was written by Dawnmine 1.0.1 on a Minecraft 1.20.1 server. */
    @Test
    void stacksSavedOnMinecraft1201KeepTheirCountAndData() throws Exception {
        SharedConstants.tryDetectVersion();
        CompoundTag file;
        try (var in = DispatchDataTest.class.getResourceAsStream("/dispatch/dawnmine_dispatch-mc1.20.1.dat")) {
            file = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
        }
        ListTag items = file.getCompound("data").getList("players", Tag.TAG_COMPOUND).getCompound(0)
                .getList("items", Tag.TAG_COMPOUND);
        assertEquals(8, items.size());

        CompoundTag diamonds = converted(items, 0);
        assertEquals("minecraft:diamond", diamonds.getString("id"));
        assertEquals(64, diamonds.getInt("count"));

        CompoundTag sword = converted(items, 1).getCompound("components");
        assertEquals("{\"text\":\"Dawnbreaker\",\"color\":\"gold\"}", sword.getString("minecraft:custom_name"));
        assertEquals(100, sword.getInt("minecraft:damage"));
        CompoundTag enchantments = sword.getCompound("minecraft:enchantments").getCompound("levels");
        assertEquals(5, enchantments.getInt("minecraft:sharpness"));
        assertEquals(3, enchantments.getInt("minecraft:sweeping_edge"));

        ListTag box = converted(items, 2).getCompound("components")
                .getList("minecraft:container", Tag.TAG_COMPOUND);
        assertEquals(2, box.size());
        assertEquals(32, box.getCompound(0).getCompound("item").getInt("count"));

        // What another mod stored on a stack stays on it.
        assertEquals(500, converted(items, 6).getCompound("components").getCompound("minecraft:custom_data")
                .getCompound("somemod").getInt("energy"));
    }

    @Test
    void stacksInTheCurrentFormatAreNotTouched() {
        CompoundTag stack = new CompoundTag();
        stack.putString("id", "minecraft:diamond");
        stack.putInt("count", 7);
        assertSame(stack, DispatchData.currentFormat(stack));
    }

    private static CompoundTag converted(ListTag items, int slot) {
        CompoundTag entry = items.getCompound(slot);
        assertEquals(slot, entry.getInt("slot"));
        return DispatchData.currentFormat(entry.getCompound("item"));
    }

    private static void assertPreserved(CompoundTag original) {
        CompoundTag before = original.copy();
        DispatchData loaded = DispatchData.load(original, null);
        assertFalse(loaded.isAvailable());
        assertEquals(before, loaded.save(new CompoundTag(), null));
        assertThrows(IllegalStateException.class, () -> loaded.contents(UUID.randomUUID()));
    }
}
