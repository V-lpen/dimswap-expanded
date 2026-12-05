package me.badpa.dimswap.neoforge;

import me.badpa.dimswap.client.EditorClient;
import me.badpa.dimswap.editor.EditorPacket;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

/** Client-only wiring; never loaded on a dedicated server. */
final class DimSwapNeoForgeClient {
    private DimSwapNeoForgeClient() {}

    static void init() {
        EditorClient.sender = p -> ClientPacketDistributor.sendToServer(p);
    }

    static void receive(EditorPacket packet) {
        EditorClient.receive(packet);
    }
}
