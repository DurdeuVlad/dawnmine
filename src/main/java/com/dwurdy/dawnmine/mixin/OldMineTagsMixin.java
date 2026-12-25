package com.dwurdy.dawnmine.mixin;

import com.dwurdy.dawnmine.encounter.OldMineTags;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Reads the mine's tags of a Minecraft 1.20.1 world while an entity is loaded. NeoForge has no event that
 * shows the saved data, and by the time the entity joins the level the old tags are gone.
 */
@Mixin(Entity.class)
abstract class OldMineTagsMixin {
    @Inject(method = "load", at = @At("TAIL"))
    private void dawnmine$adoptOldTags(CompoundTag saved, CallbackInfo ci) {
        if (saved.contains("ForgeData")) {
            OldMineTags.adopt(((Entity) (Object) this).getPersistentData(), saved);
        }
    }
}
