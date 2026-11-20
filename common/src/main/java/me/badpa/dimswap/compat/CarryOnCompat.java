package me.badpa.dimswap.compat;

import me.badpa.dimswap.DimSwap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Optional <a href="https://github.com/Tschipp/CarryOn">Carry On</a> compatibility.
 *
 * <p>Carry On keeps the block/entity a player is holding in a {@code CarryOnData}
 * object wrapping a {@link CompoundTag}. Dimension travel keeps the same
 * {@code ServerPlayer}, so without this the payload would ride along across a group
 * swap and could be duplicated. DimSwap treats it as group-scoped state.
 *
 * <p>Uses Carry On's loader-neutral {@code CarryOnDataManager} purely through
 * reflection, so no Carry On class is loaded when the mod is absent. All access is
 * additionally gated behind {@link DimSwap#carryOnLoaded}.
 */
public final class CarryOnCompat {
    private CarryOnCompat() {}

    private static final String DATA_CLASS = "tschipp.carryon.common.carry.CarryOnData";
    private static final String MANAGER_CLASS = "tschipp.carryon.common.carry.CarryOnDataManager";

    private static boolean initialized = false;
    private static boolean available = false;
    private static Constructor<?> ctor;   // CarryOnData(CompoundTag)
    private static Method getNbt;         // CompoundTag getNbt()
    private static Method isCarrying;     // boolean isCarrying()
    private static Method getCarryData;   // static CarryOnData getCarryData(Player)
    private static Method setCarryData;   // static void setCarryData(Player, CarryOnData)

    private static synchronized void init() {
        if (initialized) return;
        initialized = true;
        try {
            Class<?> cls = Class.forName(DATA_CLASS);
            Class<?> mgr = Class.forName(MANAGER_CLASS);
            ctor = cls.getConstructor(CompoundTag.class);
            getNbt = cls.getMethod("getNbt");
            isCarrying = cls.getMethod("isCarrying");
            getCarryData = mgr.getMethod("getCarryData", Player.class);
            setCarryData = mgr.getMethod("setCarryData", Player.class, cls);
            available = true;
        } catch (Throwable t) {
            available = false;
            DimSwap.LOGGER.error("DimSwap: Carry On compat init failed (continuing without)", t);
        }
    }

    /** The player's carried payload as NBT, or {@code null} if nothing is carried. */
    @Nullable
    public static Tag save(ServerPlayer player) {
        init();
        if (!available) return null;
        try {
            Object data = getCarryData.invoke(null, player);
            if (data == null) return null;
            if (!(boolean) isCarrying.invoke(data)) return null;
            return ((CompoundTag) getNbt.invoke(data)).copy();
        } catch (Throwable t) {
            DimSwap.LOGGER.error("DimSwap: Carry On save failed (continuing without)", t);
            return null;
        }
    }

    /** Restore a previously-saved carried payload onto the player. */
    public static void load(ServerPlayer player, Tag tag) {
        init();
        if (!available || !(tag instanceof CompoundTag compound)) return;
        try {
            setCarryData.invoke(null, player, ctor.newInstance(compound.copy()));
        } catch (Throwable t) {
            DimSwap.LOGGER.error("DimSwap: Carry On load failed", t);
        }
    }

    /** Clear whatever the player is carrying (sets an empty, not-carrying state). */
    public static void clear(ServerPlayer player) {
        init();
        if (!available) return;
        try {
            setCarryData.invoke(null, player, ctor.newInstance(new CompoundTag()));
        } catch (Throwable t) {
            DimSwap.LOGGER.error("DimSwap: Carry On wipe failed", t);
        }
    }
}
