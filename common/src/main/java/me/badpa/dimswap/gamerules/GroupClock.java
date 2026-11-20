package me.badpa.dimswap.gamerules;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.mixin.ServerClockManagerAccessor;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.clock.PackedClockStates;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.saveddata.WeatherData;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;

/**
 * Per-group world clocks and weather, so {@code minecraft:advance_time} /
 * {@code minecraft:advance_weather} can be overridden per group.
 *
 * <p>In 26.x all clocks live in one server-wide {@link ServerClockManager} and
 * weather in one server-wide {@link WeatherData}. When a group (other than the
 * overworld's own group) overrides one of these rules, its levels get their own
 * clock manager / weather data from here instead, seeded from the server's current
 * state the first time. All levels in the group share them. They are saved in
 * {@code data/dimswap/group_clock.dat}. Removing the override drops the group's
 * state, so turning it back on starts from the server's clock again.
 *
 * <p>Only one group's rules can be "current" while a clock manager ticks or builds
 * its sync packet, so that is passed through {@link #CURRENT_RULES}.
 */
public final class GroupClock extends SavedData {
    public static final String TIME_RULE = "minecraft:advance_time";
    public static final String WEATHER_RULE = "minecraft:advance_weather";

    private record Stored(Optional<PackedClockStates> clocks, Optional<WeatherData> weather) {
        static final Codec<Stored> CODEC = RecordCodecBuilder.create(i -> i.group(
                PackedClockStates.CODEC.optionalFieldOf("clocks").forGetter(Stored::clocks),
                WeatherData.CODEC.optionalFieldOf("weather").forGetter(Stored::weather)
        ).apply(i, Stored::new));
    }

    private static final Codec<GroupClock> CODEC = Codec.unboundedMap(Codec.STRING, Stored.CODEC)
            .xmap(GroupClock::new, GroupClock::snapshot);

