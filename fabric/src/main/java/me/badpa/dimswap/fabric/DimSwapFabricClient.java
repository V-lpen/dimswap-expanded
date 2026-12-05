package me.badpa.dimswap.fabric;

import me.badpa.dimswap.client.EditorClient;
import me.badpa.dimswap.editor.EditorPacket;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/** Client entrypoint: receives the in-game editor. Optional; servers never load it. */
public final class DimSwapFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        EditorClient.sender = ClientPlayNetworking::send;
        ClientPlayNetworking.registerGlobalReceiver(EditorPacket.S2C, (payload, context) -> EditorClient.receive(payload));
    }
}
