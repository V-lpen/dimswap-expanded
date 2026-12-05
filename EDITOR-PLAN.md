# In-game config editor: plan

> Status: built (1.5.0). The web-link fallback was dropped: without DimSwap on the client, `/dimswap editor` says to install it. Text is English only (no lang file). Aliases apply live, so no restart note.

Goal: `/dimswap editor` opens a native Minecraft screen for editing `dimswap.json` when the admin has DimSwap on their client. Players without it see nothing new, and the web editor stays as the fallback.

## Where things stand

- DimSwap has no client code and no network payloads yet. `fabric.mod.json` is already `"environment": "*"`, so the same jar can carry an optional client side.
- The web editor (`editor/EditorServer.java` and `assets/dimswap/editor/index.html`, about 400 lines) has four API calls. The in-game editor needs the same four:
  - `GET config`: the raw `dimswap.json`.
  - `GET meta`: the dimensions, the gamerules with their types and global values, and the server difficulty.
  - `GET players`: who is online, with group, dimension, game mode and position.
  - `POST config`: validate, write `dimswap.json.bak`, then reload. A bad config is refused.

## Architecture

### 1. Shared save path (common, server)

Move what the web editor's `save()`, `meta()` and `players()` do into `editor/ConfigEditService`. The web editor and the in-game editor then call the same code.

- `save(json, baseHash, who)` validates the JSON, writes the backup, reloads, and logs who saved.
- It returns either `ok(newHash)`, `invalid(message)` or `conflict(currentJson)`.
- `baseHash` is the hash of the config the editor opened. If someone else saved in the meantime (another admin, the web editor, or a hand edit followed by `/dimswap reload`), the save is refused as a conflict instead of silently overwriting their change.

### 2. Protocol (common, both sides)

| Payload | Direction | Content |
|---|---|---|
| `dimswap:editor_open` | S→C | session id, config, meta, players, config hash |
| `dimswap:editor_save` | C→S | session id, base hash, config |
| `dimswap:editor_result` | S→C | ok + new hash, or the validation error, or the conflict with the current config |
| `dimswap:editor_players` | C→S, then S→C | refresh the Players tab |
| `dimswap:editor_close` | C→S | end the session |

- **Size.** A client→server custom payload is capped at 32 KiB, and a large config can go past that. Text goes over the wire in chunks of at most 30 KiB with an index and a count. The receiver reassembles them and drops anything over 1 MiB in total.
- **Registration.**
  - Fabric: `PayloadTypeRegistry` and `ServerPlayNetworking` / `ClientPlayNetworking`.
  - NeoForge: `RegisterPayloadHandlersEvent` with `.optional()`, so vanilla clients and clients without DimSwap can still join.
- **Choosing the editor.** `/dimswap editor` checks whether the player's connection has the channel (`ServerPlayNetworking.canSend` on Fabric, `hasChannel` on NeoForge).
  - Channel present: send `editor_open`.
  - Channel absent, or the command came from the console: print the web link, as today.
  - `/dimswap editor web` always prints the web link.

### 3. Security (server; the client is never trusted)

- **No shared secret.** The server already knows which logged-in player sent each packet. A secret would only add something that could leak.
- **Every C→S packet re-checks permission** (`dimswap.command.editor`, or op level 4). Losing op mid-session ends the session.
- **Sessions.** One random session id per `editor_open`, tied to that player. Saves with an unknown or stale id are refused. The session ends on close, logout or 30 minutes idle.
- **Same checks as a hand edit.** Validation is shared with `/dimswap reload` and the web editor. One save at a time per player, at most 1 per second, with the 1 MiB cap. Every save is logged with the player's name.

### 4. Client UI (client only, loaded through the client entrypoint, never on a dedicated server)

The client works on a `JsonObject` copy of the config. Forms read and write that tree, so unknown keys (from newer versions or other tools) survive a round trip.

