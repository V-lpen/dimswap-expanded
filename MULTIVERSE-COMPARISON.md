# DimSwap vs Multiverse: what's missing

**Status:** the picked features (W2, W4, W5, W6, W7, W9, W13, W16, W17, I3 with InvView, I7, P1, P2, P3, P5) shipped in 1.5.0; see the README.

Compared against Multiverse-Core 5.8.2, -Inventories 5.3.6, -NetherPortals 5.1.0, -Portals 5.3.0 and -SignPortals 5.0.4. The Multiverse side comes from their command classes plus what I know of Multiverse 5. **Decide** column: mark each row `yes` / `no` / `later`.

Effort: **S** = hours, **M** = about a day, **L** = several days.

## Already covered (or done better) by DimSwap

| Multiverse feature | DimSwap |
|---|---|
| Inventory groups (MV-Inventories) | Dimension groups. Swaps inventory, ender chest, XP, effects, food, air, fire, gamemode, position, optional health |
| Per-world gamerules (`/mv gamerule`) | Per-**group** gamerules, and plain `/gamerule` uses the group you're in |
| World border (`/mv worldborder`) | Per-group border with a preset |
| Create world (`/mv create`) | `/dimswap world create <name> <group> [flat\|normal]` |
| Delete world (`/mv delete`) | `/dimswap world delete` |
| Clone (`/mv clone`) | `/dimswap clone`, which also mirrors player state and has blacklists |
| Nether/end portal links (MV-NetherPortals link) | `groupPortals` |
| Bed / last location per group | Group-scoped spawn points + Contextual Return |
| `/mvtp` | `/dimswap go` + aliases (`/creative`, `/survival`) |
| Permissions | LuckPerms `dimswap.*` nodes |

Multiverse has none of these, but DimSwap does: advancement lock, per-group time/weather, Carry On / Trinkets / Accessories / Curios, op groups, leak-safe login reconcile.

## Missing: world management (MV-Core)

| # | Feature | Notes | Effort | Decide |
|---|---|---|---|---|
| W1 | More generator types | amplified, large biomes, void, nether-style, end-style, custom seed. Today we only have flat or normal. | M || no |
| W2 | Import an existing world folder | `/mv import`: register a dropped-in map as a new dimension. Our `/dimswap import` only clears state for an existing dimension. | M || done (1.5.0) |
| W3 | Regen | Reset a world, optionally with a new seed, without deleting its config | M || no |
| W4 | Load / unload worlds at runtime | Unload unused worlds to save RAM | L || done (1.5.0) |
| W5 | World list / info / who | We only have `world list`. Add info (group, generator, seed, players, border) and who's in each world. | S || done (1.5.0) |
| W6 | Per-world spawn + `/spawn` + `/setspawn` | Right now spawn comes from the vanilla level | S || done (1.5.0) |
| W7 | Anchors | Named teleport points (`/mv anchor`), usable as alias or portal targets | S || done (1.5.0) |
| W8 | Per-group difficulty | | S || no |
| W9 | Per-group PvP toggle | | S || done (1.5.0) |
| W10 | Per-group flight allowed / hunger off / auto-heal | | S || no |
| W11 | Entity spawn config | Per-group monster/animal spawn toggles or caps | M || no |
| W12 | Purge entities | `/mv purge`: clear mobs/items in a world | S || no |
| W13 | Access control | Per-group entry permission (`dimswap.access.<group>`), player limit, whitelist | S || done (1.5.0) |
| W14 | Forced gamemode per group | Enforce the gamemode on entry, not only through aliases | S || no |
| W15 | Respawn world override | Dying in group X respawns you in a chosen dimension | S || no |
| W16 | `/confirm` for destructive commands | delete, clone, import, regen | S || done (1.5.0) |
| W17 | World display name / colour in chat & tab | | S || done (1.5.0) |
| W18 | Entry cost (economy) | Probably not needed | M || no |

## Missing: inventory groups (MV-Inventories)

| # | Feature | Notes | Effort | Decide |
|---|---|---|---|---|
| I1 | Per-group share toggles | e.g. creative shares XP with survival but not items. The `save` flags are global today. | M || no |
| I2 | Separate inventory per gamemode | Inside a group, creative and survival get different inventories | M || no |
| I3 | View / edit a player's group inventory | `/mvinv view`: an admin GUI chest, offline players too | M || done (1.5.0) |
| I4 | Give to an offline player's group inventory | | S || no |
| I5 | Group management commands | create group, add/remove world, so you don't have to edit JSON. Covered by the in-game editor (`/dimswap editor`). | S || done (editor) |
| I6 | Bypass permission | Admins keep one inventory everywhere | S || no |
| I7 | Max health / attributes sharing | | S || done (1.5.0) |
| I8 | Group conflict check | Warn when a dimension is in two groups | S || no |
| I9 | Starting kit per group | First visit gets a loadout instead of an empty wipe (README lists this as a limitation) | S || no |

## Missing: portals (MV-NetherPortals / Portals / SignPortals)

| # | Feature | Notes | Effort | Decide |
|---|---|---|---|---|
| P1 | Return portals from copied nether/end | A portal in `dimswap_x:nether` should lead back to the group's overworld. This is a known limitation in the README. | S || done (1.5.0) |
| P2 | Coordinate scale per link | 1:8 for a nether copy | S || done (1.5.0) |
| P3 | End portal to a custom end, plus the exit back | | S || done (1.5.0) |
| P4 | Custom region portals | Wand selection: any frame shape teleports to a dimension or anchor. Can be server-side (filled with nether portal / end gateway blocks). | L || no |
| P5 | Sign portals | Clickable `[dimswap]` signs that teleport | S || done (1.5.0) |
| P6 | Portal permissions / cost | | S || no |

## Probably skip

- Bukkit-specific things: legacy alias commands, dumps/debug paste, plugin-data import, economy currency (unless you use a server economy mod).
- MV-Inventories migration and import from other plugins: they don't apply to modded servers.

## Suggested shortlist

Cheap and high value: **P1, W6, W7, W13, W14, I9, W16, W5, W8–W10**. Then **W1 + W2 + W3** (better world creation), **I1, I3**. **P4** only if you want custom portals in your hub (Polaris may already cover that).
