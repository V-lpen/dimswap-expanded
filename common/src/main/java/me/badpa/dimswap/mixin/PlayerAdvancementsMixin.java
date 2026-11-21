package me.badpa.dimswap.mixin;

import me.badpa.dimswap.config.Config;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Advancement lock: while a player is in a locked group (see {@code advancementLock} in the
 * config; every group except the overworld's own by default) no criterion can be awarded,
 * by gameplay or by /advancement grant. That also blocks the recipes advancements unlock, so
 * nothing earned in a creative-style group leaks into survival.
 */
@Mixin(PlayerAdvancements.class)
public abstract class PlayerAdvancementsMixin {
    @Shadow private ServerPlayer player;

    @Inject(method = "award", at = @At("HEAD"), cancellable = true)
    private void dimswap$lock(AdvancementHolder holder, String criterion, CallbackInfoReturnable<Boolean> cir) {
        if (player != null && Config.advancementsLocked(Config.groupForDim(player.level().dimension()))) {
            cir.setReturnValue(false);
        }
    }
}
