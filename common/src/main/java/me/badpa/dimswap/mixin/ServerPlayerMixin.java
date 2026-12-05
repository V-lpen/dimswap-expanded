package me.badpa.dimswap.mixin;

import me.badpa.dimswap.events.DimensionChangeHandler;
import me.badpa.dimswap.events.RespawnHandler;
import me.badpa.dimswap.events.SpawnPointHandler;
import me.badpa.dimswap.events.TabListHandler;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Dimension travel, tab list name, spawn point and respawn hooks shared by every loader. */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin {

    /** NeoForge EntityTravelToDimensionEvent: returning null cancels the travel. */
    @Inject(method = "changeDimension", at = @At("HEAD"), cancellable = true)
    private void dimswap$travel(DimensionTransition transition, CallbackInfoReturnable<Entity> cir) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (self.isRemoved() || transition.newLevel() == null) return;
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
    private void dimswap$setSpawn(ResourceKey<Level> dim, BlockPos pos, float angle, boolean forced,
                                  boolean sendMessage, CallbackInfo ci) {
        SpawnPointHandler.onSetSpawn((ServerPlayer) (Object) this, dim, pos);
    }

    /**
     * keepInventory on respawn: vanilla reads the rule from the NEW player's level (the
     * respawn level). With per-group gamerules the death level's group must decide, so
     * read it from the old player instead.
     */
    @WrapOperation(method = "restoreFrom", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getGameRules()Lnet/minecraft/world/level/GameRules;"))
    private GameRules dimswap$deathLevelRules(Level level, Operation<GameRules> original,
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
    private void dimswap$respawnPos(boolean keepInventory, DimensionTransition.PostDimensionTransition post,
                                    CallbackInfoReturnable<DimensionTransition> cir) {
        DimensionTransition planned = cir.getReturnValue();
        DimensionTransition override = RespawnHandler.onRespawnPosition((ServerPlayer) (Object) this, planned);
        if (override != planned) cir.setReturnValue(override);
    }
}
