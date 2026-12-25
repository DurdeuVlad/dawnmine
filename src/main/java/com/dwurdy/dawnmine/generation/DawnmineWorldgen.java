package com.dwurdy.dawnmine.generation;

import com.mojang.serialization.Codec;
import com.dwurdy.dawnmine.Dawnmine;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraftforge.registries.DeferredRegister;

/** Mod-owned worldgen type registry for the bounded dawnmine dimension. */
public final class DawnmineWorldgen {
    public static final DeferredRegister<Codec<? extends ChunkGenerator>> CHUNK_GENERATORS =
            DeferredRegister.create(Registries.CHUNK_GENERATOR, Dawnmine.MOD_ID);

    private DawnmineWorldgen() { }

    public static void register(net.minecraftforge.eventbus.api.IEventBus modEventBus) {
        CHUNK_GENERATORS.register("bounded_flat", () -> BoundedFlatLevelSource.CODEC);
        CHUNK_GENERATORS.register("run_noise", () -> RunSeedNoiseLevelSource.CODEC);
        CHUNK_GENERATORS.register(modEventBus);
    }
}
