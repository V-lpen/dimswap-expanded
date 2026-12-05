package me.badpa.dimswap.perm;

import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.platform.Platform;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * Optional FTB Ranks support.
 * <ul>
 *   <li>A rank condition {@code dimswap_group}: the rank is active only while the player is in that
 *       group, e.g. in {@code ranks.snbt}: {@code condition: { type: "dimswap_group", group: "creative" }}.
 *       Any permission the rank sets (DimSwap's or another mod's) then applies in that group only.</li>
 *   <li>DimSwap's own nodes ({@code dimswap.command.*} and so on) are read from FTB Ranks when LuckPerms
 *       doesn't decide them.</li>
 * </ul>
 * FTB Ranks types are only loaded when FTB Ranks is installed.
 */
public final class FtbRanksCompat {
    private FtbRanksCompat() {}

    public static final String CONDITION = "dimswap_group";
    private static Boolean loaded;

    public static boolean loaded() {
        if (loaded == null) loaded = Platform.get().isModLoaded("ftbranks");
        return loaded;
    }

    /** Register the rank condition; call at mod init, before FTB Ranks loads its ranks. */
    public static void init() {
        if (!loaded()) return;
        try {
            Impl.registerCondition();
            DimSwap.LOGGER.info("DimSwap: FTB Ranks detected — rank condition '{}' registered, dimswap.* nodes read from ranks", CONDITION);
        } catch (Throwable t) {
            DimSwap.LOGGER.warn("DimSwap: FTB Ranks is present but its API could not be used", t);
            loaded = false;
        }
    }

    /** True/false if a rank of the player sets {@code node}, else null. */
    @Nullable
    public static Boolean lookup(ServerPlayer p, String node) {
        if (!loaded()) return null;
        try {
            return Impl.lookup(p, node);
        } catch (Throwable t) {
            return null; // ranks not loaded yet
        }
    }

    private static final class Impl {
        static void registerCondition() {
            dev.ftb.mods.ftbranks.api.event.RankEvent.REGISTER_CONDITIONS.register(e ->
                    e.register(CONDITION, (rank, tag) -> new GroupCondition(tag.getString("group"))));
        }

        @Nullable
        static Boolean lookup(ServerPlayer p, String node) {
            return dev.ftb.mods.ftbranks.api.FTBRanksAPI.getPermissionValue(p, node).asBoolean().orElse(null);
        }
    }

    /** Active while the player stands in a dimension of {@code group}. */
    record GroupCondition(String group) implements dev.ftb.mods.ftbranks.api.RankCondition {
        @Override public String getType() { return CONDITION; }

        @Override public boolean isRankActive(ServerPlayer p) {
            return group.equals(Config.groupForDim(p.level().dimension()));
        }

        @Override public void save(dev.ftb.mods.ftblibrary.snbt.SNBTCompoundTag tag) {
            tag.putString("group", group);
        }
    }
}
