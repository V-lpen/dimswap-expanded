package me.badpa.dimswap.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import me.badpa.dimswap.DimSwap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Per-dimension spawn points ({@code /dimswap setspawn}) and named anchors
 * ({@code /dimswap anchor}), stored with the world in {@code dimswap_points.json}.
 */
public final class WorldPoints {
    private WorldPoints() {}

    public record Point(ResourceKey<Level> dim, double x, double y, double z, float yaw, float pitch) {
        public static Point of(ServerPlayer p) {
            return new Point(p.level().dimension(), p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot());
        }

        public Vec3 pos() { return new Vec3(x, y, z); }

        JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("dim", dim.location().toString());
            o.addProperty("x", x);
            o.addProperty("y", y);
            o.addProperty("z", z);
            o.addProperty("yaw", yaw);
            o.addProperty("pitch", pitch);
            return o;
        }

        @Nullable
        static Point fromJson(JsonObject o) {
            ResourceLocation rl = o.has("dim") ? ResourceLocation.tryParse(o.get("dim").getAsString()) : null;
            if (rl == null) return null;
            return new Point(ResourceKey.create(Registries.DIMENSION, rl), o.get("x").getAsDouble(), o.get("y").getAsDouble(),
                    o.get("z").getAsDouble(), o.has("yaw") ? o.get("yaw").getAsFloat() : 0f,
                    o.has("pitch") ? o.get("pitch").getAsFloat() : 0f);
        }
    }

    public record Anchor(String name, Point point, boolean isPublic) {}

    private static final Pattern ANCHOR_NAME = Pattern.compile("[a-z0-9_\\-]{1,32}");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final Map<ResourceKey<Level>, Point> spawns = new TreeMap<>((a, b) -> a.location().compareTo(b.location()));
    private static final Map<String, Anchor> anchors = new TreeMap<>();
    @Nullable private static Path file;

    public static boolean validAnchorName(String name) {
        return name != null && ANCHOR_NAME.matcher(name).matches();
    }

    // ── load / save ──────────────────────────────────────────────────────────

    public static synchronized void load(MinecraftServer server) {
        spawns.clear();
        anchors.clear();
        file = server.getWorldPath(LevelResource.ROOT).resolve("dimswap_points.json");
        if (!Files.exists(file)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            if (root.has("spawns")) {
                for (var e : root.getAsJsonObject("spawns").entrySet()) {
                    Point p = Point.fromJson(e.getValue().getAsJsonObject());
                    if (p != null) spawns.put(p.dim(), p);
                }
            }
            if (root.has("anchors")) {
                for (var e : root.getAsJsonObject("anchors").entrySet()) {
                    JsonObject o = e.getValue().getAsJsonObject();
                    Point p = Point.fromJson(o);
                    if (p != null) anchors.put(e.getKey(), new Anchor(e.getKey(), p, o.has("public") && o.get("public").getAsBoolean()));
                }
            }
        } catch (Exception e) {
            DimSwap.LOGGER.error("DimSwap: could not read {}", file, e);
        }
    }

    private static void save() {
        if (file == null) return;
        JsonObject root = new JsonObject();
        JsonObject s = new JsonObject();
        spawns.forEach((k, p) -> s.add(k.location().toString(), p.toJson()));
        JsonObject a = new JsonObject();
        anchors.forEach((n, an) -> {
            JsonObject o = an.point().toJson();
            o.addProperty("public", an.isPublic());
            a.add(n, o);
        });
        root.add("spawns", s);
        root.add("anchors", a);
        try {
            Files.writeString(file, GSON.toJson(root));
        } catch (IOException e) {
            DimSwap.LOGGER.error("DimSwap: could not write {}", file, e);
        }
    }

    // ── spawns ───────────────────────────────────────────────────────────────

    @Nullable public static synchronized Point spawn(ResourceKey<Level> dim) { return spawns.get(dim); }

    public static synchronized void setSpawn(Point p) { spawns.put(p.dim(), p); save(); }

    public static synchronized boolean clearSpawn(ResourceKey<Level> dim) {
        boolean had = spawns.remove(dim) != null;
        if (had) save();
        return had;
    }

    /**
     * Where a player arriving "at the spawn" of {@code level} lands: its {@code setspawn} point,
     * else the world spawn, lifted to the surface for non-overworld dimensions (their shared
     * spawn is the overworld's, which may be inside terrain or over a void).
     */
    public static Point effectiveSpawn(ServerLevel level) {
        Point p = spawn(level.dimension());
        if (p != null) return p;
        BlockPos sp = level.getSharedSpawnPos();
        double y = sp.getY();
        if (!level.dimension().equals(Level.OVERWORLD)) {
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, sp.getX(), sp.getZ());
            if (top > level.getMinBuildHeight()) y = top;
        }
        return new Point(level.dimension(), sp.getX() + 0.5, y, sp.getZ() + 0.5, level.getSharedSpawnAngle(), 0f);
    }

    // ── anchors ──────────────────────────────────────────────────────────────

    @Nullable public static synchronized Anchor anchor(String name) { return anchors.get(name.toLowerCase(Locale.ROOT)); }

    public static synchronized Map<String, Anchor> anchors() { return Collections.unmodifiableMap(new TreeMap<>(anchors)); }

    public static synchronized void setAnchor(String name, Point p, boolean isPublic) {
        anchors.put(name, new Anchor(name, p, isPublic));
        save();
    }

    public static synchronized boolean setAnchorPublic(String name, boolean isPublic) {
        Anchor a = anchors.get(name);
        if (a == null) return false;
        anchors.put(name, new Anchor(name, a.point(), isPublic));
        save();
        return true;
    }

    public static synchronized boolean removeAnchor(String name) {
        boolean had = anchors.remove(name) != null;
        if (had) save();
        return had;
    }
}
