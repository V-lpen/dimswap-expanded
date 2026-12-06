package me.badpa.dimswap.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.data.OfflinePlayerData;
import me.badpa.dimswap.data.PlayerState;
import me.badpa.dimswap.data.ReturnContext;
import me.badpa.dimswap.data.SpawnPointStore;
import me.badpa.dimswap.data.StateStore;
import me.badpa.dimswap.perm.Perms;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.TickTask;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import me.badpa.dimswap.mixin.PersistentEntitySectionManagerAccessor;
import me.badpa.dimswap.mixin.ServerLevelAccessor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class DimSwapCommands {

    public static void register(CommandDispatcher<CommandSourceStack> d) {

        d.register(Commands.literal("dimswap")
                .requires(src -> true) // each subcommand checks its own node
                .then(Commands.literal("go")
                        .requires(src -> Perms.check(src, "dimswap.command.go", 2))
                        .then(Commands.argument("dim", DimensionArgument.dimension())
                                .executes(DimSwapCommands::executeGo)
                                .then(Commands.argument("gamemode", StringArgumentType.word())
                                        .executes(DimSwapCommands::executeGoWithGamemode))))
                .then(Commands.literal("reload")
                        .requires(src -> Perms.check(src, "dimswap.command.reload", 2))
                        .executes(DimSwapCommands::executeReload))
                .then(Commands.literal("status")
                        .requires(src -> Perms.check(src, "dimswap.command.status", 2))
                        .executes(DimSwapCommands::executeStatusSelf)
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(DimSwapCommands::executeStatusOther)))
                .then(Commands.literal("reset")
                        .requires(src -> Perms.check(src, "dimswap.command.reset", 2))
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("group", StringArgumentType.word())
                                        .executes(c -> Confirm.require(c, "wipe the saved '"
                                                + StringArgumentType.getString(c, "group") + "' state of the selected players",
                                                unchecked(DimSwapCommands::executeReset))))))
                .then(Commands.literal("clone")
                        .requires(src -> Perms.check(src, "dimswap.command.clone", 4))
                        .then(Commands.argument("source", DimensionArgument.dimension())
                                .then(Commands.argument("target", DimensionArgument.dimension())
                                        .executes(c -> Confirm.require(c, "overwrite the world files of "
                                                + c.getArgument("target", net.minecraft.resources.Identifier.class)
                                                + " and restart the server", unchecked(DimSwapCommands::executeClone))))))
                .then(Commands.literal("import")
                        .requires(src -> Perms.check(src, "dimswap.command.import", 4))
                        .then(Commands.argument("dim", DimensionArgument.dimension())
                                .executes(c -> Confirm.require(c, "wipe every player's saved state for the group of "
                                        + c.getArgument("dim", net.minecraft.resources.Identifier.class)
                                        + " and restart the server", unchecked(DimSwapCommands::executeImport)))))
                .then(Commands.literal("confirm").executes(Confirm::confirm))
                .then(Commands.literal("cancel").executes(Confirm::cancel)));

        aliasNodes.clear();
        registerAliases(d);
    }

    /** Alias commands DimSwap added to the dispatcher (only ones that didn't merge into another command). */
    private static final java.util.Map<String, com.mojang.brigadier.tree.CommandNode<CommandSourceStack>> aliasNodes = new java.util.HashMap<>();

    private static void registerAliases(CommandDispatcher<CommandSourceStack> d) {
        for (Config.Alias alias : Config.aliases()) {
            boolean existed = d.getRoot().getChild(alias.name()) != null;
            var node = d.register(Commands.literal(alias.name())
                    .requires(src -> Perms.check(src, "dimswap.alias." + alias.name(), alias.permissionLevel()))
                    .executes(ctx -> runAlias(ctx, alias)));
            if (!existed) aliasNodes.put(alias.name(), node);
        }
    }

    /**
     * Swap the alias commands for the ones in the current config, without a restart. The caller
     * resends the command tree to players. Aliases that share a name with another command are left
     * merged until a restart.
     */
    public static void refreshAliases(CommandDispatcher<CommandSourceStack> d) {
        var root = d.getRoot();
        for (var e : aliasNodes.entrySet()) {
            if (root.getChild(e.getKey()) == e.getValue()) removeChild(root, e.getKey());
        }
        aliasNodes.clear();
        registerAliases(d);
    }

    @SuppressWarnings("unchecked")
    private static void removeChild(com.mojang.brigadier.tree.CommandNode<CommandSourceStack> parent, String name) {
        try {
            for (String field : new String[] {"children", "literals", "arguments"}) {
                java.lang.reflect.Field f = com.mojang.brigadier.tree.CommandNode.class.getDeclaredField(field);
                f.setAccessible(true);
                ((java.util.Map<String, ?>) f.get(parent)).remove(name);
            }
        } catch (ReflectiveOperationException e) {
            me.badpa.dimswap.DimSwap.LOGGER.warn("DimSwap: could not remove alias command /{} (it stays until a restart)", name, e);
        }
    }

    interface Cmd { int run(CommandContext<CommandSourceStack> c) throws CommandSyntaxException; }

    /** Adapt a command that may throw to a plain function (errors go to the sender). */
    static java.util.function.ToIntFunction<CommandContext<CommandSourceStack>> unchecked(Cmd cmd) {
        return c -> {
            try {
                return cmd.run(c);
            } catch (CommandSyntaxException e) {
                c.getSource().sendFailure(Component.literal(e.getMessage()));
                return 0;
            }
        };
    }

    private static int runAlias(CommandContext<CommandSourceStack> ctx, Config.Alias alias) {
        if ("clone".equals(alias.type())) {
            return runCloneAlias(ctx, alias);
        }
        if (alias.anchor() != null) {
            ServerPlayer p = ctx.getSource().getPlayer();
            if (p == null) return 0;
            var a = me.badpa.dimswap.data.WorldPoints.anchor(alias.anchor());
            if (a == null) {
                ctx.getSource().sendFailure(Component.literal("Anchor '" + alias.anchor() + "' does not exist."));
                return 0;
            }
            if (!me.badpa.dimswap.events.Teleports.to(p, ctx.getSource().getServer(), a.point())) return 0;
            if (alias.gamemode() != null) {
                GameType gm = GameType.byName(alias.gamemode(), null);
                if (gm != null) p.setGameMode(gm);
            }
            return 1;
        }
        return runGoAlias(ctx, alias);
    }

    private static int executeGo(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        ServerLevel target = DimensionArgument.getDimension(ctx, "dim");
        return teleport(p, target, null);
    }

    private static int executeGoWithGamemode(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        ServerLevel target = DimensionArgument.getDimension(ctx, "dim");
        String gm = StringArgumentType.getString(ctx, "gamemode");
        return teleport(p, target, gm);
    }

    private static int executeReload(CommandContext<CommandSourceStack> ctx) {
        Config.load();
        DimSwap.afterConfigChange(ctx.getSource().getServer());
        ctx.getSource().sendSuccess(() -> Component.literal(
                "DimSwap config reloaded. (Restart the server to pick up new aliases.)"), true);
        return 1;
    }

    private static int executeStatusSelf(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        return reportStatus(ctx, p);
    }

    private static int executeStatusOther(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = EntityArgument.getPlayer(ctx, "player");
        return reportStatus(ctx, p);
    }

    private static int reportStatus(CommandContext<CommandSourceStack> ctx, ServerPlayer p) {
        ResourceKey<Level> dim = p.level().dimension();
        String currentGroup = Config.groupForDim(dim);
        StringBuilder sb = new StringBuilder();
        sb.append("DimSwap status for ").append(p.getName().getString()).append(":\n");
        sb.append("  Current dim: ").append(dim.identifier()).append(" (group: ").append(currentGroup).append(")\n");
        sb.append("  Saved snapshots:");
        boolean any = false;
        for (String g : Config.groups().keySet()) {
            if (StateStore.has(p, g)) {
                sb.append(" ").append(g);
                any = true;
            }
        }
        if (!any) sb.append(" (none)");
        ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
        return 1;
    }

    private static int executeReset(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Collection<ServerPlayer> players = EntityArgument.getPlayers(ctx, "player");
        String group = StringArgumentType.getString(ctx, "group");
        if (!Config.groups().containsKey(group)) {
            ctx.getSource().sendFailure(Component.literal("Unknown group '" + group + "'."));
            return 0;
        }
        for (ServerPlayer p : players) {
            StateStore.clear(p, group);
        }
        int n = players.size();
        ctx.getSource().sendSuccess(() -> Component.literal(
                "Cleared DimSwap snapshot '" + group + "' for " + n + " player(s)."), true);
        return n;
    }

    private static int runGoAlias(CommandContext<CommandSourceStack> ctx, Config.Alias alias) {
        try {
            ServerPlayer p = ctx.getSource().getPlayerOrException();
            MinecraftServer server = ctx.getSource().getServer();
            String currentGroup = Config.groupForDim(p.level().dimension());
            String aliasGroup = alias.group() != null ? alias.group() : Config.groupForDim(alias.dimension());
            if (alias.group() != null && aliasGroup.equals(currentGroup)) {
                ctx.getSource().sendFailure(Component.literal("You're already in " + aliasGroup + "."));
                return 0;
            }

            // Automatic Contextual Return: if the player has a recorded ReturnContext
            // and this alias targets the very group that context points back to, ignore
            // the alias's fixed dimension and send them to the exact recorded spot
            // instead. The DimensionChangeHandler then consumes the context and restores
            // state. Requires an actual exit from the current group.
            ReturnContext rc = ReturnContext.read(p);
            if (rc != null && rc.sourceGroup.equals(aliasGroup) && !aliasGroup.equals(currentGroup)) {
                ServerLevel dest = server.getLevel(rc.sourceDimension);
                if (dest != null) {
                    return teleportTo(p, dest,
                            new Vec3(rc.x, rc.y, rc.z), rc.yaw, rc.pitch, alias.gamemode());
                }
                // Recorded source dim no longer exists - fall through to the alias's
                // configured dimension as a safe fallback (spec §26).
                DimSwap.LOGGER.warn("DimSwap: ReturnContext dim {} for {} is unavailable - using alias default",
                        rc.sourceDimension.identifier(), p.getName().getString());
            }

            if (alias.group() != null) return goToGroup(p, server, aliasGroup, alias.gamemode());

            ServerLevel target = server.getLevel(alias.dimension());
            if (target == null) {
                ctx.getSource().sendFailure(Component.literal(
                        "Dimension does not exist: " + alias.dimension().identifier()));
                return 0;
            }
            return teleport(p, target, alias.gamemode());
        } catch (CommandSyntaxException e) {
            ctx.getSource().sendFailure(Component.literal(e.getMessage()));
            return 0;
        }
    }

    /**
     * Group alias: go back to where the player last was in {@code group} (dimension and
     * position from that group's snapshot), else their group spawn, else the world spawn
     * of the group's first dimension.
     */
    private static int goToGroup(ServerPlayer p, MinecraftServer server, String group, String gamemode) {
        PlayerState saved = StateStore.load(p, group);
        SpawnPointStore.Spawn pos = saved == null ? null : saved.savedPosition();
        if (pos != null && group.equals(Config.groupForDim(pos.dimension()))) {
            ServerLevel lvl = server.getLevel(pos.dimension());
            if (lvl != null) {
                return teleportTo(p, lvl, new Vec3(pos.x(), pos.y(), pos.z()), pos.yaw(), pos.pitch(), gamemode);
            }
        }
        TeleportTransition spawn = me.badpa.dimswap.events.RespawnHandler.resolveGroupSpawn(server, p, group);
        if (spawn == null) {
            p.sendSystemMessage(Component.literal("Group '" + group + "' has no loaded dimension."));
            return 0;
        }
        return teleportTo(p, spawn.newLevel(), spawn.position(), spawn.yRot(), spawn.xRot(), gamemode);
    }

    private static int runCloneAlias(CommandContext<CommandSourceStack> ctx, Config.Alias alias) {
        ServerLevel source = ctx.getSource().getServer().getLevel(alias.dimension());
        if (source == null) {
            ctx.getSource().sendFailure(Component.literal(
                    "Clone source dimension does not exist: " + alias.dimension().identifier()));
            return 0;
        }
        ServerLevel target = resolveAutoTarget(ctx);
        if (target == null) return 0;
        return performClone(ctx, source, target);
    }

    /**
     * Clone {@code source}'s chunks into an explicit {@code target} dimension. Only
     * permitted across DimSwap groups - cloning between two dimensions of the same
     * group is rejected. Requires op-level 4; the server restarts afterwards so the
     * cloned chunks take effect.
     */
    private static int executeClone(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerLevel source = DimensionArgument.getDimension(ctx, "source");
        ServerLevel target = DimensionArgument.getDimension(ctx, "target");
        return performClone(ctx, source, target);
    }

    /** Resolve the legacy auto-target: first non-default group's first dimension. */
    @org.jetbrains.annotations.Nullable
    private static ServerLevel resolveAutoTarget(CommandContext<CommandSourceStack> ctx) {
        MinecraftServer server = ctx.getSource().getServer();
        ResourceKey<Level> targetKey = null;
        for (var entry : Config.groups().entrySet()) {
            if (!"default".equals(entry.getKey()) && !entry.getValue().isEmpty()) {
                targetKey = entry.getValue().get(0);
                break;
            }
        }
        if (targetKey == null) {
            ctx.getSource().sendFailure(Component.literal(
                    "DimSwap: no non-default group is configured. Edit config/dimswap.json."));
            return null;
        }
        ServerLevel target = server.getLevel(targetKey);
        if (target == null) {
            ctx.getSource().sendFailure(Component.literal(
                    "Target dimension not loaded: " + targetKey.identifier()));
        }
        return target;
    }

    private static int performClone(CommandContext<CommandSourceStack> ctx, ServerLevel source, ServerLevel target) {
        MinecraftServer server = ctx.getSource().getServer();

        // Respect the configured blacklists before doing anything destructive.
        if (Config.isCopyFromBlacklisted(source.dimension())) {
            ctx.getSource().sendFailure(Component.literal(
                    "Dimension " + source.dimension().identifier() +
                    " is blacklisted as a clone source (copyFromBlacklist)."));
            return 0;
        }
        if (Config.isCopyToBlacklisted(target.dimension())) {
            ctx.getSource().sendFailure(Component.literal(
                    "Dimension " + target.dimension().identifier() +
                    " is blacklisted as a clone target (copyToBlacklist)."));
            return 0;
        }

        // Clone is only meaningful across groups - refuse a same-group clone (this
        // also covers source == target, since a dimension is always in its own group).
        String sourceGroup = Config.groupForDim(source.dimension());
        String targetGroup = Config.groupForDim(target.dimension());
        if (sourceGroup.equals(targetGroup)) {
            ctx.getSource().sendFailure(Component.literal(
                    "Dimensions are located in the same group ('" + sourceGroup +
                    "'), cannot proceed. Cloning is only allowed across DimSwap groups."));
            return 0;
        }

        final ResourceKey<Level> targetKeyFinal = target.dimension();
        ctx.getSource().sendSuccess(() -> Component.literal(
                "Cloning " + source.dimension().identifier() + " -> " + targetKeyFinal.identifier() +
                "... players in target dim will be teleported out."), true);

        // Move any players out of target dim before overwriting
        for (ServerPlayer p : new ArrayList<>(target.players())) {
            var spawn = source.getRespawnData().pos();
            me.badpa.dimswap.events.Teleports.forcedChange(p, new TeleportTransition(
                    source,
                    new Vec3(spawn.getX() + 0.5, spawn.getY() + 0.1, spawn.getZ() + 0.5),
                    Vec3.ZERO, p.getYRot(), p.getXRot(),
                    TeleportTransition.DO_NOTHING));
            p.sendSystemMessage(Component.literal(
                    "[DimSwap] Moved out - creative dim is being re-cloned."));
        }

        // Flush all worlds to disk, then synchronously drain the entity IOWorker so
        // the entities/*.mca files on disk reflect current in-memory NBT before copy.
        for (ServerLevel level : server.getAllLevels()) {
            try {
                level.save(null, true, false);
            } catch (Throwable t) {
                DimSwap.LOGGER.warn("save flush failed for {}", level.dimension().identifier(), t);
            }
            flushEntityStorage(level);
        }

        // Lock saves while we copy
        for (ServerLevel level : server.getAllLevels()) level.noSave = true;
        try {
            Path sourceDir = dimensionPath(server, source);
            Path targetDir = dimensionPath(server, target);
            DimSwap.LOGGER.info("DimSwap clone: {} -> {}", sourceDir, targetDir);

            for (String folder : List.of("region", "entities", "poi")) {
                Path src = sourceDir.resolve(folder);
                Path dst = targetDir.resolve(folder);
                if (Files.exists(src)) {
                    deleteRecursive(dst);
                    Files.createDirectories(dst);
                    copyRecursive(src, dst);
                    DimSwap.LOGGER.info("  copied {}", folder);
                }
            }
        } catch (IOException e) {
            DimSwap.LOGGER.error("DimSwap clone failed", e);
            ctx.getSource().sendFailure(Component.literal("Clone failed: " + e.getMessage()));
            return 0;
        } finally {
            for (ServerLevel level : server.getAllLevels()) level.noSave = false;
        }

        // Mirror every player's source-group state into the target group so the freshly
        // cloned dimension retains their inventory/XP/etc when they enter it.
        mirrorPlayerData(server, sourceGroup, targetGroup);

        requestRestart(server, ctx, "Clone complete");
        return 1;
    }

    /**
     * Copy each player's source-group state into the target group. Online players are
     * captured live (or from their saved source snapshot if elsewhere) and flushed to
     * disk; offline players have their {@code .dat} rewritten directly. Position is
     * dropped so players land at their arrival coordinates in the clone.
     */
    private static void mirrorPlayerData(MinecraftServer server, String sourceGroup, String targetGroup) {
        int online = 0;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            CompoundTag src = null;
            if (Config.groupForDim(p.level().dimension()).equals(sourceGroup)) {
                src = PlayerState.capture(p, sourceGroup).toNbt();
            } else {
                PlayerState saved = StateStore.load(p, sourceGroup);
                if (saved != null) src = saved.toNbt();
            }
            if (src != null) {
                CompoundTag copy = src.copy();
                copy.remove("Pos");
                StateStore.save(p, targetGroup, PlayerState.fromNbt(copy));
                online++;
            }
        }
        server.getPlayerList().saveAll();

        int offline = OfflinePlayerData.forEachOffline(server, root -> {
            CompoundTag ds = OfflinePlayerData.dimswapRoot(root);
            CompoundTag src;
            if ((ds.get(sourceGroup) instanceof CompoundTag)) {
                src = ds.getCompoundOrEmpty(sourceGroup).copy();
            } else {
                src = PlayerState.synthesizeFromVanilla(root);
            }
            if (src.isEmpty()) return false;
            src.remove("Pos");
            ds.put(targetGroup, src);
            return true;
        });

        DimSwap.LOGGER.info("DimSwap mirror: {} online + {} offline players mirrored '{}' -> '{}'",
                online, offline, sourceGroup, targetGroup);
    }

    /**
     * Import a manually-added custom map: wipe every player's saved state for the
     * imported dimension's group (snapshot, per-group spawn, and any ReturnContext
     * pointing at it) so everyone enters the new map clean, then restart to apply.
     */
    private static int executeImport(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerLevel dim = DimensionArgument.getDimension(ctx, "dim");
        MinecraftServer server = ctx.getSource().getServer();
        final String group = Config.groupForDim(dim.dimension());

        ctx.getSource().sendSuccess(() -> Component.literal(
                "Importing " + dim.dimension().identifier() + " - clearing group '" + group +
                "' state for all players..."), true);

        int online = 0;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            boolean changed = false;
            if (StateStore.has(p, group)) { StateStore.clear(p, group); changed = true; }
            if (SpawnPointStore.get(p, group) != null) { SpawnPointStore.clear(p, group); changed = true; }
            ReturnContext rc = ReturnContext.read(p);
            if (rc != null && rc.sourceGroup.equals(group)) { ReturnContext.clear(p); changed = true; }
            if (changed) online++;
        }
        server.getPlayerList().saveAll();

        int offline = OfflinePlayerData.forEachOffline(server, root ->
                clearGroupStateNbt(OfflinePlayerData.dimswapRoot(root), group));

        DimSwap.LOGGER.info("DimSwap import: cleared group '{}' for {} online + {} offline players",
                group, online, offline);

        requestRestart(server, ctx, "Import complete");
        return 1;
    }

    /** Clear a group's snapshot, spawn point, and matching ReturnContext in an offline DimSwap tag. */
    private static boolean clearGroupStateNbt(CompoundTag ds, String group) {
        boolean changed = false;
        if ((ds.get(group) instanceof CompoundTag)) { ds.remove(group); changed = true; }
        if ((ds.get("SpawnPoints") instanceof CompoundTag)) {
            CompoundTag sp = ds.getCompoundOrEmpty("SpawnPoints");
            if (sp.contains(group)) { sp.remove(group); changed = true; }
        }
        if ((ds.get("ReturnContext") instanceof CompoundTag)) {
            CompoundTag rc = ds.getCompoundOrEmpty("ReturnContext");
            if (group.equals(rc.getStringOr("SourceGroup", ""))) { ds.remove("ReturnContext"); changed = true; }
        }
        return changed;
    }

    /** Write the restart marker file, warn players, and halt the server after 5 seconds. */
    private static void requestRestart(MinecraftServer server, CommandContext<CommandSourceStack> ctx, String what) {
        Path flag = Path.of(".restart-requested");
        try {
            Files.deleteIfExists(flag);
            Files.createFile(flag);
            DimSwap.LOGGER.info("DimSwap: restart flag written to {}", flag.toAbsolutePath());
        } catch (IOException e) {
            DimSwap.LOGGER.warn("DimSwap: could not write restart flag - server will stop but not auto-restart", e);
        }

        final MinecraftServer srv = server;
        srv.getPlayerList().broadcastSystemMessage(
                Component.literal("[DimSwap] " + what + ". Server restarting in 5 seconds...")
                        .withStyle(ChatFormatting.YELLOW), false);
        ctx.getSource().sendSuccess(() -> Component.literal(
                what + ". Server restarting in 5s."), true);

        srv.schedule(new TickTask(srv.getTickCount() + 100, () -> {
            srv.getPlayerList().broadcastSystemMessage(
                    Component.literal("[DimSwap] Restarting now - see you in ~30 seconds.")
                            .withStyle(ChatFormatting.GOLD), false);
            srv.halt(false);
        }));
    }

    private static Path dimensionPath(MinecraftServer server, ServerLevel level) {
        ResourceKey<Level> key = level.dimension();
        Path worldDir = server.getWorldPath(LevelResource.ROOT);
        if (Level.OVERWORLD.equals(key)) return worldDir;
        if (Level.NETHER.equals(key))    return worldDir.resolve("DIM-1");
        if (Level.END.equals(key))       return worldDir.resolve("DIM1");
        return worldDir
                .resolve("dimensions")
                .resolve(key.identifier().getNamespace())
                .resolve(key.identifier().getPath());
    }

    /**
     * Forces the entity IOWorker to drain pending async writes to disk before we
     * copy the entities/ folder. level.save(flush=true) enqueues the writes but
     * returns before they are committed; without this, the copied .mca files may
     * still contain stale entity NBT (missing CustomName, enchantments, etc.).
     */
    private static void flushEntityStorage(ServerLevel level) {
        try {
            // Accessor mixins replace the NeoForge build's name-based reflection, which
            // breaks under Fabric's intermediary names in production.
            var entityManager = ((ServerLevelAccessor) level).dimswap$getEntityManager();
            entityManager.autoSave();
            // flush(true) blocks until the entity IOWorker has written everything.
            ((PersistentEntitySectionManagerAccessor) entityManager).dimswap$getPermanentStorage().flush(true);
        } catch (Throwable e) {
            DimSwap.LOGGER.warn("DimSwap: entity storage flush failed for {} - entity NBT in copy may be stale: {}",
                    level.dimension().identifier(), e.getMessage());
        }
    }

    private static void deleteRecursive(Path path) throws IOException {
        if (!Files.exists(path)) return;
        try (var stream = Files.walk(path)) {
            stream.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.delete(p); } catch (IOException ignored) {}
            });
        }
    }

    private static void copyRecursive(Path src, Path dst) throws IOException {
        try (var stream = Files.walk(src)) {
            for (Path s : (Iterable<Path>) stream::iterator) {
                Path d = dst.resolve(src.relativize(s));
                if (Files.isDirectory(s)) {
                    Files.createDirectories(d);
                } else {
                    Files.copy(s, d, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    /**
     * Teleport the player to {@code target}. If the dimension differs from their
     * current one, this fires a dimension-change event
     * which our DimensionChangeHandler intercepts to swap state.
     */
    private static int teleport(ServerPlayer p, ServerLevel target, String gamemode) {
        ServerLevel current = p.level();
        if (current.dimension().equals(target.dimension())) {
            p.sendSystemMessage(Component.literal("Already in " + target.dimension().identifier()));
            return 0;
        }

        // Use the player's CURRENT coordinates - if a saved position exists for
        // the target group, PlayerState.apply() will move them to it afterwards.
        // Otherwise they land at the same x/y/z in the target dim (useful for
        // overworld-clone style setups).
        Vec3 pos = new Vec3(p.getX(), p.getY(), p.getZ());
        return teleportTo(p, target, pos, p.getYRot(), p.getXRot(), gamemode);
    }

    /**
     * Redirect a cross-group nether/end portal to the same-group dimension configured
     * as that group's nether/end (see {@code groupPortals}). Because the destination is
     * in the player's current group, no state swap happens - they just move worlds.
     * Keeps the player's current coordinates; the destination is expected to be a copy
     * laid out to match. Called next-tick by {@code DimensionChangeHandler}.
     */
    public static void portalRedirect(ServerPlayer p, ResourceKey<Level> destKey) {
        MinecraftServer server = p.level().getServer();
        if (server == null) return;
        ServerLevel dest = server.getLevel(destKey);
        if (dest == null) {
            DimSwap.LOGGER.warn("DimSwap: portal destination {} is not loaded - portal blocked",
                    destKey.identifier());
            return;
        }
        teleportTo(p, dest, new Vec3(p.getX(), p.getY(), p.getZ()), p.getYRot(), p.getXRot(), null);
    }

    /**
     * Teleport {@code p} to an explicit position in {@code target}. Used both for
     * plain alias jumps (current coords) and for Contextual Return (recorded
     * coords). The dimension change fires the events DimensionChangeHandler uses
     * to swap group state and consume any ReturnContext.
     */
    private static int teleportTo(ServerPlayer p, ServerLevel target, Vec3 pos,
                                  float yaw, float pitch, String gamemode) {
        if (p.level().dimension().equals(target.dimension())) {
            p.sendSystemMessage(Component.literal("Already in " + target.dimension().identifier()));
            return 0;
        }

        me.badpa.dimswap.events.Teleports.managedChange(p, new TeleportTransition(
                target, pos, Vec3.ZERO, yaw, pitch,
                TeleportTransition.DO_NOTHING));
        if (p.level() != target) return 0; // refused (group access)

        if (gamemode != null && !gamemode.isBlank()) {
            GameType gm = GameType.byName(gamemode, null);
            if (gm != null) {
                p.setGameMode(gm);
            } else {
                p.sendSystemMessage(Component.literal("Unknown gamemode: " + gamemode));
            }
        }

        DimSwap.LOGGER.debug("DimSwap: teleported {} -> {}",
                p.getName().getString(), target.dimension().identifier());
        return 1;
    }
}
