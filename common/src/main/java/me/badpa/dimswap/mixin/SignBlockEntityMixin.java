package me.badpa.dimswap.mixin;

import me.badpa.dimswap.events.SignPortals;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.FilteredText;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Writing a [DimSwap] sign: check permission and target, then style and wax it. */
@Mixin(SignBlockEntity.class)
public abstract class SignBlockEntityMixin {

    @Inject(method = "updateSignText", at = @At("TAIL"))
    private void dimswap$signCreated(Player player, net.minecraft.world.level.block.entity.SignTextSlot front, List<FilteredText> lines, CallbackInfo ci) {
        if (player instanceof ServerPlayer sp) SignPortals.onWritten(sp, (SignBlockEntity) (Object) this, front);
    }
}
