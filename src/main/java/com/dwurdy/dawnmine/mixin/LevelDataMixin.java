package com.dwurdy.dawnmine.mixin;

import com.dwurdy.dawnmine.SavedDimensions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.storage.PrimaryLevelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** What the game writes into level.dat. Forge has no event that can change it. */
@Mixin(PrimaryLevelData.class)
abstract class LevelDataMixin {
    // Both names of createTag: in development and on a real server. Mixin's annotation processor would write the
    // second one for us, but with any annotation processor javac 17 rejects our anonymous classes in the
    // Minecraft jar that GitHub builds against ("variable o is already defined").
    @Inject(method = {"createTag", "m_6626_"}, at = @At("RETURN"), remap = false)
    private void dawnmine$leaveOutDimension(CallbackInfoReturnable<CompoundTag> saved) {
        SavedDimensions.leaveOutMine(saved.getReturnValue());
    }
}
