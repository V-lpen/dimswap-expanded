package me.badpa.dimswap.mixin;

import me.badpa.dimswap.debug.SelfTest;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The self-test bot's connection goes nowhere, so its packets are dropped before the loader
 * checks them: mods that send their own payloads on join (Curios) would otherwise refuse a
 * connection that never negotiated them. Never matches a real player.
 */
@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class SelfTestPacketMixin {
    @Shadow @Final protected Connection connection;

    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V",
            at = @At("HEAD"), cancellable = true)
    private void dimswap$dropSelfTestPackets(Packet<?> packet, @Nullable PacketSendListener listener, CallbackInfo ci) {
        if (connection instanceof SelfTest.DummyConnection) ci.cancel();
    }
}
