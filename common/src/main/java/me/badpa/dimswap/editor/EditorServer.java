package me.badpa.dimswap.editor;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.events.DifficultySync;
import me.badpa.dimswap.gamerules.GroupGameRules;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Embedded web editor for config/dimswap.json. Started on demand by
 * {@code /dimswap editor}; access needs a random session token that expires after
 * {@link #IDLE_TIMEOUT_MS} without use. Only the config is ever served.
 */
public final class EditorServer {
    private static final long IDLE_TIMEOUT_MS = TimeUnit.MINUTES.toMillis(30);
    private static final long CLOSE_GRACE_MS = TimeUnit.SECONDS.toMillis(15);
    private static final int MAX_BODY = 1 << 20;
    private static final int MAX_FAILS = 10;
    private static final long BLOCK_MS = TimeUnit.MINUTES.toMillis(5);
    private static final SecureRandom RNG = new SecureRandom();

    private static HttpServer http;
    private static MinecraftServer mc;
    private static volatile String token;
    private static volatile long lastUse;
    private static final Map<String, int[]> fails = new ConcurrentHashMap<>();
    private static final Map<String, Long> blockedUntil = new ConcurrentHashMap<>();

    private EditorServer() {}

    /** Start (if needed) and issue a fresh token. Returns the token. */
    public static synchronized String open(MinecraftServer server) throws IOException {
        mc = server;
        if (http == null) {
            http = HttpServer.create(new InetSocketAddress(Config.editorBind(), Config.editorPort()), 0);
            http.createContext("/", EditorServer::handle);
            http.setExecutor(Executors.newFixedThreadPool(2, r -> {
                Thread t = new Thread(r, "DimSwap-Editor");
                t.setDaemon(true);
                return t;
            }));
            http.start();
            DimSwap.LOGGER.info("DimSwap editor listening on {}:{}", Config.editorBind(), Config.editorPort());
        }
        byte[] b = new byte[24];
        RNG.nextBytes(b);
        token = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        lastUse = System.currentTimeMillis();
        return token;
    }

    public static synchronized void close() {
        token = null;
        if (http != null) {
            http.stop(0);
            http = null;
            DimSwap.LOGGER.info("DimSwap editor stopped");
        }
    }

    public static boolean running() { return http != null; }

    /**
     * The page was closed: stop the editor after a short grace period, unless another
     * request arrives first (e.g. the page was just reloaded).
     */
    private static void scheduleClose() {
        long requestedAt = lastUse;
        Thread t = new Thread(() -> {
            try { Thread.sleep(CLOSE_GRACE_MS); } catch (InterruptedException e) { return; }
            synchronized (EditorServer.class) {
                if (lastUse == requestedAt && http != null) {
                    DimSwap.LOGGER.info("DimSwap editor page closed — stopping editor");
                    close();
                }
            }
        }, "DimSwap-Editor-Close");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Address to put in the editor link when no publicHost is configured: 127.0.0.1 in
     * singleplayer, else the server's server-ip, else this machine's first non-loopback
     * IPv4 address, else 127.0.0.1.
     */
    public static String guessHost(MinecraftServer server) {
        if (!server.isDedicatedServer()) return "127.0.0.1";
        String ip = server.getLocalIp();
        if (ip != null && !ip.isBlank() && !ip.equals("0.0.0.0")) return ip;
        try {
            for (var nic : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                if (!nic.isUp() || nic.isLoopback() || nic.isVirtual()) continue;
                for (var addr : java.util.Collections.list(nic.getInetAddresses())) {
                    if (addr instanceof java.net.Inet4Address && !addr.isLoopbackAddress() && !addr.isLinkLocalAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "127.0.0.1";
    }

    private static boolean tokenOk(String given) {
        String t = token;
        if (t == null || given == null) return false;
        if (System.currentTimeMillis() - lastUse > IDLE_TIMEOUT_MS) {
            token = null;
            return false;
        }
        return MessageDigest.isEqual(t.getBytes(StandardCharsets.UTF_8), given.getBytes(StandardCharsets.UTF_8));
    }

    private static void handle(HttpExchange ex) throws IOException {
        try (ex) {
            String ip = ex.getRemoteAddress().getAddress().getHostAddress();
            Long until = blockedUntil.get(ip);
            if (until != null && until > System.currentTimeMillis()) {
                send(ex, 429, "text/plain", "Too many bad tokens; try again later.");
                return;
            }
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();

            if (path.equals("/") && method.equals("GET")) {
                send(ex, 200, "text/html; charset=utf-8", page());
                return;
            }
            if (!path.startsWith("/api/")) {
                send(ex, 404, "text/plain", "Not found");
                return;
            }
            if (!tokenOk(ex.getRequestHeaders().getFirst("X-DimSwap-Token"))) {
                int n = fails.computeIfAbsent(ip, k -> new int[1])[0]++ + 1;
                if (n >= MAX_FAILS) {
                    blockedUntil.put(ip, System.currentTimeMillis() + BLOCK_MS);
                    fails.remove(ip);
                }
                send(ex, 401, "application/json", "{\"error\":\"Session expired or invalid. Run /dimswap editor again.\"}");
                return;
            }
            fails.remove(ip);
            lastUse = System.currentTimeMillis();

            switch (method + " " + path) {
                case "GET /api/config" -> send(ex, 200, "application/json", Config.readRaw());
                case "GET /api/meta" -> send(ex, 200, "application/json", meta());
                case "POST /api/config" -> save(ex, ip);
                case "GET /api/players" -> send(ex, 200, "application/json", players());
                case "POST /api/close" -> { scheduleClose(); send(ex, 200, "application/json", "{\"ok\":true}"); }
                default -> send(ex, 404, "application/json", "{\"error\":\"Not found\"}");
            }
        } catch (Exception e) {
            DimSwap.LOGGER.warn("DimSwap editor request failed", e);
        }
    }

    private static void save(HttpExchange ex, String ip) throws Exception {
        byte[] body;
        boolean aliasesChanged;
        try (InputStream in = ex.getRequestBody()) {
            body = in.readNBytes(MAX_BODY + 1);
        }
        if (body.length > MAX_BODY) {
            send(ex, 413, "application/json", "{\"error\":\"Config too large\"}");
            return;
        }
        try {
            aliasesChanged = !aliasesOf(Config.readRaw()).equals(aliasesOf(new String(body, StandardCharsets.UTF_8)));
            Config.writeRaw(new String(body, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            JsonObject err = new JsonObject();
            err.addProperty("error", e.getMessage());
            send(ex, 400, "application/json", err.toString());
            return;
        }
        // Reload on the server thread so nothing reads half-swapped config.
        CompletableFuture<Void> done = new CompletableFuture<>();
        mc.execute(() -> {
            try {
                Config.load();
                DifficultySync.syncAll(mc);
                if (Config.groupGameRulesEnabled()) {
                    for (ServerPlayer p : mc.getPlayerList().getPlayers()) GroupGameRules.syncClientRules(p);
                }
                done.complete(null);
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        done.get(10, TimeUnit.SECONDS);
        DimSwap.LOGGER.info("DimSwap config saved from web editor ({})", ip);
        // Alias commands are registered at startup, so changes need a restart.
        send(ex, 200, "application/json", "{\"ok\":true,\"restartNeeded\":" + aliasesChanged + "}");
    }

    /** The "aliases" array of a config text (as a JSON tree), for change detection. */
    private static com.google.gson.JsonElement aliasesOf(String json) {
        try {
            com.google.gson.JsonElement a = com.google.gson.JsonParser.parseString(json).getAsJsonObject().get("aliases");
            return a == null ? new JsonArray() : a;
        } catch (Exception e) {
            return new JsonArray();
        }
    }

    /** Online players with their dimension, group, gamemode and block position. */
    private static String players() throws Exception {
        CompletableFuture<String> f = new CompletableFuture<>();
        mc.execute(() -> { try {
            JsonArray out = new JsonArray();
            for (ServerPlayer p : mc.getPlayerList().getPlayers()) {
                JsonObject o = new JsonObject();
                o.addProperty("name", p.getGameProfile().getName());
                o.addProperty("uuid", p.getStringUUID());
                o.addProperty("dimension", p.level().dimension().location().toString());
                o.addProperty("group", Config.groupForDim(p.level().dimension()));
                o.addProperty("gamemode", p.gameMode.getGameModeForPlayer().getName());
                o.addProperty("x", p.getBlockX());
                o.addProperty("y", p.getBlockY());
                o.addProperty("z", p.getBlockZ());
                out.add(o);
            }
            f.complete(out.toString());
        } catch (Throwable t) { f.completeExceptionally(t); } });
        return f.get(10, TimeUnit.SECONDS);
    }

    /** Loaded dimensions and gamerule ids/types for the editor's pickers. */
    private static String meta() throws Exception {
        CompletableFuture<String> f = new CompletableFuture<>();
        mc.execute(() -> { try {
            JsonObject o = new JsonObject();
            JsonArray dims = new JsonArray();
            for (ServerLevel l : mc.getAllLevels()) dims.add(l.dimension().location().toString());
            o.add("dimensions", dims);
            JsonObject rules = new JsonObject();
            GameRules defaults = mc.getGameRules();
            for (var e : GroupGameRules.allKeys().entrySet()) {
                if (GroupGameRules.UNSUPPORTED.contains(e.getKey())) continue;
                GameRules.Value<?> v = defaults.getRule(e.getValue());
                JsonObject r = new JsonObject();
                r.addProperty("type", v instanceof GameRules.BooleanValue ? "bool" : "int");
                r.addProperty("global", v.serialize());
                rules.add(e.getKey(), r);
            }
            o.add("gamerules", rules);
            o.addProperty("serverDifficulty", mc.getWorldData().getDifficulty().getKey());
            f.complete(o.toString());
        } catch (Throwable t) { f.completeExceptionally(t); } });
        return f.get(10, TimeUnit.SECONDS);
    }

    private static String pageCache;

    private static String page() throws IOException {
        if (pageCache == null) {
            try (InputStream in = EditorServer.class.getResourceAsStream("/assets/dimswap/editor/index.html")) {
                if (in == null) throw new IOException("editor page missing from jar");
                pageCache = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        return pageCache;
    }

    private static void send(HttpExchange ex, int code, String type, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.getResponseHeaders().set("X-Frame-Options", "DENY");
        ex.getResponseHeaders().set("Referrer-Policy", "no-referrer");
        ex.sendResponseHeaders(code, b.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(b);
        }
    }
}
