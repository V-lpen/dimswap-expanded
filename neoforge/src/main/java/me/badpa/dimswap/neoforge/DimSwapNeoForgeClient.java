package me.badpa.dimswap.neoforge;

import me.badpa.dimswap.client.EditorClient;
import me.badpa.dimswap.editor.EditorPacket;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client-only wiring; never loaded on a dedicated server. */
final class DimSwapNeoForgeClient {
    private DimSwapNeoForgeClient() {}

    static void init() {
        EditorClient.sender = PacketDistributor::sendToServer;
    }

    static void receive(EditorPacket packet) {
        EditorClient.receive(packet);
    }
}
