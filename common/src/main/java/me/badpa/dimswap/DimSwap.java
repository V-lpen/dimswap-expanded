package me.badpa.dimswap;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.logging.LogUtils;
import me.badpa.dimswap.commands.DimSwapCommands;
import me.badpa.dimswap.commands.ExtraCommands;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.events.DifficultySync;
import me.badpa.dimswap.events.DimensionChangeHandler;
import me.badpa.dimswap.events.OpZoneHandler;
import me.badpa.dimswap.events.RespawnHandler;
import me.badpa.dimswap.gamerules.GroupBorder;
import me.badpa.dimswap.gamerules.GroupClock;
import me.badpa.dimswap.gamerules.GroupGameRules;
import me.badpa.dimswap.platform.Platform;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;

/**
 * Loader-independent core. The Fabric and NeoForge entrypoints call {@link #init} once and
 * then forward their native lifecycle events to the {@code on*} methods below; everything
 * else (dimension swap, respawn, spawn points, tab list, per-group gamerules, time and
 * weather commands) is hooked by shared mixins.
 */
public final class DimSwap {
    public static final String MODID = "dimswap";
    public static final Logger LOGGER = LogUtils.getLogger();

    /** True if Carry On is loaded; checked lazily in CarryOnCompat. */
    public static boolean carryOnLoaded = false;

    private DimSwap() {}

    public static void init(Platform platform) {
        Platform.set(platform);
        Config.load();
        me.badpa.dimswap.perm.FtbRanksCompat.init();

        carryOnLoaded = platform.isModLoaded("carryon");
        LOGGER.info("Carry On detected: {} (carried blocks/entities {} be group-scoped)",
                carryOnLoaded, carryOnLoaded ? "will" : "will NOT");
        LOGGER.info("DimSwap {} loaded ({})", platform.modVersion(), platform.loaderName());
    }

    // ── lifecycle hooks, called by the loader modules ────────────────────────

    public static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        DimSwapCommands.register(dispatcher);
        ExtraCommands.register(dispatcher);
        me.badpa.dimswap.commands.WorldCommands.register(dispatcher);
        me.badpa.dimswap.debug.SelfTest.register(dispatcher);
    }

    public static void onPlayerChangedDimension(ServerPlayer player, ResourceKey<Level> from, ResourceKey<Level> to) {
        DimensionChangeHandler.onChanged(player, from, to);
        OpZoneHandler.onChangedDimension(player);
        syncClientSettings(player);
    }

    public static void onPlayerRespawn(ServerPlayer newPlayer) {
        syncClientSettings(newPlayer);
    }

    public static void onPlayerJoin(ServerPlayer player) {
        me.badpa.dimswap.inv.InvEditor.onLogin(player);
        DimensionChangeHandler.reconcile(player);
        OpZoneHandler.onLogin(player);
        me.badpa.dimswap.events.Teleports.enforceOnLogin(player);
        if (Config.hasGroupDifficulties()) DifficultySync.sync(player);
    }

    public static void onPlayerCopy(ServerPlayer oldPlayer, ServerPlayer newPlayer, boolean wasDeath) {
        RespawnHandler.onClone(oldPlayer, newPlayer, wasDeath);
    }

    public static void onServerStarting(MinecraftServer server) {
        GroupClock.setServer(server);
        me.badpa.dimswap.data.WorldPoints.load(server);
    }

    public static void onServerStarted(MinecraftServer server) {
        GroupBorder.applyPresets(server);
        me.badpa.dimswap.perm.GroupContext.register();
    }

    /** Re-apply everything that depends on the config after it changed (reload, editor save, commands). */
    public static void afterConfigChange(MinecraftServer server) {
        DifficultySync.syncAll(server);
        GroupBorder.applyPresets(server);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            DimensionChangeHandler.reconcile(p);
            if (Config.groupGameRulesEnabled()) GroupGameRules.syncClientRules(p);
            OpZoneHandler.apply(p);
        }
        me.badpa.dimswap.commands.DimSwapCommands.refreshAliases(server.getCommands().getDispatcher());
        server.getPlayerList().getPlayers().forEach(p -> server.getCommands().sendCommands(p));
    }

    public static void onServerStopping(MinecraftServer server) {
        me.badpa.dimswap.editor.EditorSessions.clear();
    }

    public static void onServerTick(MinecraftServer server) {
        GroupClock.tick();
        me.badpa.dimswap.debug.SelfTest.tick(server);
    }

    public static void onServerStopped(MinecraftServer server) {
        GroupClock.setServer(null);
    }

    private static void syncClientSettings(ServerPlayer player) {
        if (Config.groupGameRulesEnabled()) GroupGameRules.syncClientRules(player);
        if (Config.hasGroupDifficulties()) DifficultySync.sync(player);
    }
}
