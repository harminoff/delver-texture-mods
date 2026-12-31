# Notes for whoever works on this

Mods for [Delver](https://store.steampowered.com/app/249630/Delver/) (version 1.08, Java 8 and libGDX). Start with
`README.md`, then `mods/HDDelver/README.md` (every effect and every setting) and `workshop/UPLOAD.md` (releases).
This file covers what those don't: how the parts fit, how to test, and the rules.

## What is here

| Part | Where | What it is |
|---|---|---|
| Delver HD | `mods/HDDelver` | The main product. Shaders (`shaders/`, loaded by the game from any mod) and a "code half" in Java (`src/hddelver`, about 60 classes; `Main.java` holds them together). `tools/modtools.json` lists its windows for Mod Tools. On the Steam Workshop as item 3848328436. |
| The settings' table | `tools/hd-settings` | `Settings.java` describes every setting. Only the build runs it. |
| Old launcher | `tools/delverhd` | `DelverHD.jar`: makes sure a loader is in and starts the game, no window. Old launch options name it, so it stays in the Workshop item, at `DelverHD\DelverHD.jar`, for good, answering `launch <Steam's command>`. |
| Old code mod loader | `tools/modloader` | Two classes `DelverHD.jar` adds to `delver.jar` so mods with a `java` folder run. No class of the game is replaced. New players get Harminoff's Mod Loader instead (its own repository, Workshop item 3863781492), a Java agent started by `delver.l4j.ini`, which also brings Mod Tools. |
| Mod Tools | `tools/lib/modtools.jar` | The classes our windows (`PacksWindow`, `MapsWindow`, `LooksWindow`, `ModsWindow`) are compiled against. From the loader's repository, whose `API.md` describes them. Never shipped in our item. |
| Pack converter | `tools/mcpack2delver` | Turns a Minecraft Java resource pack into a Delver texture mod. `mapping.txt` matches blocks to Delver's cells. Compiled into the mod's `java` folder too. |
| Dev tools | `mods/HDDelver/src/hddelver/DevTools.java`, `tools/delver-mcp/server.py` | An HTTP server in the game (for testing only) and an MCP server over it (`delver-dev` in `.mcp.json`). |
| Workshop | `workshop/`, `tools/package-workshop.ps1`, `tools/upload-workshop.ps1` | Page text, change notes, screenshots, the players' README, packaging and upload. |
| Docs | `docs/` | `CONVERTER.md`, the pack converter. `todo-2d-to-3d.md`, what is still drawn flat. |

The game's extracted assets and decompiled classes are made on your own PC by `tools\setup-reference.ps1` of the sister repo
(`doom-delver`), in its git-ignored `reference` folder (`delver-decompiled/` is the source of truth for the game's code). Read them
there; never copy anything from them into this repo. Doom Delver (that repo) and Delver Diorama ("Delver 2D", a view from above) are other mods
Delver HD works with. See "Working with other mods" in the mod's README.

## Build and check

Scripts are PowerShell, run from the repo root. Delver is looked for in
`C:\Program Files (x86)\Steam\steamapps\common\Delver`; each script takes `-GameDir` for anywhere else.

- `tools\build-hd.ps1`: compiles the code half into `mods\HDDelver\java`. `-Install` copies the mod into the
  game's `mods` folder (for a test copy; see below).
- `tools\build-app.ps1`: builds `dist\DelverHD\DelverHD.jar`, the old launcher with the old loader inside it.
- `tools\check-shaders.ps1`: compiles every shader as the game does and names any that fail. A broken shader
  only shows in the game as plain magenta, so run this after every shader change. With `-Java` it checks with Mesa, the
  stricter drivers of a Steam Deck (the script's top says how).
- `tools\package-workshop.ps1`: builds everything into `dist\Workshop\HDDelver` and checks it.
- `tools\convert.ps1 <pack>`: converts a Minecraft pack (`-Install` puts it in the game).

Java versions matter:
- Everything is compiled with `javac --release 8` against `delver.jar.original` (or `delver.jar`), because the
  game runs on its own Java 8 (`<Delver>\jre-x64-windows`).
- Run the game with that Java. On a newer one (tried with JDK 25) the loader fails ("can't take
  new folders on its class path"), so no code half and no dev tools.
- `tools\upload-workshop.ps1` needs a JDK 22 or newer on the path.

There are no unit tests and no CI. Testing means running the game (below). `tools\make-test-copy.ps1` makes a throwaway
copy with Mod Tools in it, and `tools\run-test.ps1 <name>` plays a script of `tests\` in it.

## How settings work

Every setting is a line near the top of a shader, `const float c_name = 1.0;   // what it does`.
- The window in the game writes the numbers into the installed shaders. It also keeps them in the game's
  `save\hd-settings.txt`, and `Startup.java` puts them back before the game builds its shaders, so a Workshop update
  doesn't lose them.
- With the code half running, the mod sees a changed shader file and rebuilds it within about a second.
- The code half reads its own settings out of the shader text with `tuned("c_name", default)` in `Main.java`.
  That reads only plain non-negative numbers, and under F8 (`VanillaSwitch`) it returns 0, so every effect of
  the code half must switch off at 0.
- A constant that sits in several files (the table in the mod's README says which) must have the same value in
  each.
- The settings window in the game reads the list of settings (labels, ranges, hints, tabs, setups) from
  `mods\HDDelver\hd-settings-table.txt`, which `tools\build-hd.ps1` writes from `Settings.java` on every build.
  Don't edit that file or commit it: `Settings.java` stays the one place to add or change a setting.

To add a setting:
1. Add the constant to the shader, with a comment on the same line.
2. Add it in `Settings.java`: `add(...)` with a label, a range and a hint; a place in `LAYOUT` (a `*` shows it in
   Simple too); a rating in `EFFECT` (0, hardly at all, to 3, a lot); `NEEDS` if it depends on another setting;
   `TOGGLES` if it is only on or off; and its "off" value in the `Off` config in `CHANGES`.
3. Add it to the mod README's "Changing the look" table.

Never rename or remove a `c_` name, or change what its numbers mean: players' saved settings and shared configs
use them.

## Testing in the game

Ask before touching the player's own game or save. Their game takes Delver HD from the Workshop folder
(`steamapps\workshop\content\249630\3848328436`), with `mods\HDDelver` absent or switched off; check
`save\modslist.dat` to see which copy is in use. Don't close their game without asking.

What works best is a throwaway copy of the game:
1. `tools\make-test-copy.ps1 -Loader <the loader's project, built>` makes `test\game` (`-Fresh` empties its save folder,
   `-OldLoader` has the old loader inside `delver.jar` and no Mod Tools). Git ignores `test\`.
2. Start it from that folder with
   `jre-x64-windows\bin\java.exe -Xmx884m -Duser.home=../home -javaagent:HarminoffModLoader.jar -jar delver.jar` (without
   `-javaagent` for the old loader). `-Duser.home` keeps your own presets, and your name in pictures, out of it.
3. Set `HDDELVER_DEV=1` (or put a file `hddelver-dev-tools.txt` beside `delver.jar`) for the dev tools, and
   `HDDELVER_DEV_PORT` to something other than 47811 so they don't clash with another copy.

A copy started outside Steam gets no Workshop mods. Only one copy at a time can hold Steam's library, and while a
test copy holds it, Delver's editor (DelvEdit) shows no Mods menu.

The dev tools are plain GET requests on `127.0.0.1:<port>`:
- **Pictures and status:** `/status` (fps, timings, where the eye is), `/shot` (a PNG; in the test room
  `x,y,h,lx,ly,lh` place the eye), `/still?t=` (holds the clock, so two pictures differ only by what you changed).
- **Moving about:** `/continue?slot=`, `/descend`, `/find` (water and lava tiles), `/tiles`, `/quiet?god=1`
  (takes every monster out and makes the player unhurtable), `/hud?on=0`.
- **Events:** `/spawn`, `/slay`, `/smash`, `/burn`, `/give`, `/hitwall`, `/burst`.
- **The game's own look:** `/vanilla?on=1` (F8); `on=0` is Delver HD.
- **The settings window:** `/hdmenu?do=open|report|tab|set|setup|press|close` (and more) drives the Delver HD
  window in the game's menus (`SettingsMenu.java`).

The MCP tools cover only some of these. The list is in `DevTools.java`.

**The test room** is a built room behind the menus: start with `HDDELVER_ROOM=1`, plus `HDDELVER_VIEW=<name>`,
`HDDELVER_SHOT=<folder>` and `HDDELVER_DEBUG=<effect>`. See "The test room" in the mod's README and the top of
`TestRoom.java`. It is lit evenly and nothing in it moves, so check moving things (bolts, deaths) in a real level.

Lessons learnt:
- After editing an installed shader, wait about 6 seconds before taking a picture; one taken sooner can still
  show the old shader.
- Judge an effect by comparing pictures with it on and off from the same spot, with the clock held. A single
  picture misleads, because the game adjusts to light between views and some faults flicker.
- Dungeon rooms are dark. The Camp's campfire is lit and open, a good place for pictures.

## Lessons from the code half

- It is compiled against the game's classes and calls them directly. Check signatures in the decompiled source.
- If it fails, it switches itself off; the shaders still work without it.
- The game ticks every window that is open, not only the one in front. A window of ours with another over it must leave the
  keys and the controller alone, or both act on one press.
- Only `ToolLinks` and the four windows may name Mod Tools' classes, and only once `Startup.tools()` is true: without
  Harminoff's Mod Loader they are not there. Mod Tools' windows extend the game's `Overlay`, so a method of ours called
  `show` or `hide` clashes with the game's.
- It uses texture units 14 (`TileFields`) and 15 (`LightSpread`). Filling a texture binds it on the active
  unit, so make maps on a unit of their own. A map remade on unit 0 replaced the water's texture, and the water
  flashed.
- Guard every division and every `pow` in the shaders. With `c_hdr` on, one NaN pixel (from `pow(0, 0)`) was
  spread by the game's glow blur into a black rectangle.
- The game keeps references to its camera, so don't replace it with a subclass. The sub-pixel shift for smooth
  edges is done with the viewport.
- Take a model out of the game's model store before freeing it, or the store frees it again (that crashed on a
  new depth).
- What the mod draws must not stay in the level: a save made with one of its models in the level keeps the model.
  The dev tool `save_check` looks for this.

## Releases

The maintainer publishes. Don't run `tools\upload-workshop.ps1` (except with `-Check`, which sends nothing) or
upload from DelvEdit unless they ask for it in that session. The steps are in `workshop/UPLOAD.md`. For a
release:
1. Find out what players have now. A merged changelog entry is no proof: one December update was merged but
   never uploaded. Steam's `logs\workshop_log.txt` records each upload ("Uploaded new content" for item
   3848328436).
2. Write the new entry at the top of `CHANGELOG.md`, the same for Steam in `workshop/changenotes.txt` (Steam's
   BBCode), and "WHAT'S NEW" in `workshop/files/README.txt`. Update `workshop/description.txt` if the page
   changes. Steam takes at most 8000 characters for the description and for the notes.
3. Retake the pictures of the windows in `workshop/screenshots` if what they show has changed (no folder or user names from
   this PC in them).
4. Commit and merge, then build with `tools\package-workshop.ps1`.
5. The page and README take the loader's Workshop id from `workshop\loader-id.txt`; the upload refuses while it is empty.
6. The page must go on saying that an old launch line is taken out before unsubscribing, or Delver won't start.

## Rules

- Never commit other people's art: converted packs (`out/`), resource packs, jars, the game's assets, Doom's
  pictures, or anything from the `reference` folder of `doom-delver`. `.gitignore` covers the usual places; check `git status`
  anyway.
- Build output stays out of git: `dist/`, every `build/` folder, and `mods/HDDelver/java/hddelver/`.
- The game's own files are never changed except `delver.jar`, by the old loader, which keeps
  `delver.jar.original` beside it. Where Harminoff's Mod Loader is in, `DelverHD.jar` leaves `delver.jar` alone.
- Effects that are new or change the look a lot come with a setting, so players can turn them down or off.

## Conventions

- Commits are conventional, with scopes `hd-delver` (the mod), `delverhd` (the old launcher), `tools`, `workshop` and
  `converter`. Example: `feat(hd-delver): monsters are solid and stand turned as the mod comes`. The subject
  says what the player now sees, in plain words. The body says why, and what was measured.
- Work happens on a branch; pull requests are merged into `master` with a merge commit.
- Docs, comments, labels and hints use plain words for what the player sees ("picture", "light", "the
  filter"), not graphics jargon, and British spelling ("colour"). Match the style of the file you are in.
