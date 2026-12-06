# Changelog

## 1.5.0

Multiverse-style features (see MULTIVERSE-COMPARISON.md for what was picked).

### Fixed

- Curios: curios swapped out by a group change now unequip properly and the client is resynced at once. Before, client-side curio effects (e.g. night vision goggles) stayed until the Curios screen was opened (upstream DimSwap issue #4).
- Deleting or unloading a world could hang the server (watchdog) when a queued task for that world was still waiting; queued tasks now run before the world closes.

### Added

- **In-game config editor** (`/dimswap editor`, op 4): a native screen with tabs for groups, group settings, gamerules, aliases, players, global settings and raw JSON. Needs DimSwap on the admin's client; never needed to join. Replaces the web editor (the `editor` port/host settings are gone).
- Alias changes apply live on `/dimswap reload` or an editor save; no restart.
- `"axiomUseInCreative"` (default false): non-op players in creative mode get full Axiom, like WorldEdit's `use-in-creative`.
- FTB Ranks rank condition `dimswap_group` (rank active only in that group), and `dimswap.*` nodes read from FTB Ranks when LuckPerms doesn't set them.
- LuckPerms context `dimswap:group`: grant or deny any permission per group (`/lp ... permission set <node> false dimswap:group=<group>`). The player's command list is resent on every group change.

- `/dimswap world import <name> <group> <type> <folder>`: turn an existing world folder into a new world, live.
- `/dimswap world unload|load <name>`: take a created world off the server and back; unloaded worlds stay unloaded across restarts.
- `/dimswap world info [dim]` and `/dimswap who`.
- `void` world type.
- Per-dimension spawns (`/dimswap setspawn`, `/dimswap spawn`, optional plain `/spawn` and `/setspawn`), used for group spawns and respawns without a bed.
- Anchors (`/dimswap anchor ...`), usable from aliases (`"anchor"`) and signs.
- Per-group PvP (`groupPvp`, `/dimswap pvp`).
- Group access rules (`groupAccess`, `/dimswap access`): permission node or op level, whitelist, player limit, custom message, bypass node.
- Group display names with colours (`displayNames`, `/dimswap displayname`) in chat, tab list and an "Entering" message.
- `/dimswap inv <player> <group> [inventory|enderchest]`: view and edit any group inventory, online or offline. Hands the live group to InvView when installed; InvView windows are closed before their target changes group.
- `attributes` save flag: max health and other attributes per group.
- Nether copies now link back: a nether portal in a group's nether copy leads to the group's overworld, with 1:8 coordinates (`netherScale`) both ways. End copies get the obsidian platform and an exit back to the group spawn (`groupPortals.<group>.overworld`).
- Sign portals: `[DimSwap]` signs to anchors, groups and spawns.
- `/dimswap confirm` / `cancel` for world delete, clone, import and reset (`requireConfirm`).
- Self-test: 92 checks.

### Changed

- Server-wide gamerules can no longer be overridden per group: command feedback/output, command blocks on/off, admin command logging, command limits and the movement anti-cheat checks join the overworld-only spawn rules. Existing overrides for them are ignored with a warning.

## 1.4.0

### Added

- **Advancement lock per group** (`advancementLock`, `/dimswap advancements`). On by default for every
  group except the overworld's own. No criterion can be awarded there, so no advancements or recipes
  leak into survival.
- **Per-group world border** (`groupBorders`, `/dimswap border`). Dimensions of one group share a
  border; `/worldborder` acts on the level you run it in. 26.x already gives every dimension its own border; the group now shares one.
- **LuckPerms support**: `dimswap.command.*` and `dimswap.alias.*` nodes. Unset nodes (and servers
  without LuckPerms) use the old op levels.
- Web editor: advancement lock and world border per group, permission nodes, gamerule/time/weather notes.
- NeoForge: Curios slots are saved per group on 26.3 (Curios 17 has a 26.3 build; Trinkets and Accessories do not yet).
- Developer self-test (`-Ddimswap.selftest=true`, then `/dimswap selftest`): spawns a headless bot and
  checks swaps, the advancement lock, reconcile, borders, permissions and config safety (36 checks).

### Fixed

- A broken `dimswap.json` no longer resets every group to `default` on reload; the previous settings
  are kept. The web editor validates before saving.
- Players whose live state belongs to another group than the one they are standing in (login in a
  deleted dimension, dimension moved to another group in the config) are swapped instead of leaking.
- Cursor and crafting-grid items are saved with the group being left.
- Group names that collide with player-data keys are rejected; commands refuse unknown groups instead of
  silently creating one.

## 1.3.0 (multiloader)

This branch (`mc-26.3`) targets Minecraft 26.3 on Fabric and NeoForge; `main` targets 1.21.1. Trinkets, Accessories and Curios slot saving is 1.21.1 only for now.

### Changed

- **One repository for Fabric and NeoForge.** Shared code lives in `common/`; `fabric/` and
  `neoforge/` contain only the entrypoint, platform glue and accessory-slot compat. The NeoForge
  build now has everything the Fabric build had (worlds, aliases, web editor, group gamemode and
  difficulty, per-group gamerules). The NeoForge build hooks dimension travel, tab list, spawn
  and respawn through the same mixins as Fabric instead of NeoForge events.
- **Per-group gamerules are on by default** (`groupGameRules.enabled`, an existing explicit
  `false` in your config is kept).
- **`/gamerule` changes the group you are in** instead of the global rules; `/gamerule <rule>`
  reads it. Saved in `dimswap.json`. Rules that cannot differ per group keep vanilla behaviour.
- **Every non-overworld group has its own clock and weather by default**, so `/time` and
  `/weather` stay inside the group.

### Fixed

- NeoForge 1.21.1: levels made with `/dimswap world create` now tick (the server's cached level list is refreshed).

### Added

- NeoForge: Curios slots are saved per group (`save.curios`, as before).

## Unreleased

### Added

- **Web config editor** — `/dimswap editor` (op level 4) starts a small web server
  (default port 8087, `editor.port` / `editor.bindAddress` / `editor.publicHost`) and prints
  a one-time link. Edit groups, per-group settings, aliases and globals in the browser, or
  raw JSON; Save validates, keeps `dimswap.json.bak` and reloads. Link expires after 30 min
  idle; `/dimswap editor stop` shuts it down.
- **Group aliases** — `{"name": "survival", "group": "default"}` sends the player back to
  the exact dimension and spot they last left that group from (first visit: their group
  spawn, else the group's first dimension's world spawn). `dimension` aliases still work.
- **Editor Players tab** — who is online, in which group/dimension, gamemode and position.
- **Per-group difficulty** — `"groupDifficulty": { "<group>": "hard" }` or
  `/dimswap difficulty <group> [peaceful|easy|normal|hard|reset]`.

### Changed

- **Nether/end portals no longer leak across groups** — a nether or end portal in a
  non-survival group used to dump the player in **survival's** nether/end. Such a
  cross-group *portal* is now cancelled. This applies to portals only (detected via the
  entity's active portal state), so `/tp`, aliases, and DimSwap's own teleports are
  unaffected and still cross groups normally.

### Added

- **`groupPortals`** — optionally map a group's nether/end portal to a same-group
  dimension (e.g. a cloned nether you placed in the creative group), so portals work
  *within* the group instead of leaking to survival. If a group has no mapping for the
  portal kind, that cross-group portal simply does nothing. See the README.

## 1.2.0 — Auto-op zones, clone state-mirroring & map import

Adds operator management tied to DimSwap groups, makes world cloning carry player
inventory/state into the copy, and adds a command for swapping in a hand-built map.

### Added

- **Auto-op zones (`opGroups`)** — list DimSwap group names in the new `opGroups`
  config array and any player entering a dimension in one of those groups is granted
  operator status, then de-opped again when they leave. Ideal for creative/copy worlds.
  - Only op that DimSwap itself granted is ever revoked (tracked by a per-player
    `DimSwap/OppedByDimSwap` flag), so a player opped from the console keeps their op
    when passing through a non-op group.
  - `src/main/java/me/badpa/dimswap/events/OpZoneHandler.java` (new) — reconciles op
    state on login and on every cross-group dimension change via `PlayerList.op/deop`.
- **Permanent admins (`permanentAdmins`)** — player names in this new config array are
  always opped on login and are never auto-de-opped by DimSwap (matched
  case-insensitively).
- **Clone now mirrors player state** — `/dimswap clone <source> <target>` copies every
  player's source-group state (inventory, ender chest, XP, food, effects, gamemode…)
  into the target group, so the freshly cloned dimension retains their state when they
  enter it. Online players are captured live and flushed to disk; **offline** players
  have their `.dat` rewritten directly (`data/OfflinePlayerData.java`, new). Position is
  intentionally not mirrored, so players land at their arrival coordinates in the copy.
- **`/dimswap import <dim>` (op-4)** — after you drop a hand-built custom map into a copy
  dimension's world folder, this clears every player's saved state for that dimension's
  group (snapshot, per-group spawn, and any ReturnContext pointing at it), online and
  offline, so everyone enters the new map clean. Requests a server restart to apply.

### Notes

- Both new bulk operations write offline player `.dat` files under
  `<world>/playerdata`, keyed off NeoForge's top-level `NeoForgeData` compound.

## 1.1.0 — Carry On integration

Closes an item-duplication hole with the [Carry On](https://modrinth.com/mod/carry-on)
mod: a player could pick up a block/entity in one dimension group, cross into another
group, and come back to duplicate it, because Carry On's held payload rides along with
the player across the swap. DimSwap now treats the carried payload as group-scoped
state like inventory or Curios.

### Added

- **Carry On support (optional dependency, auto-detected)** — the block or entity a
  player is holding via Carry On is captured into the source group's snapshot on a
  cross-group move and restored (or cleared, on a first visit) on arrival, so it never
  leaks between groups. Placement is server-authoritative, so the dupe is prevented the
  instant a group boundary is crossed.
  - `src/main/java/me/badpa/dimswap/compat/CarryOnCompat.java` (new) — reflection-based
    bridge to Carry On's `carryon:carry_on_data` data attachment (`CarryOnData`). No
    compile-time dependency on Carry On; the class never classloads any Carry On type
    when the mod is absent, and all access is gated behind `DimSwap.carryOnLoaded`.
  - `src/main/java/me/badpa/dimswap/data/PlayerState.java` — `capture`/`apply`/`wipe`
    now snapshot, restore, and clear the Carry On payload alongside the existing state,
    guarded by the new `carryOn` save flag and `DimSwap.carryOnLoaded`.
  - `src/main/java/me/badpa/dimswap/DimSwap.java` — detects Carry On in common setup and
    logs whether carried blocks/entities will be group-scoped.
  - `src/main/java/me/badpa/dimswap/config/Config.java` — new `carryOn` save flag
    (default `true`), parsed globally and per-group via `groupOverrides`, and seeded into
    the default config.
  - `src/main/templates/META-INF/neoforge.mods.toml` — declares `carryon` as an optional
    (`AFTER`) dependency.

### Compatibility

- One new optional save flag (`carryOn`, default `true`). Existing configs are unaffected
  — the flag defaults on, and does nothing unless Carry On is installed. No NBT layout
  change for existing group snapshots; the Carry On payload is stored under a new
  `CarryOn` key inside each group snapshot only when the player is actually carrying
  something.
- Known cosmetic limitation on Carry On's 1.21.1 build: because that build syncs a
  player's own held-item render on relog/death/re-pickup/place rather than on every
  attachment change, the carrying player's client may briefly still draw the old carried
  model right after a swap. It self-corrects on the next Carry On sync; nothing can be
  placed or duplicated in the interim.

## 1.0.0 (Unreleased) — Contextual Return & Group-Scoped Respawn

Adds ReturnContext-based contextual travel and makes death/respawn/spawn points
group-aware, fixing state corruption when vanilla death/respawn crossed a DimSwap
group boundary. Existing group snapshot behavior for normal dimension travel is
unchanged.

### Added

- **Contextual Return (automatic, no config)** — every cross-group transition
  records a `ReturnContext` (source group + dimension + exact position) in
  persistent NBT. When a return alias targets the group that context points back
  to, the player is sent to the exact recorded spot instead of the alias's fixed
  dimension; the context is consumed only on a successful return. The context
  survives death, logout, and server restart, and is never touched by death
  itself. With three or more groups, only the most recent excursion is recorded.
  - `src/main/java/me/badpa/dimswap/data/ReturnContext.java` (new) — NBT
    read/write/clear for the per-player `DimSwap/ReturnContext` record.
  - `src/main/java/me/badpa/dimswap/events/DimensionChangeHandler.java` — records
    the source on every non-return cross-group move, consumes the context on a
    return, and skips re-applying a group snapshot's saved position on a return so
    the arrival position (from the alias or an explicit teleport) stands.
  - `src/main/java/me/badpa/dimswap/commands/DimSwapCommands.java` — return
    aliases teleport to the recorded dimension/position when their target group
    matches the context (falling back to the alias's configured dimension if the
    recorded dimension no longer exists).
  - `src/main/java/me/badpa/dimswap/config/Config.java` — new
    `Config.firstDimOf(group)` helper.

- **Group-scoped death/respawn** — the DimSwap group a player dies in now
  determines the group they respawn in, regardless of which vanilla spawn point
  (bed, anchor, world spawn) would otherwise be used. Applies to every death
  cause (`/kill`, void, lava, mobs, etc.) and both `keepInventory` settings.
  - `src/main/java/me/badpa/dimswap/events/RespawnHandler.java` (new) —
    `PlayerRespawnPositionEvent` redirects the respawn into the death group if
    vanilla's planned respawn would cross into a different one;
    `PlayerEvent.Clone` copies the entire `DimSwap` persistent-data compound
    (group snapshots, ReturnContext, spawn points) onto the fresh player object
    Minecraft creates on respawn, since vanilla only preserves its own
    `PlayerPersisted` tag across that handoff.

- **Group-scoped personal spawn points** — beds, respawn anchors, and
  `/spawnpoint` are now recorded per DimSwap group, so a player can hold an
  independent Survival spawn and Creative spawn at once without one overwriting
  the other.
  - `src/main/java/me/badpa/dimswap/data/SpawnPointStore.java` (new) — NBT
    storage for per-group spawn points under `DimSwap/SpawnPoints/<group>`.
  - `src/main/java/me/badpa/dimswap/events/SpawnPointHandler.java` (new) —
    `PlayerSetSpawnEvent` mirrors every spawn-point set/reset into the store,
    keyed by the group of the dimension the spawn is in.

- **`/dimswap clone <source> <target>`** — new op-level-4 command that copies a
  source dimension's world files onto an explicit target dimension, then restarts
  the server. Rejected with a clear error when the two dimensions belong to the
  same DimSwap group (cloning is only meaningful across groups).
  - `src/main/java/me/badpa/dimswap/commands/DimSwapCommands.java` — new `clone`
    subcommand and `executeClone`; `performClone` takes an explicit target and
    enforces the cross-group and blacklist checks.

- **Clone blacklists** — new optional `copyFromBlacklist` and `copyToBlacklist`
  config arrays list dimension IDs that may never be used as a clone source /
  clone target respectively. A clone touching a blacklisted dimension is rejected
  before any files are copied. Both apply via `/dimswap reload` and default to
  empty.
  - `src/main/java/me/badpa/dimswap/config/Config.java` — parses the two arrays;
    adds `isCopyFromBlacklisted` / `isCopyToBlacklisted`.

- `MANUAL_TESTS.md` (new) — 16-scenario manual test procedure covering death,
  respawn, disconnect/reconnect, and server restart, which can't be exercised by
  automated tests.

### Changed

- `src/main/java/me/badpa/dimswap/data/PlayerState.java` — `apply(player,
  group)` now delegates to a new `apply(player, group, restorePosition)`
  overload; passing `false` skips re-teleporting to the group's saved position
  (used when a ReturnContext or explicit teleport target has already placed the
  player).
- `src/main/java/me/badpa/dimswap/DimSwap.java` — registers `SpawnPointHandler`
  and `RespawnHandler` on the event bus alongside the existing handlers.
- `README.md` — documents automatic Contextual Return, the clone blacklists, and
  the new death/respawn/spawn-point behavior.

### Removed

- **`/dimswap clone-from <source>`** — the old auto-target clone command is gone;
  use `/dimswap clone <source> <target>` with an explicit target instead.
  Clone-type config aliases still work.

### Compatibility

- Two new optional config arrays (`copyFromBlacklist`, `copyToBlacklist`), both
  defaulting to empty. No changes to the existing `groups`/`save`/`aliases`/
  `tabLabels`/`groupOverrides` fields or the NBT layout for existing group
  snapshots. Contextual Return is automatic; if no return alias exists, aliases
  behave exactly as before (teleport to their fixed dimension).
- Same-group travel (e.g. Overworld ↔ Nether inside `default`) is unaffected —
  no snapshot save/restore, no ReturnContext activity.
- All existing `/dimswap` subcommands, aliases, Curios support, and tab-list
  labels are unmodified.
