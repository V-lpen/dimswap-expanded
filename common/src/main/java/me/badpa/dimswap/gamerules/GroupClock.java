package me.badpa.dimswap.gamerules;

import me.badpa.dimswap.config.Config;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.ServerLevelData;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Per-group day time and weather, so {@code doDaylightCycle} / {@code doWeatherCycle}
 * can be overridden per group.
 *
 * <p>Vanilla gives every non-overworld level a {@code DerivedLevelData} that reads
 * and writes the overworld's clock and weather. When a group (other than the
 * overworld's own group) has per-group gamerules enabled, its levels get their own
 * state from here instead (see {@code DerivedLevelDataMixin}). All levels in the
 * group share that one state, so the group stays in sync. The state is seeded from
 * the overworld the first time it is used, and saved in the overworld's data folder
 * ({@code data/dimswap_group_clock.dat}).
 *
 * <p>The overworld's group keeps the real overworld clock and weather,
 * which follow the overworld group's rules.
 */
public final class GroupClock extends SavedData {
    public static final String TIME_RULE = "doDaylightCycle";
    public static final String WEATHER_RULE = "doWeatherCycle";
    private static final String FILE = "dimswap_group_clock";

    @Nullable private static MinecraftServer server;
    @Nullable private static GroupClock loaded;

    public static final class State {
        public boolean timeSeeded, weatherSeeded;
        public long dayTime;
        public int clearWeatherTime, rainTime, thunderTime;
        public boolean raining, thundering;
        /** Server tick the shared state last advanced on; keeps N levels from advancing it N times. */
        transient int lastTimeTick = -1, lastWeatherTick = -1;

        public boolean firstTimeTick(int tick) {
            if (lastTimeTick == tick) return false;
            lastTimeTick = tick;
            return true;
        }

        public boolean firstWeatherTick(int tick) {
            if (lastWeatherTick == tick) return false;
            lastWeatherTick = tick;
            return true;
        }
    }

    private final Map<String, State> states = new HashMap<>();

    public static void setServer(@Nullable MinecraftServer s) {
        server = s;
        loaded = null;
    }

    /** True if {@code dim}'s group runs its own clock / weather (every group except the overworld's, while per-group gamerules are on). */
    public static boolean independent(ResourceKey<Level> dim, String rule) {
        if (!Config.groupGameRulesEnabled()) return false;
        String group = Config.groupForDim(dim);
        if (group.equals(Config.groupForDim(Level.OVERWORLD))) return false;
        // Every other group keeps its own clock / weather, so /time and /weather stay inside the group.
        return true;
    }

    /** The group's own time state, or null if it shares the overworld's clock. */
    @Nullable
    public static State time(@Nullable ResourceKey<Level> dim) {
        return state(dim, TIME_RULE);
    }

    /** The group's own weather state, or null if it shares the overworld's weather. */
    @Nullable
    public static State weather(@Nullable ResourceKey<Level> dim) {
        return state(dim, WEATHER_RULE);
    }

    /**
     * Levels that share a clock (or weather) get the same key: the group name when
     * the group is independent, "" for everyone following the overworld.
     */
    public static String shareKey(ResourceKey<Level> dim, String rule) {
        return independent(dim, rule) ? Config.groupForDim(dim) : "";
    }

    @Nullable
    private static State state(@Nullable ResourceKey<Level> dim, String rule) {
        if (dim == null || server == null) return null;
        GroupClock data = data();
        if (data == null) return null;
        String group = Config.groupForDim(dim);
        boolean time = rule.equals(TIME_RULE);
        if (!independent(dim, rule)) {
            // Forget the old values so turning it back on starts from the overworld's again.
            State s = data.states.get(group);
            if (s != null && (time ? s.timeSeeded : s.weatherSeeded)) {
                if (time) s.timeSeeded = false; else s.weatherSeeded = false;
                data.setDirty();
            }
            return null;
        }
        State s = data.states.computeIfAbsent(group, g -> new State());
        if (time ? !s.timeSeeded : !s.weatherSeeded) {
            ServerLevelData ow = server.getWorldData().overworldData();
            if (time) {
                s.dayTime = ow.getDayTime();
                s.timeSeeded = true;
            } else {
                s.clearWeatherTime = ow.getClearWeatherTime();
                s.rainTime = ow.getRainTime();
                s.thunderTime = ow.getThunderTime();
                s.raining = ow.isRaining();
                s.thundering = ow.isThundering();
                s.weatherSeeded = true;
            }
            data.setDirty();
        }
        return s;
    }

    public static void markDirty() {
        if (loaded != null) loaded.setDirty();
    }

    public static int tick() {
        return server == null ? 0 : server.getTickCount();
    }

    @Nullable
    private static GroupClock data() {
        if (loaded != null) return loaded;
        ServerLevel ow = server.overworld();
        if (ow == null) return null; // still creating levels
        loaded = ow.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(GroupClock::new, GroupClock::load, null), FILE);
        return loaded;
    }

    private static GroupClock load(CompoundTag tag, HolderLookup.Provider lookup) {
        GroupClock c = new GroupClock();
        CompoundTag groups = tag.getCompound("groups");
        for (String g : groups.getAllKeys()) {
            CompoundTag t = groups.getCompound(g);
            State s = new State();
            s.timeSeeded = t.getBoolean("timeSeeded");
            s.weatherSeeded = t.getBoolean("weatherSeeded");
            s.dayTime = t.getLong("dayTime");
            s.clearWeatherTime = t.getInt("clearWeatherTime");
            s.rainTime = t.getInt("rainTime");
            s.thunderTime = t.getInt("thunderTime");
            s.raining = t.getBoolean("raining");
            s.thundering = t.getBoolean("thundering");
            c.states.put(g, s);
        }
        return c;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider lookup) {
        CompoundTag groups = new CompoundTag();
        states.forEach((g, s) -> {
            if (!s.timeSeeded && !s.weatherSeeded) return;
            CompoundTag t = new CompoundTag();
            t.putBoolean("timeSeeded", s.timeSeeded);
            t.putBoolean("weatherSeeded", s.weatherSeeded);
            t.putLong("dayTime", s.dayTime);
            t.putInt("clearWeatherTime", s.clearWeatherTime);
            t.putInt("rainTime", s.rainTime);
            t.putInt("thunderTime", s.thunderTime);
            t.putBoolean("raining", s.raining);
            t.putBoolean("thundering", s.thundering);
            groups.put(g, t);
        });
        tag.put("groups", groups);
        return tag;
    }
}
