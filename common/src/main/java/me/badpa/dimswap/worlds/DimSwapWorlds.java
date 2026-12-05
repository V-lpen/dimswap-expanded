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
        NORMAL,
        /** Nothing at all (air); for imported maps and build worlds. */
        VOID;

        @Nullable
        public static Type parse(String s) {
            try { return valueOf(s.toUpperCase(Locale.ROOT)); } catch (IllegalArgumentException e) { return null; }
        }
    }

    /** id -> type for every world DimSwap manages, in creation order. */
    private static final Map<ResourceKey<Level>, Type> worlds = new LinkedHashMap<>();
    /** Managed worlds that are switched off ({@code /dimswap world unload}); they stay unloaded across restarts. */
    private static final java.util.Set<ResourceKey<Level>> unloaded = new java.util.HashSet<>();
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
        unloaded.clear();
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
                if (o.has("loaded") && !o.get("loaded").getAsBoolean()) {
                    worlds.put(key, type);
                    unloaded.add(key);
                    continue;
                }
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
        if (server.getLevel(key) != null || worlds.containsKey(key)) return "A dimension called " + key.location() + " already exists.";
        createLevel(server, key, type);
        worlds.put(key, type);
        save(server);
        return null;
    }

    public static boolean isLoaded(ResourceKey<Level> key) {
        return worlds.containsKey(key) && !unloaded.contains(key);
    }

    /**
     * Unload and permanently delete a DimSwap-created world. Players inside are sent
     * to the overworld spawn first. Returns an error message, or null on success.
     */
    @Nullable
    public static String delete(MinecraftServer server, String name) {
        ResourceKey<Level> key = keyFor(name);
        if (!worlds.containsKey(key)) return "No DimSwap-created world called " + key.location() + ".";
        closeLevel(server, key, "This world was deleted");
        worlds.remove(key);
        unloaded.remove(key);
        save(server);
        me.badpa.dimswap.data.WorldPoints.clearSpawn(key);
        deleteRecursive(dimDir(server, name));
        return null;
    }

    /** Save and unload a created world; it stays unloaded (also after restarts) until {@link #load}. */
    @Nullable
    public static String unload(MinecraftServer server, String name) {
        ResourceKey<Level> key = keyFor(name);
        if (!worlds.containsKey(key)) return "No DimSwap-created world called " + key.location() + ".";
        if (unloaded.contains(key)) return key.location() + " is already unloaded.";
        closeLevel(server, key, "This world was unloaded");
        unloaded.add(key);
        save(server);
        return null;
    }

    /** Load a world that was unloaded with {@link #unload}. */
    @Nullable
    public static String load(MinecraftServer server, String name) {
        ResourceKey<Level> key = keyFor(name);
        if (!worlds.containsKey(key)) return "No DimSwap-created world called " + key.location() + ".";
        if (!unloaded.contains(key)) return key.location() + " is already loaded.";
        createLevel(server, key, worlds.get(key));
        unloaded.remove(key);
        save(server);
        return null;
    }

    /**
     * Register an existing world folder (a downloaded map, a backup) as a new world: its overworld
     * region, entity and POI files are copied into {@code dimensions/dimswap/<name>} and the world is
     * loaded with {@code type} as the generator for chunks the map doesn't have. If the folder has a
     * {@code level.dat}, its spawn becomes this world's spawn.
     */
    @Nullable
    public static String importFolder(MinecraftServer server, String name, Type type, Path source) {
        if (!isValidName(name)) return "World names may only use a-z, 0-9 and _ (max 32).";
        ResourceKey<Level> key = keyFor(name);
        if (server.getLevel(key) != null || worlds.containsKey(key)) return "A dimension called " + key.location() + " already exists.";
        if (!Files.isDirectory(source)) return "Folder not found: " + source.toAbsolutePath();
        if (!Files.isDirectory(source.resolve("region"))) {
            return "No region/ folder in " + source.toAbsolutePath() + " — point at the world folder (the one with level.dat and region/).";
        }
        Path dst = dimDir(server, name);
        if (Files.exists(dst)) return "Target folder already exists: " + dst + " (delete it first).";
        try {
            for (String sub : List.of("region", "entities", "poi")) {
                Path from = source.resolve(sub);
                if (Files.isDirectory(from)) copyRecursive(from, dst.resolve(sub));
            }
        } catch (IOException e) {
            DimSwap.LOGGER.error("DimSwap: import of {} failed", source, e);
            deleteRecursive(dst);
            return "Copying failed: " + e.getMessage();
        }
        createLevel(server, key, type);
        worlds.put(key, type);
        save(server);
        readImportedSpawn(source.resolve("level.dat"), key);
        return null;
    }

    private static void readImportedSpawn(Path levelDat, ResourceKey<Level> key) {
        if (!Files.isRegularFile(levelDat)) return;
        try {
            net.minecraft.nbt.CompoundTag root = net.minecraft.nbt.NbtIo.readCompressed(levelDat, net.minecraft.nbt.NbtAccounter.unlimitedHeap());
            net.minecraft.nbt.CompoundTag data = root.getCompound("Data");
            if (data.contains("SpawnX")) {
                me.badpa.dimswap.data.WorldPoints.setSpawn(new me.badpa.dimswap.data.WorldPoints.Point(key,
                        data.getInt("SpawnX") + 0.5, data.getInt("SpawnY"), data.getInt("SpawnZ") + 0.5,
                        data.getFloat("SpawnAngle"), 0f));
            }
        } catch (Exception e) {
            DimSwap.LOGGER.warn("DimSwap: could not read the spawn from {}", levelDat, e);
        }
    }

    /** Move players out, save and remove a level from the server (no-op if not loaded). */
    private static void closeLevel(MinecraftServer server, ResourceKey<Level> key, String why) {
        ServerLevel level = server.getLevel(key);
        if (level == null) return;
        for (ServerPlayer p : new ArrayList<>(level.players())) {
            me.badpa.dimswap.events.Teleports.evacuate(p, server);
            p.sendSystemMessage(Component.literal("[DimSwap] " + why + " — moved you to the overworld."));
        }
        // Block changes queue work for this level (e.g. POI updates after a portal or bed was placed).
        // Run it now: once the level's storage is closed such a task would wait on it forever.
        for (int i = 0; i < 100_000 && ((MinecraftServerAccessor) server).dimswap$pollTask(); i++) { }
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

    private static Path dimDir(MinecraftServer server, String name) {
        return server.getWorldPath(LevelResource.ROOT).resolve("dimensions").resolve(NAMESPACE).resolve(name);
    }

    private static void deleteRecursive(Path dir) {
        try {
            if (Files.exists(dir)) {
                try (var walk = Files.walk(dir)) {
                    for (Path p : (Iterable<Path>) walk.sorted(Comparator.reverseOrder())::iterator) Files.delete(p);
                }
            }
        } catch (IOException e) {
            DimSwap.LOGGER.warn("DimSwap: could not fully delete {} (files may be locked until restart)", dir, e);
        }
    }

    private static void copyRecursive(Path src, Path dst) throws IOException {
        try (var walk = Files.walk(src)) {
            for (Path s : (Iterable<Path>) walk::iterator) {
                Path d = dst.resolve(src.relativize(s).toString());
                if (Files.isDirectory(s)) Files.createDirectories(d);
                else Files.copy(s, d, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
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
            case VOID -> new FlatLevelSource(FlatLevelGeneratorSettings.getDefault(
                    reg.lookupOrThrow(Registries.BIOME),
                    reg.lookupOrThrow(Registries.STRUCTURE_SET),
                    reg.lookupOrThrow(Registries.PLACED_FEATURE)).withBiomeAndLayers(
                    List.of(new net.minecraft.world.level.levelgen.flat.FlatLayerInfo(1, net.minecraft.world.level.block.Blocks.AIR)),
                    java.util.Optional.empty(),
                    reg.lookupOrThrow(Registries.BIOME).getOrThrow(net.minecraft.world.level.biome.Biomes.THE_VOID)));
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
            if (unloaded.contains(key)) o.addProperty("loaded", false);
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
