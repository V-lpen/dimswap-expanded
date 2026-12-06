package me.badpa.dimswap.gamerules;

import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.mixin.GameRulesValueAccessor;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A view of the server's global {@link GameRules} with one DimSwap group's overrides
 * layered on top. Returned from {@code Level#getGameRules()} for server levels in a
 * group that has overrides (see {@code LevelMixin}), so every rule check made
 * through the level (mob spawning, keepInventory, fire tick, random tick speed…)
 * sees the group's value.
 *
 * <p>Rules without an override are read live from the global rules, so
 * {@code /gamerule} keeps working for them. Saving, copying and assigning all go
 * to the global rules, so overrides are never written into level.dat; they live
 * only in {@code config/dimswap.json}.
 */
public final class GroupGameRules extends GameRules {

    /**
     * Rules that stay server-wide: they are read from the global rules or the overworld only,
     * or they are admin / anti-cheat settings that make no sense per group. They are refused
     * instead of silently ignored.
     */
    public static final Set<String> UNSUPPORTED = Set.of(
            "sendCommandFeedback", "commandBlockOutput", "logAdminCommands",
            "maxCommandChainLength", "maxCommandForkCount", "commandModificationBlockLimit",
            "disableElytraMovementCheck", "disablePlayerMovementCheck",
            "spawnChunkRadius", "spawnRadius");

    private static final Map<String, GroupGameRules> CACHE = new ConcurrentHashMap<>();
    private static int cachedGeneration = -1;
    private static final Set<String> WARNED = Collections.synchronizedSet(new HashSet<>());

    private final GameRules parent;
    private final Map<Key<?>, Value<?>> overrides;

    private GroupGameRules(GameRules parent, Map<Key<?>, Value<?>> overrides) {
        super();
        this.parent = parent;
        this.overrides = overrides;
    }

    /** The rules a server level in {@code group} should see, or {@code parent} when nothing applies. */
    public static GameRules forGroup(String group, GameRules parent) {
        if (!Config.groupGameRulesEnabled()) return parent;
        if (Config.gameRuleOverrides(group).isEmpty()) return parent;
        int gen = Config.generation();
        if (gen != cachedGeneration) {
            CACHE.clear();
            cachedGeneration = gen;
        }
        GroupGameRules cached = CACHE.get(group);
        if (cached == null || cached.parent != parent) {
            cached = new GroupGameRules(parent, build(group, parent));
            CACHE.put(group, cached);
        }
        return cached;
    }

    private static Map<Key<?>, Value<?>> build(String group, GameRules parent) {
        Map<String, String> raw = Config.gameRuleOverrides(group);
        Map<Key<?>, Value<?>> out = new HashMap<>();
        for (Map.Entry<String, Key<?>> e : allKeys().entrySet()) {
            String v = raw.get(e.getKey());
            if (v == null) continue;
            if (UNSUPPORTED.contains(e.getKey())) {
                warnOnce(group + "/" + e.getKey(), "DimSwap: gamerule '{}' can't be set per group (it is global) — ignored for group '{}'",
                        e.getKey(), group);
                continue;
            }
            Value<?> parsed = parse(parent, e.getValue(), v);
            if (parsed == null) {
                warnOnce(group + "/" + e.getKey(), "DimSwap: invalid value '{}' for gamerule '{}' in group '{}' — ignored", v, e.getKey(), group);
            } else {
                out.put(e.getValue(), parsed);
            }
        }
        for (String id : raw.keySet()) {
            if (!allKeys().containsKey(id)) {
                warnOnce(group + "/" + id, "DimSwap: unknown gamerule '{}' in group '{}' — ignored", id, group);
            }
        }
        return out;
    }

    /**
     * Parse {@code raw} into a fresh, detached value of {@code key}'s type, or null if
     * it isn't valid. Booleans and integers are checked strictly (vanilla's own
     * deserializers silently turn junk into false / 0).
     */
    @Nullable
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Value<?> parse(GameRules reference, Key<?> key, String raw) {
        try {
            Value<?> template = reference.getRule((Key) key);
            if (template instanceof BooleanValue && !raw.equals("true") && !raw.equals("false")) return null;
            if (template instanceof IntegerValue) Integer.parseInt(raw);
            Value<?> fresh = ((GameRulesValueAccessor) template).dimswap$getType().createRule();
            ((GameRulesValueAccessor) fresh).dimswap$deserialize(raw);
            return fresh;
        } catch (Exception e) {
            return null;
        }
    }

    private static volatile Map<String, Key<?>> keys;

    /** Every registered gamerule (vanilla + mods) by id, sorted. */
    public static Map<String, Key<?>> allKeys() {
        if (keys == null) {
            Map<String, Key<?>> m = new TreeMap<>();
            GameRules.visitGameRuleTypes(new GameRuleTypeVisitor() {
                @Override
                public <T extends Value<T>> void visit(Key<T> key, Type<T> type) {
                    m.put(key.getId(), key);
                }
            });
            keys = m;
        }
        return keys;
    }

    private static void warnOnce(String id, String msg, Object... args) {
        if (WARNED.add(id)) DimSwap.LOGGER.warn(msg, args);
    }

    /**
     * Rules the client only learns at login/respawn. A same-session move between groups
     * doesn't resend them, so push the current level's values explicitly.
     */
    public static void syncClientRules(ServerPlayer player) {
        GameRules rules = player.level().getGameRules();
        player.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.IMMEDIATE_RESPAWN,
                rules.getBoolean(GameRules.RULE_DO_IMMEDIATE_RESPAWN) ? 1f : 0f));
        player.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.LIMITED_CRAFTING,
                rules.getBoolean(GameRules.RULE_LIMITED_CRAFTING) ? 1f : 0f));
        player.connection.send(new ClientboundEntityEventPacket(player,
                rules.getBoolean(GameRules.RULE_REDUCEDDEBUGINFO) ? (byte) 22 : (byte) 23));
    }

    // ── /gamerule ────────────────────────────────────────────────────────────

    /**
     * {@code /gamerule <rule> <value>}: sets the rule for the group of the level the command
     * runs in (the player's level) instead of globally. The override is saved in
     * {@code config/dimswap.json}. Returns null when vanilla should handle it (per-group
     * gamerules off, or a rule that can only be global).
     */
    @Nullable
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T extends Value<T>> Integer commandSet(CommandContext<CommandSourceStack> ctx, Key<T> key) {
        String id = key.getId();
        if (!Config.groupGameRulesEnabled() || UNSUPPORTED.contains(id)) return null;
        CommandSourceStack src = ctx.getSource();
        String group = Config.groupForDim(src.getLevel().dimension());

        T current = src.getLevel().getGameRules().getRule(key);
        // A detached copy: the real rules (global and other groups) are never touched.
        Value fresh = ((GameRulesValueAccessor) current).dimswap$getType().createRule();
        fresh.setFrom(current, null);
        fresh.setFromArgument((CommandContext) ctx, "value");
        String value = fresh.serialize();

        try {
            Config.setGroupGameRule(group, id, value);
        } catch (java.io.IOException e) {
            src.sendFailure(Component.literal("Failed to write config/dimswap.json: " + e.getMessage()));
            return 0;
        }
        // Vanilla's change callbacks broadcast to everyone; put each player back on their own group's values.
        for (ServerPlayer p : src.getServer().getPlayerList().getPlayers()) syncClientRules(p);

        src.sendSuccess(() -> Component.translatable("commands.gamerule.set", id, value)
                .append(Component.literal(" (group '" + group + "')")), true);
        return fresh.getCommandResult();
    }

    /** {@code /gamerule <rule>}: reads the value in effect for the level the command runs in. */
    @Nullable
    public static <T extends Value<T>> Integer commandQuery(CommandSourceStack src, Key<T> key) {
        String id = key.getId();
        if (!Config.groupGameRulesEnabled() || UNSUPPORTED.contains(id)) return null;
        String group = Config.groupForDim(src.getLevel().dimension());
        T value = src.getLevel().getGameRules().getRule(key);
        src.sendSuccess(() -> Component.translatable("commands.gamerule.query", id, value.toString())
                .append(Component.literal(" (group '" + group + "')")), false);
        return value.getCommandResult();
    }

    // ── GameRules overrides ──────────────────────────────────────────────────

    @SuppressWarnings("unchecked")
    @Override
    public <T extends Value<T>> @NotNull T getRule(Key<T> key) {
        Value<?> v = overrides.get(key);
        return v != null ? (T) v : parent.getRule(key);
    }

    @Override
    public @NotNull CompoundTag createTag() {
        return parent.createTag();
    }

    @Override
    public @NotNull GameRules copy() {
        return parent.copy();
    }

    @Override
    public void assignFrom(GameRules rules, @Nullable MinecraftServer server) {
        parent.assignFrom(rules, server);
    }
}
