package me.badpa.dimswap.gamerules;

import com.mojang.brigadier.context.CommandContext;
import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.config.Config;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRuleMap;
import net.minecraft.world.level.gamerules.GameRuleTypeVisitor;
import net.minecraft.world.level.gamerules.GameRules;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * A view of the server's global {@link GameRules} with one DimSwap group's overrides
 * layered on top. Returned from {@code ServerLevel#getGameRules()} for levels in a group
 * that has overrides (see {@code ServerLevelMixin}).
 *
 * <p>Rules without an override are read live from the global rules. Setting, copying
 * and saving all go to the global rules, so overrides never reach level.dat; they live
 * only in {@code config/dimswap.json}.
 *
 * <p>Rule ids are 26.x registry ids, e.g. {@code minecraft:keep_inventory}; the
 * {@code minecraft:} prefix may be left out.
 */
public final class GroupGameRules extends GameRules {

    /**
     * Rules that stay server-wide: they are read from the global rules or the overworld only,
     * or they are admin / anti-cheat settings that make no sense per group. They are refused
     * instead of silently ignored.
     */
    public static final Set<String> UNSUPPORTED = Set.of(
            "minecraft:send_command_feedback", "minecraft:command_block_output", "minecraft:command_blocks_work",
            "minecraft:log_admin_commands",
            "minecraft:max_command_sequence_length", "minecraft:max_command_forks", "minecraft:max_block_modifications",
            "minecraft:elytra_movement_check", "minecraft:player_movement_check",
            "minecraft:respawn_radius");

    private static final Map<String, GroupGameRules> CACHE = new ConcurrentHashMap<>();
    private static int cachedGeneration = -1;
    private static final Set<String> WARNED = Collections.synchronizedSet(new HashSet<>());

    private final GameRules parent;
    private final Map<GameRule<?>, Object> overrides;

    private GroupGameRules(GameRules parent, Map<GameRule<?>, Object> overrides) {
        super(List.of());
        this.parent = parent;
        this.overrides = overrides;
    }

    /** Normalize a user-typed rule id ("keep_inventory" → "minecraft:keep_inventory"). */
    public static String normalize(String id) {
        return id.contains(":") ? id : "minecraft:" + id;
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
            cached = new GroupGameRules(parent, build(group));
            CACHE.put(group, cached);
        }
        return cached;
    }

    private static Map<GameRule<?>, Object> build(String group) {
        Map<GameRule<?>, Object> out = new HashMap<>();
        Map<String, GameRule<?>> all = allKeys();
        Config.gameRuleOverrides(group).forEach((rawId, value) -> {
            String id = normalize(rawId);
            GameRule<?> rule = all.get(id);
            if (rule == null) {
                warnOnce(group + "/" + id, "DimSwap: unknown gamerule '{}' in group '{}' — ignored", id, group);
            } else if (UNSUPPORTED.contains(id)) {
                warnOnce(group + "/" + id, "DimSwap: gamerule '{}' can't be set per group (it is global) — ignored for group '{}'", id, group);
            } else {
                Object parsed = parse(rule, value);
                if (parsed == null) {
                    warnOnce(group + "/" + id, "DimSwap: invalid value '{}' for gamerule '{}' in group '{}' — ignored", value, id, group);
                } else {
                    out.put(rule, parsed);
                }
            }
        });
        return out;
    }

    /** Parse {@code raw} for {@code rule}, or null if invalid. Booleans must be exactly true/false. */
    @Nullable
    public static Object parse(GameRule<?> rule, String raw) {
        if (rule.valueClass() == Boolean.class && !raw.equals("true") && !raw.equals("false")) return null;
        try {
            return rule.deserialize(raw).result().orElse(null);
        } catch (Exception e) {
            return null;
        }
    }

    private static volatile Map<String, GameRule<?>> keys;

    /** Every registered gamerule (vanilla + mods) by full id, sorted. */
    public static Map<String, GameRule<?>> allKeys() {
        if (keys == null) {
            Map<String, GameRule<?>> m = new TreeMap<>();
            for (GameRule<?> r : BuiltInRegistries.GAME_RULE) m.put(r.getIdentifier().toString(), r);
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
                rules.get(GameRules.IMMEDIATE_RESPAWN) ? 1f : 0f));
        player.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.LIMITED_CRAFTING,
                rules.get(GameRules.LIMITED_CRAFTING) ? 1f : 0f));
        player.connection.send(new ClientboundEntityEventPacket(player,
                rules.get(GameRules.REDUCED_DEBUG_INFO) ? (byte) 22 : (byte) 23));
    }

    // ── /gamerule ────────────────────────────────────────────────────────────

    /**
     * {@code /gamerule <rule> <value>}: sets the rule for the group of the level the command
     * runs in (the player's level) instead of globally. The override is saved in
     * {@code config/dimswap.json}. Returns null when vanilla should handle it (per-group
     * gamerules off, or a rule that can only be global).
     */
    @Nullable
    public static <T> Integer commandSet(CommandContext<CommandSourceStack> ctx, GameRule<T> rule) {
        String id = rule.getIdentifier().toString();
        if (!Config.groupGameRulesEnabled() || UNSUPPORTED.contains(id)) return null;
        CommandSourceStack src = ctx.getSource();
        String group = Config.groupForDim(src.getLevel().dimension());
        T value = ctx.getArgument("value", rule.valueClass());
        String serialized = rule.serialize(value);

        String existing = Config.gameRuleOverrides(group).get(id);
        if (existing == null) existing = Config.gameRuleOverrides(group).get(rule.id());
        if (existing != null && existing.equals(serialized)) {
            src.sendFailure(Component.translatable("commands.gamerule.not_set", rule.id(), serialized));
            return 0;
        }
        try {
            Config.setGroupGameRule(group, id, serialized);
        } catch (java.io.IOException e) {
            src.sendFailure(Component.literal("Failed to write config/dimswap.json: " + e.getMessage()));
            return 0;
        }
        // Login-only rules (immediate respawn, limited crafting, reduced debug) are re-sent to everyone.
        for (ServerPlayer p : src.getServer().getPlayerList().getPlayers()) syncClientRules(p);

        src.sendSuccess(() -> Component.translatable("commands.gamerule.set", rule.id(), serialized)
                .append(Component.literal(" (group '" + group + "')")), true);
        return rule.getCommandResult(value);
    }

    /** {@code /gamerule <rule>}: reads the value in effect for the level the command runs in. */
    @Nullable
    public static <T> Integer commandQuery(CommandSourceStack src, GameRule<T> rule) {
        String id = rule.getIdentifier().toString();
        if (!Config.groupGameRulesEnabled() || UNSUPPORTED.contains(id)) return null;
        String group = Config.groupForDim(src.getLevel().dimension());
        T value = src.getLevel().getGameRules().get(rule);
        src.sendSuccess(() -> Component.translatable("commands.gamerule.query", rule.id(), rule.serialize(value))
                .append(Component.literal(" (group '" + group + "')")), false);
        return rule.getCommandResult(value);
    }

    // ── GameRules overrides ──────────────────────────────────────────────────

    @SuppressWarnings("unchecked")
    @Override
    public <T> T get(GameRule<T> rule) {
        Object v = overrides.get(rule);
        return v != null ? (T) v : parent.get(rule);
    }

    @Override
    public <T> void set(GameRule<T> rule, T value, MinecraftServer server) {
        parent.set(rule, value, server);
    }

    @Override
    public Stream<GameRule<?>> availableRules() {
        return parent.availableRules();
    }

    @Override
    public GameRules copy(FeatureFlagSet flags) {
        return parent.copy(flags);
    }

    @Override
    public void setAll(GameRules other, MinecraftServer server) {
        parent.setAll(other, server);
    }

    @Override
    public void setAll(GameRuleMap other, MinecraftServer server) {
        parent.setAll(other, server);
    }

    @Override
    public void visitGameRuleTypes(GameRuleTypeVisitor visitor) {
        parent.visitGameRuleTypes(visitor);
    }
}
