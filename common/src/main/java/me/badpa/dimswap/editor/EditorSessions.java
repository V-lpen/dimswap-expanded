package me.badpa.dimswap.editor;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.perm.Perms;
import me.badpa.dimswap.platform.Platform;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.security.SecureRandom;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/**
 * Server side of the in-game editor. The client is never trusted: every message re-checks the
 * editor permission, must carry the player's current session id, and a save goes through the same
 * validation as {@code /dimswap reload}. No secret is needed: the server knows which logged-in
 * player sent each packet.
 *
 * <p>Messages (JSON, field {@code t}):
 * <ul>
 *   <li>server → client: {@code open} (config, hash, meta, players), {@code result}, {@code players}, {@code closed}</li>
 *   <li>client → server: {@code save} (base, config), {@code players}, {@code close}</li>
 * </ul>
 */
public final class EditorSessions {
    public static final String NODE = "dimswap.command.editor";
    public static final int OP_LEVEL = 4;
    private static final long IDLE_MS = TimeUnit.MINUTES.toMillis(30);
    private static final long SAVE_GAP_MS = 1000;
    private static final SecureRandom RNG = new SecureRandom();

    private static final class Session {
        final long id = RNG.nextLong();
        final EditorWire.Assembler in = new EditorWire.Assembler();
        long lastUse = System.currentTimeMillis();
        long lastSave;
    }

    private static final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    /** Self-test hook: when set, messages go here instead of over the network. */
    @Nullable public static BiConsumer<ServerPlayer, JsonObject> testSink;

    private EditorSessions() {}

    public static boolean allowed(ServerPlayer p) {
        return Perms.check(p, NODE, OP_LEVEL);
    }

    /** Can this player's client show the editor (DimSwap installed on the client)? */
    public static boolean clientHasEditor(ServerPlayer p) {
        return testSink != null || Platform.get().canSend(p, EditorPacket.S2C);
    }

    /** Start a session and send the editor contents. The caller checked permission and {@link #clientHasEditor}. */
    public static void open(ServerPlayer p) throws java.io.IOException {
        Session s = new Session();
        sessions.put(p.getUUID(), s);
        String config = Config.readRaw();
        JsonObject o = new JsonObject();
        o.addProperty("t", "open");
        o.addProperty("v", EditorWire.PROTOCOL);
        o.add("config", JsonParser.parseString(config));
        o.addProperty("hash", ConfigEditService.hash(config));
        o.add("meta", ConfigEditService.meta(((net.minecraft.server.level.ServerLevel) p.level()).getServer()));
        o.add("players", ConfigEditService.players(((net.minecraft.server.level.ServerLevel) p.level()).getServer()));
        o.addProperty("version", Platform.get().modVersion());
        send(p, s.id, o);
        DimSwap.LOGGER.info("DimSwap editor opened by {}", p.getPlainTextName());
    }

    public static void forget(ServerPlayer p) {
        sessions.remove(p.getUUID());
    }

    public static void clear() {
        sessions.clear();
    }

    /** A chunk from a client. Runs on the server thread. */
    public static void receive(ServerPlayer p, EditorPacket packet) {
        Session s = sessions.get(p.getUUID());
        if (s == null || s.id != packet.session()) {
            closed(p, packet.session(), "This editor session has ended. Run /dimswap editor again.");
            return;
        }
        if (!allowed(p)) {
            sessions.remove(p.getUUID());
            closed(p, s.id, "You no longer have permission to use the editor.");
            return;
        }
        long now = System.currentTimeMillis();
        if (now - s.lastUse > IDLE_MS) {
            sessions.remove(p.getUUID());
            closed(p, s.id, "The editor session expired after 30 minutes idle. Run /dimswap editor again.");
            return;
        }
        s.lastUse = now;
        String text;
        try {
            text = s.in.accept(packet);
        } catch (IllegalArgumentException e) {
            DimSwap.LOGGER.warn("DimSwap editor: bad message from {}: {}", p.getPlainTextName(), e.getMessage());
            return;
        }
        if (text == null) return;
        JsonObject msg;
        try {
            msg = JsonParser.parseString(text).getAsJsonObject();
        } catch (Exception e) {
            DimSwap.LOGGER.warn("DimSwap editor: unreadable message from {}", p.getPlainTextName());
            return;
        }
        handle(p, s, msg);
    }

    /** Act on a whole message (also called by the self-test). */
    static void handle(ServerPlayer p, Session s, JsonObject msg) {
        String t = msg.has("t") ? msg.get("t").getAsString() : "";
        MinecraftServer server = ((net.minecraft.server.level.ServerLevel) p.level()).getServer();
        switch (t) {
            case "players" -> {
                JsonObject o = new JsonObject();
                o.addProperty("t", "players");
                o.add("players", ConfigEditService.players(server));
                send(p, s.id, o);
            }
            case "close" -> sessions.remove(p.getUUID(), s);
            case "save" -> {
                JsonObject o = new JsonObject();
                o.addProperty("t", "result");
                long now = System.currentTimeMillis();
                if (now - s.lastSave < SAVE_GAP_MS) {
                    o.addProperty("ok", false);
                    o.addProperty("error", "Saving too fast; wait a second.");
                    send(p, s.id, o);
                    return;
                }
                s.lastSave = now;
                if (!msg.has("config") || !msg.get("config").isJsonObject()) {
                    o.addProperty("ok", false);
                    o.addProperty("error", "No config in the save.");
                    send(p, s.id, o);
                    return;
                }
                String base = msg.has("base") && msg.get("base").isJsonPrimitive() ? msg.get("base").getAsString() : null;
                ConfigEditService.Result r;
                try {
                    r = ConfigEditService.save(server, msg.get("config").toString(), base, p.getPlainTextName());
                } catch (Exception e) {
                    DimSwap.LOGGER.error("DimSwap editor save failed", e);
                    r = new ConfigEditService.Result(false, null, "Save failed: " + e.getMessage(), null, null);
                }
                o.addProperty("ok", r.ok());
                if (r.hash() != null) o.addProperty("hash", r.hash());
                if (r.error() != null) o.addProperty("error", r.error());
                if (r.conflictConfig() != null) {
                    o.add("conflict", JsonParser.parseString(r.conflictConfig()));
                    o.addProperty("conflictHash", r.conflictHash());
                }
                send(p, s.id, o);
            }
            default -> DimSwap.LOGGER.warn("DimSwap editor: unknown message '{}' from {}", t, p.getPlainTextName());
        }
    }

    /** Self-test: run a message as if the player's client had sent it in their current session. */
    public static boolean testHandle(ServerPlayer p, JsonObject msg) {
        Session s = sessions.get(p.getUUID());
        if (s == null) return false;
        handle(p, s, msg);
        return true;
    }

    /** Self-test: the player's current session id, or 0. */
    public static long testSession(ServerPlayer p) {
        Session s = sessions.get(p.getUUID());
        return s == null ? 0 : s.id;
    }

    private static void closed(ServerPlayer p, long session, String reason) {
        JsonObject o = new JsonObject();
        o.addProperty("t", "closed");
        o.addProperty("reason", reason);
        send(p, session, o);
    }

    private static void send(ServerPlayer p, long session, JsonObject o) {
        if (testSink != null) {
            testSink.accept(p, o);
            return;
        }
        for (EditorPacket packet : EditorWire.split(session, true, o.toString())) Platform.get().send(p, packet);
    }
}
