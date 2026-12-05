package me.badpa.dimswap.mixin;

import me.badpa.dimswap.events.SignPortals;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Clicking a [DimSwap] sign teleports. */
@Mixin(SignBlock.class)
public abstract class SignBlockMixin {

    @Inject(method = "useWithoutItem", at = @At("HEAD"), cancellable = true)
    private void dimswap$signPortal(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit,
                                    CallbackInfoReturnable<InteractionResult> cir) {
        if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return;
        if (level.getBlockEntity(pos) instanceof SignBlockEntity sign && SignPortals.use(sp, sign)) {
            cir.setReturnValue(InteractionResult.SUCCESS);
        }
    }
}
