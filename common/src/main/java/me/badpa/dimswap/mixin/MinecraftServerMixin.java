package me.badpa.dimswap.mixin;

import me.badpa.dimswap.worlds.DimSwapWorlds;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Re-create DimSwap-made worlds right after vanilla creates its own, before any player loads. */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin {
    @Inject(method = "createLevels", at = @At("TAIL"))
    private void dimswap$createSavedWorlds(CallbackInfo ci) {
        DimSwapWorlds.loadAll((MinecraftServer) (Object) this);
    }

    /** Vanilla resends the server's clocks to everyone when advance_time changes; fix up group players. */
    @Inject(method = "onGameRuleChanged", at = @At("TAIL"))
    private void dimswap$resyncGroupClocks(net.minecraft.world.level.gamerules.GameRule<?> rule, Object value, CallbackInfo ci) {
        if (rule == net.minecraft.world.level.gamerules.GameRules.ADVANCE_TIME) {
            me.badpa.dimswap.gamerules.GroupClock.resyncAll();
        }
    }
}
