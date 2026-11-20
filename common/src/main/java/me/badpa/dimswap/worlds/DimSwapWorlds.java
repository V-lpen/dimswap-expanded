package me.badpa.dimswap.worlds;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.mixin.MinecraftServerAccessor;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.border.BorderChangeListener;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.WorldData;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Worlds created at runtime with {@code /dimswap world create}, no datapack needed.
 *
 * <p>Each world is a normal {@link ServerLevel} under the {@code dimswap:} namespace,
 * saved in {@code dimensions/dimswap/<name>} like any datapack dimension. The list of
 * worlds lives in {@code <world>/dimswap_worlds.json} and is re-created on every start
 * right after the vanilla levels (see {@code MinecraftServerMixin}), so players who
 * logged out inside one load back into it. Time and weather follow the overworld,
 * like every other non-overworld dimension.
 */
public final class DimSwapWorlds {
    private DimSwapWorlds() {}

    public static final String NAMESPACE = "dimswap";
    private static final Pattern NAME = Pattern.compile("[a-z0-9_]{1,32}");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public enum Type {
        /** Vanilla's default superflat (bedrock, 2 dirt, grass; plains). */
        FLAT,
        /** Same generator and seed as the overworld: an untouched copy of its terrain. */
        NORMAL;

        @Nullable
        public static Type parse(String s) {
            try { return valueOf(s.toUpperCase(Locale.ROOT)); } catch (IllegalArgumentException e) { return null; }
        }
    }

    /** id -> type for every world DimSwap manages, in creation order. */
    private static final Map<ResourceKey<Level>, Type> worlds = new LinkedHashMap<>();
    /** Border listeners we added to the overworld, so a deleted world can be detached. */
    private static final Map<ResourceKey<Level>, BorderChangeListener> borderListeners = new HashMap<>();

    public static boolean isValidName(String name) {
        return NAME.matcher(name).matches();
    }