    public static final SavedDataType<GroupClock> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("dimswap", "group_clock"), GroupClock::new, CODEC, null);

    /** Rules the clock code should read instead of the global rules (null: use the global ones). */
    public static final ThreadLocal<GameRules> CURRENT_RULES = new ThreadLocal<>();

    @Nullable private static MinecraftServer server;
    @Nullable private static GroupClock loaded;
    private static int lastGeneration = -1;

    private final Map<String, PackedClockStates> pendingClocks = new HashMap<>();
    private final Map<String, ServerClockManager> clocks = new HashMap<>();
    private final Map<String, WeatherData> weathers = new HashMap<>();
    private final Map<String, Integer> lastWeatherTick = new HashMap<>();

    private GroupClock() {}

    private GroupClock(Map<String, Stored> stored) {
        stored.forEach((g, s) -> {
            s.clocks().ifPresent(c -> pendingClocks.put(g, c));
            s.weather().ifPresent(w -> weathers.put(g, w));
        });
    }

    private Map<String, Stored> snapshot() {
        Map<String, Stored> out = new HashMap<>();
        for (String g : allGroups()) {
            ServerClockManager m = clocks.get(g);
            Optional<PackedClockStates> c = m != null ? Optional.of(m.packState()) : Optional.ofNullable(pendingClocks.get(g));
            out.put(g, new Stored(c, Optional.ofNullable(weathers.get(g))));
        }
        return out;
    }

    private java.util.Set<String> allGroups() {
        java.util.Set<String> s = new java.util.HashSet<>(clocks.keySet());
        s.addAll(pendingClocks.keySet());
        s.addAll(weathers.keySet());
        return s;
    }

    // ── lifecycle ────────────────────────────────────────────────────────────

    public static void setServer(@Nullable MinecraftServer s) {
        server = s;
        loaded = null;
        lastGeneration = -1;
    }

    @Nullable
    private static GroupClock data() {
        if (loaded == null && server != null) loaded = server.getDataStorage().computeIfAbsent(TYPE);
        return loaded;
    }

    // ── which levels are independent ────────────────────────────────────────

    public static boolean independentGroup(String group, String rule) {
        if (!Config.groupGameRulesEnabled()) return false;
        if (group.equals(Config.groupForDim(Level.OVERWORLD))) return false;
        // Every other group keeps its own clock / weather, so time and weather commands stay inside the group.
        return true;
    }

    /** Levels sharing a clock (or weather) get the same key: the group name, or "" for the server's own. */
    public static String shareKey(ResourceKey<Level> dim, String rule) {
        String g = Config.groupForDim(dim);
        return independentGroup(g, rule) ? g : "";
    }

    /** The group's own clock manager for {@code dim}, or null if it uses the server's. */
    @Nullable
    public static ServerClockManager clocks(ResourceKey<Level> dim) {
        GroupClock d = data();
        if (d == null) return null;
        String g = Config.groupForDim(dim);
        if (!independentGroup(g, TIME_RULE)) {
            if (d.clocks.remove(g) != null | d.pendingClocks.remove(g) != null) d.setDirty();
            return null;
        }
        ServerClockManager m = d.clocks.get(g);
        if (m == null) {
            PackedClockStates packed = d.pendingClocks.remove(g);
            if (packed == null) packed = server.clockManager().packState();
            m = ServerClockManagerAccessor.dimswap$create(packed);
            ((GroupClockOwner) m).dimswap$setGroup(g);
            m.init(server);
            d.clocks.put(g, m);
            d.setDirty();
        }
        return m;
    }

    /** The group's own weather for {@code dim}, or null if it uses the server's. */
    @Nullable
    public static WeatherData weather(ResourceKey<Level> dim) {
        GroupClock d = data();
        if (d == null) return null;
        String g = Config.groupForDim(dim);
        if (!independentGroup(g, WEATHER_RULE)) {
            if (d.weathers.remove(g) != null) d.setDirty();
            return null;
        }
        WeatherData w = d.weathers.get(g);
        if (w == null) {
            WeatherData s = server.getWeatherData();
            w = new WeatherData(s.getClearWeatherTime(), s.getRainTime(), s.getThunderTime(), s.isRaining(), s.isThundering());
            d.weathers.put(g, w);
            d.setDirty();
        }
        return w;
    }

    /** Several levels can share one group's weather; true only for the first of them each tick. */
    public static boolean firstWeatherTick(ResourceKey<Level> dim) {
        GroupClock d = data();
        if (d == null) return true;
        Integer prev = d.lastWeatherTick.put(Config.groupForDim(dim), server.getTickCount());
        return prev == null || prev != server.getTickCount();
    }

    /** The rules of {@code group} (taken from one of its loaded levels). */
    public static GameRules rulesOf(String group) {
        for (ServerLevel l : server.getAllLevels()) {
            if (Config.groupForDim(l.dimension()).equals(group)) return l.getGameRules();
        }
        return server.getGameRules();
    }

    // ── ticking and syncing ─────────────────────────────────────────────────

    /** Advance every independent group's clocks; resync clients when the config changed. */
    public static void tick() {
        GroupClock d = data();
        if (d == null) return;
        for (Iterator<Map.Entry<String, ServerClockManager>> it = d.clocks.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, ServerClockManager> e = it.next();
            if (!independentGroup(e.getKey(), TIME_RULE)) { it.remove(); continue; }
            e.getValue().tick();
        }
        if (!d.clocks.isEmpty() || !d.weathers.isEmpty()) d.setDirty();
        if (Config.generation() != lastGeneration) {
            lastGeneration = Config.generation();
            resyncAll();
        }
    }

    /** Send every player the clock state of the level they are in. */
    public static void resyncAll() {
        if (server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            p.connection.send(p.level().clockManager().createFullSyncPacket());
        }
    }

    /** Send {@code packet} only to players whose level shares {@code key} for {@code rule}. */
    public static void sendTo(String key, String rule, Packet<?> packet) {
        if (server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (key.equals(shareKey(p.level().dimension(), rule))) p.connection.send(packet);
        }
    }
}
