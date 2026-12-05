package me.badpa.dimswap.mixin;

import me.badpa.dimswap.events.GroupPortals;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Group nether copies: see {@link GroupPortals#nether}. */
@Mixin(NetherPortalBlock.class)
public abstract class NetherPortalBlockMixin {

    @Shadow
    private DimensionTransition getExitPortal(ServerLevel level, Entity entity, BlockPos pos, BlockPos exitPos,
                                              boolean isNether, WorldBorder worldBorder) {
        throw new AssertionError();
    }

    @Inject(method = "getPortalDestination", at = @At("HEAD"), cancellable = true)
    private void dimswap$groupNether(ServerLevel level, Entity entity, BlockPos pos, CallbackInfoReturnable<DimensionTransition> cir) {
        GroupPortals.Result r = GroupPortals.nether(level, entity, pos, this::getExitPortal);
        if (r != null) cir.setReturnValue(r.transition());
    }
}
