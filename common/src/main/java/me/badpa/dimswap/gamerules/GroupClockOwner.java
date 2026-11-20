package me.badpa.dimswap.gamerules;

import org.jetbrains.annotations.Nullable;

/** The DimSwap group a {@code ServerClockManager} belongs to (null for the server's own). */
public interface GroupClockOwner {
    void dimswap$setGroup(String group);

    @Nullable
    String dimswap$getGroup();
}
