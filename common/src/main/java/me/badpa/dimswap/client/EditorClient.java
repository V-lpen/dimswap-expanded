package me.badpa.dimswap.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.editor.EditorPacket;
import me.badpa.dimswap.editor.EditorWire;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.function.Consumer;

/** Client end of the in-game editor: turns server messages into the editor screen. Client only. */
public final class EditorClient {
    /** Set by the loader's client entrypoint. */
    public static Consumer<CustomPacketPayload> sender;

    private static final EditorWire.Assembler in = new EditorWire.Assembler();
    private static long session;

    private EditorClient() {}

    public static void receive(EditorPacket packet) {
        String text;
        try {
            text = in.accept(packet);
        } catch (IllegalArgumentException e) {
            DimSwap.LOGGER.warn("DimSwap editor: bad message from the server: {}", e.getMessage());
            return;
        }
        if (text == null) return;
        JsonObject msg;
        try {
            msg = JsonParser.parseString(text).getAsJsonObject();
        } catch (Exception e) {
            DimSwap.LOGGER.warn("DimSwap editor: unreadable message from the server");
            return;
        }
        long id = packet.session();
        Minecraft.getInstance().execute(() -> handle(id, msg));
    }

    private static void handle(long id, JsonObject msg) {
        Minecraft mc = Minecraft.getInstance();
        String t = msg.has("t") ? msg.get("t").getAsString() : "";
        if (t.equals("open")) {
            int v = msg.has("v") ? msg.get("v").getAsInt() : 0;
            if (v != EditorWire.PROTOCOL) {
                String serverVersion = msg.has("version") ? msg.get("version").getAsString() : "?";
                if (mc.player != null) mc.player.displayClientMessage(Component.literal(
                        "This server runs DimSwap " + serverVersion + ", whose editor doesn't match the DimSwap on your client. Install the same version as the server.")
                        .withStyle(ChatFormatting.RED), false);
                return;
            }
            session = id;
            mc.setScreen(new EditorScreen(msg));
            return;
        }
        if (id != session) return;
        EditorScreen screen = EditorScreen.current;
        if (screen != null) {
            screen.onMessage(t, msg);
        } else if (t.equals("closed") && mc.player != null && msg.has("reason")) {
            mc.player.displayClientMessage(Component.literal(msg.get("reason").getAsString()).withStyle(ChatFormatting.GRAY), false);
        }
    }

    static void send(JsonObject msg) {
        if (sender == null) return;
        for (EditorPacket p : EditorWire.split(session, false, msg.toString())) sender.accept(p);
    }
}