    public static ResourceKey<Level> keyFor(String name) {
        return ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(NAMESPACE, name));
    }

    public static Map<ResourceKey<Level>, Type> worlds() {
        return java.util.Collections.unmodifiableMap(worlds);
    }

    public static boolean isManaged(ResourceKey<Level> key) {
        return worlds.containsKey(key);
    }

    // ── Startup ──────────────────────────────────────────────────────────────

    public static void loadAll(MinecraftServer server) {
        worlds.clear();
        borderListeners.clear();
        Path file = listFile(server);
        if (!Files.exists(file)) return;
        try {
            JsonArray arr = JsonParser.parseString(Files.readString(file)).getAsJsonArray();
            for (JsonElement el : arr) {
                JsonObject o = el.getAsJsonObject();
                ResourceLocation id = ResourceLocation.tryParse(o.get("id").getAsString());
                Type type = Type.parse(o.has("type") ? o.get("type").getAsString() : "flat");
                if (id == null || type == null) {
                    DimSwap.LOGGER.warn("DimSwap: skipping malformed world entry {}", o);
                    continue;
                }
                ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
                if (server.getLevel(key) != null) {
                    DimSwap.LOGGER.warn("DimSwap: world {} already exists (datapack?) — not re-creating it", id);
                    continue;
                }
                createLevel(server, key, type);
                worlds.put(key, type);
            }
            DimSwap.LOGGER.info("DimSwap: loaded {} created world(s)", worlds.size());
        } catch (Exception e) {
            DimSwap.LOGGER.error("DimSwap: failed to read {}", file, e);
        }
    }

    // ── Create / delete ──────────────────────────────────────────────────────

    /** Create and register a new world. Returns an error message, or null on success. */
    @Nullable
    public static String create(MinecraftServer server, String name, Type type) {
        if (!isValidName(name)) return "World names may only use a-z, 0-9 and _ (max 32).";
        ResourceKey<Level> key = keyFor(name);
        if (server.getLevel(key) != null) return "A dimension called " + key.location() + " already exists.";
        createLevel(server, key, type);
        worlds.put(key, type);
        save(server);
        return null;
    }

    /**
     * Unload and permanently delete a DimSwap-created world. Players inside are sent
     * to the overworld spawn first. Returns an error message, or null on success.
     */
    @Nullable
    public static String delete(MinecraftServer server, String name) {
        ResourceKey<Level> key = keyFor(name);
        if (!worlds.containsKey(key)) return "No DimSwap-created world called " + key.location() + ".";
        ServerLevel level = server.getLevel(key);
        if (level != null) {
            ServerLevel overworld = server.overworld();
            BlockPos sp = overworld.getSharedSpawnPos();
            for (ServerPlayer p : new ArrayList<>(level.players())) {
                p.changeDimension(new DimensionTransition(overworld,
                        new Vec3(sp.getX() + 0.5, sp.getY(), sp.getZ() + 0.5), Vec3.ZERO, p.getYRot(), p.getXRot(),
                        DimensionTransition.DO_NOTHING));
                p.sendSystemMessage(Component.literal("[DimSwap] This world was deleted — moved you to the overworld."));
            }
            me.badpa.dimswap.platform.Platform.get().fireLevelUnload(server, level);
            try {
                level.save(null, true, false);
                level.close();
            } catch (IOException e) {
                DimSwap.LOGGER.warn("DimSwap: error closing {}", key.location(), e);
            }
            ((MinecraftServerAccessor) server).dimswap$getLevels().remove(key);
            me.badpa.dimswap.platform.Platform.get().levelsChanged(server);
            BorderChangeListener l = borderListeners.remove(key);
            if (l != null) server.overworld().getWorldBorder().removeListener(l);
        }
        worlds.remove(key);
        save(server);

        Path dir = server.getWorldPath(LevelResource.ROOT).resolve("dimensions").resolve(NAMESPACE).resolve(name);
        try {
            if (Files.exists(dir)) {
                try (var walk = Files.walk(dir)) {
                    for (Path p : (Iterable<Path>) walk.sorted(Comparator.reverseOrder())::iterator) Files.delete(p);
                }
            }
        } catch (IOException e) {
            DimSwap.LOGGER.warn("DimSwap: could not fully delete {} (files may be locked until restart)", dir, e);
        }
        return null;
    }

    // ── Internals ────────────────────────────────────────────────────────────

    private static void createLevel(MinecraftServer server, ResourceKey<Level> key, Type type) {
        RegistryAccess reg = server.registryAccess();
        Holder<DimensionType> dimType = reg.registryOrThrow(Registries.DIMENSION_TYPE)
                .getHolderOrThrow(BuiltinDimensionTypes.OVERWORLD);
        ChunkGenerator generator = switch (type) {
            case FLAT -> new FlatLevelSource(FlatLevelGeneratorSettings.getDefault(
                    reg.lookupOrThrow(Registries.BIOME),
                    reg.lookupOrThrow(Registries.STRUCTURE_SET),
                    reg.lookupOrThrow(Registries.PLACED_FEATURE)));
            case NORMAL -> server.overworld().getChunkSource().getGenerator();
        };

        WorldData worldData = server.getWorldData();
        MinecraftServerAccessor acc = (MinecraftServerAccessor) server;
        ServerLevel level = new ServerLevel(server, acc.dimswap$getExecutor(), acc.dimswap$getStorageSource(),
                new DerivedLevelData(worldData, worldData.overworldData()), key, new LevelStem(dimType, generator),
                NO_PROGRESS, false, BiomeManager.obfuscateSeed(worldData.worldGenOptions().seed()),
                List.of(), false, null);

        BorderChangeListener border = new BorderChangeListener.DelegateBorderChangeListener(level.getWorldBorder());
        server.overworld().getWorldBorder().addListener(border);
        borderListeners.put(key, border);

        acc.dimswap$getLevels().put(key, level);
        me.badpa.dimswap.platform.Platform.get().levelsChanged(server);
        me.badpa.dimswap.platform.Platform.get().fireLevelLoad(server, level);
        DimSwap.LOGGER.info("DimSwap: created world {} ({})", key.location(), type.name().toLowerCase(Locale.ROOT));
    }

    private static Path listFile(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("dimswap_worlds.json");
    }

    private static void save(MinecraftServer server) {
        JsonArray arr = new JsonArray();
        worlds.forEach((key, type) -> {
            JsonObject o = new JsonObject();
            o.addProperty("id", key.location().toString());
            o.addProperty("type", type.name().toLowerCase(Locale.ROOT));
            arr.add(o);
        });
        try {
            Files.writeString(listFile(server), GSON.toJson(arr));
        } catch (IOException e) {
            DimSwap.LOGGER.error("DimSwap: failed to save created-world list", e);
        }
    }

    private static final ChunkProgressListener NO_PROGRESS = new ChunkProgressListener() {
        @Override public void updateSpawnPos(ChunkPos pos) {}
        @Override public void onStatusChange(ChunkPos pos, @Nullable ChunkStatus status) {}
        @Override public void start() {}
        @Override public void stop() {}
    };
}