**Field schema (common).** `EditorSchema` lists each key with its type (bool, int, float, string, enum, dimension, group, list, map) and enum values. It also gives each key a translation key for its label and help text. The forms, the inline validation, and later possibly the web page all come from this one list, so adding a config option means one schema line.

**Layout.** A full-screen dark panel:

- Tab bar along the top; the Save button, Revert button and an unsaved-changes dot along the bottom.
- Scrollable form rows with a label, a control and a hover tooltip.

**Tabs**, mirroring the web editor:

1. **Groups**: groups on the left. The selected group's dimensions are on the right, with a dimension picker filled from meta. Add, rename and delete groups; a dimension already in another group is flagged.
2. **Group settings**: pick a group, then set game mode, difficulty, PvP, access (whitelist, permission, deny message), display name and chat prefix, border, advancement lock, nether/end portals, sign portals and max players.
3. **Gamerules**: a table for the selected group. Each row shows the rule, the server's global value, and an override (cycle button or number box) with a reset button.
4. **Aliases**: alias list with name, target (group or dimension), permission and confirmation flag.
5. **Players**: live list with refresh. Clicking a player offers `/dimswap inv` and teleport-style shortcuts, which run as commands, so the server checks permission as usual.
6. **Global**: op groups, permanent admins, what is copied on swap, spawn command, `axiomUseInCreative`, and the web editor's port and host.
7. **Raw JSON**: a multi-line edit box, with an "apply to forms" step that parses the text and reports errors before anything is saved.

**Behaviour:**

- Save sends the config and shows the server's answer inline: errors point to the field, a conflict opens a "Reload theirs / Keep mine" dialog.
- Esc with unsaved changes asks for confirmation.
- All text lives in `lang/en_us.json`.

**Widget kit.** Our own small `ui` package (form list, row, toggle, number field, enum cycle, dimension picker, tab bar, dialog) wraps the vanilla widgets (`EditBox`, `CycleButton`, `ContainerObjectSelectionList`, `MultiLineEditBox`). Screen code only uses our kit, so the 26.3 rendering changes stay in that one package.

## Phases

1. **Service refactor.** Add `ConfigEditService` with the hash and conflict check; switch the web editor to it. Add self-test checks for valid save, invalid save and conflict.
2. **Protocol and server handlers.** Payloads, chunking, sessions, permission checks, and the fallback to the web link. Add self-test checks that feed payloads straight to the handlers: no permission, stale session, oversize, chunk reassembly, valid save. Add a client-test check that a vanilla client still joins and gets the web link.
3. **Client skeleton.** Client entrypoints, the screen, the tab bar, the Raw JSON tab, and Save/Revert with result handling. This is the first point where the editor is usable end to end.
4. **Form tabs.** Write the schema, then build Global, Groups, Group settings, Gamerules, Aliases and Players.
5. **Polish.** Inline errors, the conflict dialog, tooltips, keyboard navigation (Tab between fields), and scaling at GUI scale 1 to 4.
6. **Port to `mc-26.3`.** Protocol and schema carry over as they are; the widget kit is adapted to 26.3's rendering.
7. **Docs and release.** README section, CHANGELOG, MULTIVERSE-COMPARISON item I5. Deploy to the servers as usual, plus a client instance for testing.

## Testing

- **Server side:** covered automatically by the self-test (phases 1 and 2). The Mineflayer client test checks that vanilla clients are unaffected.
- **Client UI:** Mineflayer can't see screens. Each phase from 3 on gets a manual pass on a NeoForge `runClient` against the dev server, plus a computer-use run that clicks through the tabs, saves, and checks `dimswap.json` and the server log. The UI is not covered by automated tests.

## Open questions

- Keep the web editor long term, or drop it once the in-game editor is done? This plan keeps it as the fallback for consoles and vanilla clients.
- Which client instance should get the client jar for testing?
- A keybind to open the editor? This plan opens it only through the command.
