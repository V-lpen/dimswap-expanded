package me.badpa.dimswap.events;

import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.config.GroupExtras;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Group display names ({@code displayNames} in the config): {@code &}-colour-coded labels shown
 * in chat, the tab list, {@code /dimswap who|world info} and the "entering" message.
 */
public final class DisplayNames {
    private DisplayNames() {}

    private static final Pattern CODES = Pattern.compile("(?i)[&§][0-9a-fk-or]");
    /** Parsed display names by raw string: getDisplayName runs for every chat line. */
    private static final Map<String, MutableComponent> parsed = new ConcurrentHashMap<>();

    /** Parse {@code &a&lText} style codes into a component (a fresh copy, safe to append to). */
    public static MutableComponent parse(String s) {
        if (parsed.size() > 256) parsed.clear();
        return parsed.computeIfAbsent(s, DisplayNames::parseRaw).copy();
    }

    private static MutableComponent parseRaw(String s) {
        MutableComponent out = Component.empty();
        Style style = Style.EMPTY;
        StringBuilder buf = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c == '&' || c == '§') && i + 1 < s.length()) {
                ChatFormatting f = ChatFormatting.getByCode(Character.toLowerCase(s.charAt(i + 1)));
                if (f != null) {
                    if (!buf.isEmpty()) {
                        out.append(Component.literal(buf.toString()).withStyle(style));
                        buf.setLength(0);
                    }
                    style = f == ChatFormatting.RESET ? Style.EMPTY
                            : f.ordinal() <= ChatFormatting.WHITE.ordinal() ? Style.EMPTY.withColor(f) : style.applyFormat(f);
                    i++;
                    continue;
                }
            }
            buf.append(c);
        }
        if (!buf.isEmpty()) out.append(Component.literal(buf.toString()).withStyle(style));
        return out;
    }

    /** Remove colour codes. */
    public static String strip(String s) {
        return CODES.matcher(s).replaceAll("");
    }

    /** The configured display name of a group, or null when it has none. */
    @Nullable
    public static MutableComponent of(String group) {
        String dn = GroupExtras.displayName(group);
        return dn == null || dn.isBlank() ? null : parse(dn);
    }

    /** Display name, else the tab label, else the group name (always non-null). */
    public static MutableComponent label(String group) {
        MutableComponent dn = of(group);
        if (dn != null) return dn;
        String tab = Config.tabLabel(group);
        return Component.literal(tab != null && !tab.isEmpty() ? tab : group);
    }
}
