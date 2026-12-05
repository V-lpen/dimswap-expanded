package me.badpa.dimswap.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import me.badpa.dimswap.DimSwap;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Settings added in 1.5 (the Multiverse-style features), parsed from the same
 * {@code dimswap.json}. Kept apart from {@link Config} so that file stays readable; a parse
 * builds a fresh instance that only replaces the live one once the whole config parsed.
 *
 * <pre>
 * "groupPvp":      { "creative": false }
 * "groupAccess":   { "event": { "permission": true, "permissionLevel": 2, "maxPlayers": 10,
 *                               "whitelist": ["Steve"], "denyMessage": "Closed!" } }
 * "displayNames":  { "creative": "&amp;bCreative" }
 * "chatPrefix":    true
 * "requireConfirm": true
 * "axiomUseInCreative": false     (Axiom: non-op players in creative mode get full Axiom, like WorldEdit's use-in-creative)
 * "spawnCommand":  false
 * "signs":         true
 * "groupPortals":  { "creative": { "nether": "...", "end": "...", "overworld": "...", "netherScale": 8 } }
 * </pre>
 */
public final class GroupExtras {

    /** Who may enter a group. */
    public record Access(boolean permission, int permissionLevel, int maxPlayers, Set<String> whitelist,
                         @Nullable String denyMessage) {
        public boolean restricted() {
            return permission || maxPlayers > 0 || !whitelist.isEmpty();
        }
    }

    final Map<String, Boolean> pvp = new HashMap<>();
    final Map<String, Access> access = new HashMap<>();
    final Map<String, String> displayNames = new HashMap<>();
    final Map<String, ResourceKey<Level>> portalHome = new HashMap<>();
    final Map<String, Double> netherScale = new HashMap<>();
    boolean chatPrefix = true;
    boolean requireConfirm = true;
    boolean axiomUseInCreative = false;
    boolean spawnCommand = false;
    boolean signs = true;

    private static volatile GroupExtras current = new GroupExtras();

    private GroupExtras() {}

    static void set(GroupExtras e) { current = e; }

    static GroupExtras parse(JsonObject root) {
        GroupExtras e = new GroupExtras();
        if (root.has("groupPvp") && root.get("groupPvp").isJsonObject()) {
            for (var en : root.getAsJsonObject("groupPvp").entrySet()) {
                if (en.getValue().isJsonPrimitive()) e.pvp.put(en.getKey(), en.getValue().getAsBoolean());
            }
        }
        if (root.has("groupAccess") && root.get("groupAccess").isJsonObject()) {
            for (var en : root.getAsJsonObject("groupAccess").entrySet()) {
                if (!en.getValue().isJsonObject()) continue;
                JsonObject a = en.getValue().getAsJsonObject();
                Set<String> wl = new HashSet<>();
                if (a.has("whitelist") && a.get("whitelist").isJsonArray()) {
                    for (JsonElement n : a.getAsJsonArray("whitelist")) {
                        if (n.isJsonPrimitive() && !n.getAsString().isBlank()) wl.add(n.getAsString().toLowerCase(Locale.ROOT));
                    }
                }
                e.access.put(en.getKey(), new Access(
                        a.has("permission") && a.get("permission").getAsBoolean(),
                        a.has("permissionLevel") ? a.get("permissionLevel").getAsInt() : 2,
                        a.has("maxPlayers") ? a.get("maxPlayers").getAsInt() : 0,
                        Set.copyOf(wl),
                        a.has("denyMessage") ? a.get("denyMessage").getAsString() : null));
            }
        }
        if (root.has("displayNames") && root.get("displayNames").isJsonObject()) {
            for (var en : root.getAsJsonObject("displayNames").entrySet()) {
                if (en.getValue().isJsonPrimitive()) e.displayNames.put(en.getKey(), en.getValue().getAsString());
            }
        }
        if (root.has("groupPortals") && root.get("groupPortals").isJsonObject()) {
            for (var en : root.getAsJsonObject("groupPortals").entrySet()) {
                if (!en.getValue().isJsonObject()) continue;
                JsonObject o = en.getValue().getAsJsonObject();
                String home = o.has("overworld") ? o.get("overworld").getAsString() : null;
                if (home != null) {
                    ResourceLocation rl = ResourceLocation.tryParse(home);
                    if (rl != null) e.portalHome.put(en.getKey(), ResourceKey.create(Registries.DIMENSION, rl));
                }
                if (o.has("netherScale")) {
                    double s = o.get("netherScale").getAsDouble();
                    if (s > 0) e.netherScale.put(en.getKey(), s);
                    else DimSwap.LOGGER.warn("DimSwap: netherScale for group '{}' must be > 0", en.getKey());
                }
            }
        }
        if (root.has("chatPrefix")) e.chatPrefix = root.get("chatPrefix").getAsBoolean();
        if (root.has("requireConfirm")) e.requireConfirm = root.get("requireConfirm").getAsBoolean();
        if (root.has("axiomUseInCreative")) e.axiomUseInCreative = root.get("axiomUseInCreative").getAsBoolean();
        if (root.has("spawnCommand")) e.spawnCommand = root.get("spawnCommand").getAsBoolean();
        if (root.has("signs")) e.signs = root.get("signs").getAsBoolean();
        return e;
    }

    // ── accessors ────────────────────────────────────────────────────────────

    /** Per-group PvP, or null to use the server setting. */
    @Nullable public static Boolean pvp(String group) { return current.pvp.get(group); }

    @Nullable public static Access access(String group) { return current.access.get(group); }

    /** Raw display name (may contain &amp; colour codes), or null. */
    @Nullable public static String displayName(String group) { return current.displayNames.get(group); }

    public static boolean chatPrefix() { return current.chatPrefix; }
    public static boolean requireConfirm() { return current.requireConfirm; }

    public static boolean axiomUseInCreative() { return current.axiomUseInCreative; }
    public static boolean spawnCommand() { return current.spawnCommand; }
    public static boolean signs() { return current.signs; }

    /**
     * The group's "overworld": where its nether/end copies lead back to and its fallback spawn.
     * {@code groupPortals.<group>.overworld} if set, else the group's first dimension that isn't
     * its mapped nether or end.
     */
    @Nullable
    public static ResourceKey<Level> home(String group) {
        ResourceKey<Level> explicit = current.portalHome.get(group);
        if (explicit != null) return explicit;
        ResourceKey<Level> nether = Config.portalDest(group, Config.PortalKind.NETHER);
        ResourceKey<Level> end = Config.portalDest(group, Config.PortalKind.END);
        var dims = Config.groups().get(group);
        if (dims != null) {
            for (ResourceKey<Level> d : dims) {
                if (!d.equals(nether) && !d.equals(end) && !d.equals(Level.NETHER) && !d.equals(Level.END)) return d;
            }
        }
        return Config.firstDimOf(group);
    }

    /** Blocks travelled in the group's overworld per block in its nether copy (vanilla: 8). */
    public static double netherScale(String group) {
        return current.netherScale.getOrDefault(group, 8.0);
    }
}
