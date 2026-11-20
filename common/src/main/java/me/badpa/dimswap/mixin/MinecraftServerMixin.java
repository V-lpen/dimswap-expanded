package me.badpa.dimswap.mixin;

import me.badpa.dimswap.worlds.DimSwapWorlds;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.progress.ChunkProgressListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Re-create DimSwap-made worlds right after vanilla creates its own, before any player loads. */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin {
    @Inject(method = "createLevels", at = @At("TAIL"))
    private void dimswap$createSavedWorlds(ChunkProgressListener listener, CallbackInfo ci) {
        DimSwapWorlds.loadAll((MinecraftServer) (Object) this);
    }
}
