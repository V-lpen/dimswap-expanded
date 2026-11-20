package me.badpa.dimswap.mixin;

import me.badpa.dimswap.gamerules.GroupClock;
import me.badpa.dimswap.gamerules.LevelDataDimension;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.DerivedLevelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * When the level's group runs its own clock / weather, read and write the group's
 * state instead of the overworld's. (Vanilla's setters here are no-ops, so writes
 * from a non-overworld level used to be dropped.)
 */
@Mixin(DerivedLevelData.class)
public abstract class DerivedLevelDataMixin implements LevelDataDimension {
    @Unique private ResourceKey<Level> dimswap$dim;

    @Override
    public void dimswap$setDimension(ResourceKey<Level> dim) {
        this.dimswap$dim = dim;
    }

    // ── time ──
    @Inject(method = "getDayTime", at = @At("HEAD"), cancellable = true)
    private void dimswap$getDayTime(CallbackInfoReturnable<Long> cir) {
        GroupClock.State s = GroupClock.time(dimswap$dim);
        if (s != null) cir.setReturnValue(s.dayTime);
    }

    @Inject(method = "setDayTime", at = @At("HEAD"), cancellable = true)
    private void dimswap$setDayTime(long v, CallbackInfo ci) {
        GroupClock.State s = GroupClock.time(dimswap$dim);
        if (s != null) { s.dayTime = v; GroupClock.markDirty(); ci.cancel(); }
    }

    // ── weather ──
    @Inject(method = "isRaining", at = @At("HEAD"), cancellable = true)
    private void dimswap$isRaining(CallbackInfoReturnable<Boolean> cir) {
        GroupClock.State s = GroupClock.weather(dimswap$dim);
        if (s != null) cir.setReturnValue(s.raining);
    }

    @Inject(method = "setRaining", at = @At("HEAD"), cancellable = true)
    private void dimswap$setRaining(boolean v, CallbackInfo ci) {
        GroupClock.State s = GroupClock.weather(dimswap$dim);
        if (s != null) { s.raining = v; GroupClock.markDirty(); ci.cancel(); }
    }

    @Inject(method = "isThundering", at = @At("HEAD"), cancellable = true)
    private void dimswap$isThundering(CallbackInfoReturnable<Boolean> cir) {
        GroupClock.State s = GroupClock.weather(dimswap$dim);
        if (s != null) cir.setReturnValue(s.thundering);
    }

    @Inject(method = "setThundering", at = @At("HEAD"), cancellable = true)
    private void dimswap$setThundering(boolean v, CallbackInfo ci) {
        GroupClock.State s = GroupClock.weather(dimswap$dim);
        if (s != null) { s.thundering = v; GroupClock.markDirty(); ci.cancel(); }
    }

    @Inject(method = "getRainTime", at = @At("HEAD"), cancellable = true)
    private void dimswap$getRainTime(CallbackInfoReturnable<Integer> cir) {
        GroupClock.State s = GroupClock.weather(dimswap$dim);
        if (s != null) cir.setReturnValue(s.rainTime);
    }

    @Inject(method = "setRainTime", at = @At("HEAD"), cancellable = true)
    private void dimswap$setRainTime(int v, CallbackInfo ci) {
        GroupClock.State s = GroupClock.weather(dimswap$dim);
        if (s != null) { s.rainTime = v; GroupClock.markDirty(); ci.cancel(); }
    }

    @Inject(method = "getThunderTime", at = @At("HEAD"), cancellable = true)
    private void dimswap$getThunderTime(CallbackInfoReturnable<Integer> cir) {
        GroupClock.State s = GroupClock.weather(dimswap$dim);
        if (s != null) cir.setReturnValue(s.thunderTime);
    }

    @Inject(method = "setThunderTime", at = @At("HEAD"), cancellable = true)
    private void dimswap$setThunderTime(int v, CallbackInfo ci) {
        GroupClock.State s = GroupClock.weather(dimswap$dim);
        if (s != null) { s.thunderTime = v; GroupClock.markDirty(); ci.cancel(); }
    }

    @Inject(method = "getClearWeatherTime", at = @At("HEAD"), cancellable = true)
    private void dimswap$getClearWeatherTime(CallbackInfoReturnable<Integer> cir) {
        GroupClock.State s = GroupClock.weather(dimswap$dim);
        if (s != null) cir.setReturnValue(s.clearWeatherTime);
    }

    @Inject(method = "setClearWeatherTime", at = @At("HEAD"), cancellable = true)
    private void dimswap$setClearWeatherTime(int v, CallbackInfo ci) {
        GroupClock.State s = GroupClock.weather(dimswap$dim);
        if (s != null) { s.clearWeatherTime = v; GroupClock.markDirty(); ci.cancel(); }
    }
}
