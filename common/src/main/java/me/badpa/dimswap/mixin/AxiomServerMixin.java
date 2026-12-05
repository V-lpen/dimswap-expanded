package me.badpa.dimswap.mixin;

import me.badpa.dimswap.config.GroupExtras;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@code "axiomUseInCreative": true}: Axiom treats a player in creative mode as op, the same as
 * WorldEdit's {@code use-in-creative}. Every server-side Axiom check (restrictions, permissions)
 * starts with its private {@code isOp} (op level 2), and Axiom re-checks restrictions every tick,
 * so switching game mode takes effect at once. Applies only when Axiom is installed; does nothing
 * (and fails nothing) otherwise or if a future Axiom drops the method.
 */
@Pseudo
@Mixin(targets = "com.moulberry.axiom.AxiomServer", remap = false)
public abstract class AxiomServerMixin {
    @Inject(method = "isOp", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void dimswap$creativeCountsAsOp(ServerPlayer player, CallbackInfoReturnable<Boolean> cir) {
        if (GroupExtras.axiomUseInCreative() && player.gameMode.getGameModeForPlayer() == GameType.CREATIVE) {
            cir.setReturnValue(true);
        }
    }
}
