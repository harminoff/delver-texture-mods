# Delver HD on the Steam Workshop: plan

How Delver HD gets to players through the Workshop, what they do to use it, and what has to change first.
**An older plan, kept for its reasons.** Since 26 December 2026 the DelverHD app is gone (its work is in the game), and new
players use Harminoff's Mod Loader in place of the launch line: see `workshop/UPLOAD.md` and the README.

Nothing here uploads anything: uploading is done by hand, from Delver's editor, with your own Steam account,
as for Doom Delver (`Doom Delver\workshop\UPLOAD.md`).

## What a Workshop item can and can't do

- **Subscribing puts a folder on the player's PC** (`steamapps\workshop\content\249630\<id>`), and Delver loads
  it after its own `mods` folder. A mod the game's list has no line for counts as on, so a new subscription is
  on at once.
- **The shaders work with nothing else.** The HD filter, water, lava, the world's per-pixel light and the
  sprites are shader files, which Delver loads from any mod. The player only has to pick the HD filter in
  Delver's own options (Graphics > post processing filter: HD), once.
- **The code half doesn't run on its own.** Solid torches, items, pots, plants, arrows and bolts, the halo
  switch, live settings and most of the newer effects are Java, which needs the code mod loader in
  `delver.jar`. A Workshop item can't change the game's own files. Once the loader is in, though, it loads the
  Workshop copy's `java` folder like any other (it asks the game for every enabled mod's `java` folder), and
  the code half finds its own files through the game's mod manager, so it runs from the Workshop folder as it
  is.
- **Steam owns the Workshop folder.** Each update replaces the files; "verify integrity" can too. Anything
  the app writes there (the settings, today written into the installed shader files and `hd-settings.txt`)
  is lost on the next update.
- **Workshop mods load last**, so a local mod can't override a Workshop mod's files. A local `mods\HDDelver`
  and a Workshop copy switched on together would both load their code (two copies of the mod running).

## As built

The setup is one line in Delver's Steam launch options (`workshop\description.txt` has it), which runs the
DelverHD app from the Workshop item, on Delver's own Java, each time the game is started from Steam: it puts
the loader in (again after a game update), chooses the HD filter, writes the saved settings into the
Workshop copy (again after a Workshop update), switches a mods-folder copy off, adds "Delver HD" to the
Start menu the first time, then starts the game and waits for it. The mod itself also puts the saved
settings back as the game starts, and only one copy of it ever runs. Settings live in
`save\hd-settings.txt`. Steps to upload and test: `workshop\UPLOAD.md`. The sections below are the plan as
first written.

## How players would use it

1. **Subscribe** to Delver HD on the Workshop. Start Delver, Options > Graphics, post processing filter: **HD**.
   That gives the shader effects.
2. **For everything**: run **`Set up Delver HD.bat`** in the item's folder (the Workshop page links how to find
   it, and Steam's "Browse local files" opens Delver's folder). It opens the DelverHD app, on the Java that
   comes with Delver, nothing to install. The app's Setup page installs the loader (keeping the untouched jar
   as `delver.jar.original`), chooses the filter, and from then on the HD settings, texture packs and Play all
   work as they do now.
3. **After a Delver update** (which removes the loader) the app says so and puts it back.

The DelverHD app as a separate download (a zip of `dist\DelverHD`, on GitHub or Nexus) stays as the way for
players who don't use the Workshop; it installs its own copy of the mod into `mods\HDDelver` as now.

## What has to change first

1. **Settings that survive Workshop updates.** Keep the player's settings outside the mod folder (in Delver's
   `save` folder, `save\hd-settings.txt`), and have the code half write them into its own shader files as the
   game loads, before the shaders are built (it is started before the game builds them). The app writes that
   file and, with the game running, the shader files too as now. Without the loader the player gets the
   settings as shipped.
2. **The app knows a Workshop copy.** Find Delver HD in the Workshop folder (by its `modInfo.json` id) and treat
   it as the installed mod: settings, version, Setup and Play use it; nothing is installed into `mods\HDDelver`;
   if a local copy is also there, Play switches the local one off (and Setup offers to remove it).
3. **Only one copy runs.** The code half refuses to start a second time (a static guard), whichever copy loads
   first, and says so in the log.
4. **The item itself**: `modInfo.json` (title, image, and the item's id once it exists) and `modPreview.png`
   at the mod's root; a short player README; `Set up Delver HD.bat` and the app's jar in a `DelverHD` folder
   inside the item.
5. **A packaging script**, `tools\package-workshop.ps1`, as Doom Delver's: builds the code and the app, writes
   `dist\Workshop\HDDelver` from what is committed (the `java`, `shaders` and `data` folders, the README,
   `modInfo.json`, `modPreview.png`, the setup folder; not `src`, the dev tools' file or test assets), and checks
   it (shaders compile, no stray files, size).
6. **Workshop page text** (`workshop\description.txt`): what it does, the two steps above, that the code half
   runs code on the player's PC through the loader and what the loader changes, how to undo it (Setup > Remove
   the loader), and screenshots. No required items.

## Testing as a subscriber (item hidden at first)

- Rename the local `mods\HDDelver` out of the way; subscribe; check the shader effects with only the filter
  chosen; run the setup from the Workshop folder; check the code half runs from there (the log says where it
  loaded code from), settings stick across a game restart and across an item update, and the app finds the
  Workshop copy and doesn't install a second one.
- Check Steam takes the `.bat` and `.jar` (Doom Delver ships the same kinds, not yet tested from a real
  subscription either) and that Windows doesn't block the batch file.
