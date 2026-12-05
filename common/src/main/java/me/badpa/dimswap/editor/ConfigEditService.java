package me.badpa.dimswap.editor;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.gamerules.GroupGameRules;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRules;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** What the config editor reads and how it saves. Call on the server thread. */
public final class ConfigEditService {
    private ConfigEditService() {}

    /** Outcome of a save: exactly one of ok / error / conflict. */
    public record Result(boolean ok, @Nullable String hash,
                         @Nullable String error, @Nullable String conflictConfig, @Nullable String conflictHash) {
        static Result ok(String hash) { return new Result(true, hash, null, null, null); }
        static Result error(String msg) { return new Result(false, null, msg, null, null); }
        static Result conflict(String config, String hash) { return new Result(false, null, null, config, hash); }
    }

    public static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Validate and save a whole config, keep {@code dimswap.json.bak}, reload and re-apply it.
     * {@code baseHash} is the hash of the config the editor started from: if the file changed since,
     * nothing is saved and the current file comes back as a conflict. Null skips that check.
     */
    public static Result save(MinecraftServer server, String text, @Nullable String baseHash, String who) throws IOException {
        String current = Config.readRaw();
        if (baseHash != null && !hash(current).equals(baseHash)) return Result.conflict(current, hash(current));
        try {
            Config.writeRaw(text);
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
        Config.load();
        DimSwap.afterConfigChange(server);
        DimSwap.LOGGER.info("DimSwap config saved from the editor by {}", who);
        return Result.ok(hash(Config.readRaw()));
    }

    /** Online players with their group, dimension, game mode and block position. */
    public static JsonArray players(MinecraftServer server) {
        JsonArray out = new JsonArray();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            JsonObject o = new JsonObject();
            o.addProperty("name", p.getPlainTextName());
            o.addProperty("dimension", p.level().dimension().identifier().toString());
            o.addProperty("group", Config.groupForDim(p.level().dimension()));
            o.addProperty("gamemode", p.gameMode.getGameModeForPlayer().getName());
            o.addProperty("x", p.getBlockX());
            o.addProperty("y", p.getBlockY());
            o.addProperty("z", p.getBlockZ());
            out.add(o);
        }
        return out;
    }

    /** Loaded dimensions, gamerules (type and global value) and server defaults, for the editor's pickers. */
    public static JsonObject meta(MinecraftServer server) {
        JsonObject o = new JsonObject();
        JsonArray dims = new JsonArray();
        for (ServerLevel l : server.getAllLevels()) dims.add(l.dimension().identifier().toString());
        o.add("dimensions", dims);
        JsonObject rules = new JsonObject();
        GameRules defaults = server.getGlobalGameRules();
        for (var e : GroupGameRules.allKeys().entrySet()) {
            if (GroupGameRules.UNSUPPORTED.contains(e.getKey())) continue;
            GameRule<?> rule = e.getValue();
            String global;
            try {
                global = defaults.getAsString(rule);
            } catch (IllegalArgumentException notEnabled) {
                continue; // experimental rule whose feature flag isn't on for this world
            }
            JsonObject r = new JsonObject();
            r.addProperty("type", rule.valueClass() == Boolean.class ? "bool" : "int");
            r.addProperty("global", global);
            rules.add(e.getKey(), r);
        }
        o.add("gamerules", rules);
        o.addProperty("serverDifficulty", server.getWorldData().getDifficulty().getSerializedName());
        return o;
    }
}
