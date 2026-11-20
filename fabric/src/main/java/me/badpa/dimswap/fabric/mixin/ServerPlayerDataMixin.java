package me.badpa.dimswap.fabric.mixin;

import me.badpa.dimswap.fabric.FabricPlatform;
import me.badpa.dimswap.fabric.PlayerDataHolder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fabric stand-in for NeoForge's {@code Entity#getPersistentData()}, saved under {@code dimswap:data}. */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerDataMixin implements PlayerDataHolder {
    @Unique
    private CompoundTag dimswap$data;

    @Override
    public CompoundTag dimswap$getPersistentData() {
        if (dimswap$data == null) dimswap$data = new CompoundTag();
        return dimswap$data;
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void dimswap$save(CompoundTag tag, CallbackInfo ci) {
        if (dimswap$data != null && !dimswap$data.isEmpty()) tag.put(FabricPlatform.DATA_KEY, dimswap$data);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void dimswap$load(CompoundTag tag, CallbackInfo ci) {
        if (tag.contains(FabricPlatform.DATA_KEY, Tag.TAG_COMPOUND)) dimswap$data = tag.getCompound(FabricPlatform.DATA_KEY);
    }
}
