package me.badpa.dimswap.mixin;

import me.badpa.dimswap.events.TabListHandler;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Group display name in front of the player's name in chat ({@code chatPrefix}). */
@Mixin(Player.class)
public abstract class PlayerDisplayNameMixin {

    @Inject(method = "getDisplayName", at = @At("RETURN"), cancellable = true)
    private void dimswap$chatPrefix(CallbackInfoReturnable<Component> cir) {
        if (!((Object) this instanceof ServerPlayer sp)) return;
        Component prefix = TabListHandler.chatPrefix(sp);
        if (prefix != null) cir.setReturnValue(Component.empty().append(prefix).append(cir.getReturnValue()));
    }
}
