package me.badpa.dimswap.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import me.badpa.dimswap.data.PData;
import me.badpa.dimswap.events.DimensionChangeHandler;
import me.badpa.dimswap.events.RespawnHandler;
import me.badpa.dimswap.events.SpawnPointHandler;
import me.badpa.dimswap.events.TabListHandler;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Replaces the NeoForge events and persistent data DimSwap relied on. */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin implements PData.Holder {

    @Unique
    private CompoundTag dimswap$data;

    @Override
    public CompoundTag dimswap$getPersistentData() {
        if (dimswap$data == null) dimswap$data = new CompoundTag();
        return dimswap$data;
    }

    @Override
    public void dimswap$setPersistentData(CompoundTag tag) {
        dimswap$data = tag;
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void dimswap$save(ValueOutput out, CallbackInfo ci) {
        if (dimswap$data != null && !dimswap$data.isEmpty()) out.store(PData.KEY, CompoundTag.CODEC, dimswap$data);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void dimswap$load(ValueInput in, CallbackInfo ci) {
        in.read(PData.KEY, CompoundTag.CODEC).ifPresent(tag -> dimswap$data = tag);
    }

    /** NeoForge EntityTravelToDimensionEvent: returning null cancels the travel. */
    @Inject(method = "teleport(Lnet/minecraft/world/level/portal/TeleportTransition;)Lnet/minecraft/server/level/ServerPlayer;",
            at = @At("HEAD"), cancellable = true)
    private void dimswap$travel(TeleportTransition transition, CallbackInfoReturnable<ServerPlayer> cir) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (self.isRemoved() || transition.newLevel() == null) return;
        if (transition.newLevel().dimension().equals(self.level().dimension())) return;
        if (!DimensionChangeHandler.onTravel(self, transition.newLevel().dimension())) {
            cir.setReturnValue(null);
        }
    }

    /** NeoForge PlayerEvent.TabListNameFormat. */
    @Inject(method = "getTabListDisplayName", at = @At("HEAD"), cancellable = true)
    private void dimswap$tabName(CallbackInfoReturnable<Component> cir) {
        Component name = TabListHandler.computeTabName((ServerPlayer) (Object) this);
        if (name != null) cir.setReturnValue(name);
    }

    /** NeoForge PlayerSetSpawnEvent. */
    @Inject(method = "setRespawnPosition", at = @At("HEAD"))
    private void dimswap$setSpawn(ServerPlayer.RespawnConfig config, boolean sendMessage, CallbackInfo ci) {
        SpawnPointHandler.onSetSpawn((ServerPlayer) (Object) this,
                config == null ? null : config.respawnData().dimension(),
                config == null ? null : config.respawnData().pos());
    }

    /**
     * keepInventory on respawn: vanilla reads the rule from the NEW player's level (the
     * respawn level). With per-group gamerules the death level's group must decide.
     */
    @WrapOperation(method = "restoreFrom", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getGameRules()Lnet/minecraft/world/level/gamerules/GameRules;"))
    private GameRules dimswap$deathLevelRules(ServerLevel level, Operation<GameRules> original,
                                              ServerPlayer that, boolean keepEverything) {
        return original.call(that.level());
    }

    /** Per-group PvP ({@code groupPvp}); the victim's group decides. */
    @Inject(method = "isPvpAllowed", at = @At("HEAD"), cancellable = true)
    private void dimswap$groupPvp(CallbackInfoReturnable<Boolean> cir) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        Boolean pvp = me.badpa.dimswap.config.GroupExtras.pvp(me.badpa.dimswap.config.Config.groupForDim(self.level().dimension()));
        if (pvp != null) cir.setReturnValue(pvp);
    }

    /** NeoForge PlayerRespawnPositionEvent. */
    @Inject(method = "findRespawnPositionAndUseSpawnBlock", at = @At("RETURN"), cancellable = true)
    private void dimswap$respawnPos(boolean consumeSpawnBlock, TeleportTransition.PostTeleportTransition post,
                                    CallbackInfoReturnable<TeleportTransition> cir) {
        TeleportTransition planned = cir.getReturnValue();
        TeleportTransition override = RespawnHandler.onRespawnPosition((ServerPlayer) (Object) this, planned);
        if (override != planned) cir.setReturnValue(override);
    }
}
