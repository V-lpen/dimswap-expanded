package me.badpa.dimswap.perm;

import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.platform.Platform;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * Optional FTB Ranks support.
 * DimSwap's own nodes ({@code dimswap.command.*} and so on) are read from FTB Ranks when LuckPerms
 * doesn't decide them. The {@code dimswap_group} rank condition of the 1.21.1 build waits for an FTB
 * Ranks release for this Minecraft version (its 26.x API registers conditions per loader).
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

    /** Log what is active; call at mod init. */
    public static void init() {
        if (!loaded()) return;
        DimSwap.LOGGER.info("DimSwap: FTB Ranks detected - dimswap.* nodes read from ranks "
                + "(the {} rank condition needs an FTB Ranks build for this Minecraft version)", CONDITION);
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
        @Nullable
        static Boolean lookup(ServerPlayer p, String node) {
            return dev.ftb.mods.ftbranks.api.FTBRanksAPI.getPermissionValue(p, node).asBoolean().orElse(null);
        }
    }
}
