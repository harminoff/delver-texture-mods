# Delver Texture Mods

`mcpack2delver` turns a Minecraft Java Edition resource pack into a mod for
[Delver](https://store.steampowered.com/app/249630/Delver/) that repaints the game's walls, floors and ceilings, its items, and the small things
that stand in its levels (torches, plants, cobwebs, pots).

## Use

You need a JDK on the PATH (to build the tool) and Delver installed.

```powershell
.\tools\convert.ps1 C:\path\to\MyPack.zip -Install
```

That writes `<Delver>\mods\MC-MyPack`. Start Delver; new mods are on by default, and **Manage Mods** on the main
menu turns them off again. Without `-Install` the mod goes to `out\MC-MyPack` for you to copy.

| Option | What it does |
|---|---|
| a second, third... pack | A block the first pack lacks is taken from the next, as Minecraft does. A Minecraft `client.jar` works as a pack. |
| `-Name <name>` | The mod folder's name (default `MC-<pack name>`). |
| `-Size <pixels>` | The size of a cell, 32 to 256 (default: the pack's resolution, at least 32 and at most 128). |
| `-Map <file>` | Your own table in place of the built-in `mapping.txt`. |
| `-GameDir <folder>` | Where Delver is, if not in Steam's default folder. |
| `-Out <folder>` | Where to write the mod folder. |

Each mod holds `mcpack2delver-report.txt`, which lists what every cell was drawn from, which cells kept
Delver's picture because the pack lacks the block, and which of the pack's textures were passed over.

Only keep one converted pack switched on at a time: they all replace the same files, and the last one loaded wins.

## How it works

- Delver draws walls, floors, ceilings, items and standing sprites from sheets of equal cells, and levels and
  data files name a cell by sheet and number. There are eight sheets of walls and floors (`textures.png`,
  `textures1.png`, `textures/<area>/textures.png`), six of sprites (`sprites.png`, `textures/<area>/sprites.png`)
  and four of items (`items.png`, `melee.png`, `armor.png`, `unique.png`).
- A mod with a file at the same path as one of the game's replaces it. So the mod is just those sheets, redrawn.
  Every level, hand-made or generated, shows the pack with no change to the level.
- `tools/mcpack2delver/src/mcpack2delver/mapping.txt` says which Minecraft block or item goes in which cell
  (about 370 cells). Its header explains the format. A cell can be one picture, or one with others drawn over
  part of it (bars in a window, a vine, a gold band, a potion's coloured liquid).
- A sprite is moved to where Delver's stood in its cell: on the floor, or against the ceiling for things that
  hang. Nothing comes out bigger than Delver's own picture: the game draws a thing as big as its picture is in
  its cell, so a bigger picture is a bigger thing in the level. Plants, ladders, pots, torches and lanterns are
  shrunk where need be to fit the space Delver's took (Minecraft draws a tuft of grass most of a block tall,
  which in Delver's caves hides the way ahead), and the frames of a torch keep one size so it doesn't pulse.
  Items are shrunk to be no longer than Delver's, whichever way they point (Minecraft's arrow and bone lie
  from corner to corner, Delver's from side to side), and centred where Delver's was. A picture is measured as
  the game measures it, down to its faintest pixels. The report says how far each was shrunk.
- Some packs bring their own 3D model for a ladder, a plant or a weapon, and then the texture of that name is
  made for the model: the sides of its boxes laid out beside each other, or just one part of the thing (an
  axe's head, with the handle drawn from another texture). In a cell that is nonsense. So for sprites and items
  the converter reads the pack's model of the same name, and takes the texture only if one side of the model
  shows all of it, each part in its place, and nothing of the thing comes from elsewhere. Otherwise the texture
  is passed over like a missing one: the next block in the table's list is tried, then the next pack on the
  command line. The report names every texture passed over, and why.
- The report also says which version of the converter made the mod. When a later version changes how big
  things come out or which texture they are drawn from, the DelverHD app marks the packs made before it;
  converting a pack again under the same name replaces it.
- Weapons are flipped, because Delver's point up and to the left and an item's picture is also how it looks in
  the hand.
- The tool starts from Delver's own sheets, read from your `delver.jar`, so any cell the table leaves out or the
  pack can't fill keeps Delver's picture.

## What to expect

- **Monsters, doors, props (posts, bridges, shelves, barrels) and the HUD keep Delver's art.** Props are 3D
  models painted from sheets of their own, which this tool doesn't touch.
- **Some items and sprites have no match and stay Delver's:** wands, rings, amulets, shields, the unique
  weapons, magic effects, braziers, crystals.
- **Delver's weapon rows are sizes; here each row is a material** (wood, stone, iron, diamond), and maces
  and hammers share Minecraft's one mace.
- **Animated textures stand still.** Water, lava and the torch's flame use one frame.
- **Grass, vines and water are tinted** with Minecraft's plains colours, since packs store them in grey (or
  nearly grey: some give them a faint cast of green, which Minecraft tints all the same).
- **Some cells stay Delver's on purpose:** the rail track (one picture six cells big), the edges of water and
  lava, buttons and switches, the sky marker.
- **Packs bigger than 128x are scaled down** to 128. The game lays a sheet out as one row, and a bigger cell makes
  that row too wide for some graphics cards. `-Size 256` overrides this at your own risk.
- **Pre-1.13 packs** (`textures/blocks`, old file names) are read through the `alias` lines of the table.
- **Bedrock packs and the single-picture packs from before Minecraft 1.5 are not read.**
- The match of block to cell is a judgement, made from Delver's art. Edit `mapping.txt` (or pass `-Map`) to
  change it.

## Rules

A converted mod holds the pack author's art and Delver's. Convert packs you have the right to use, for your own
play. Don't upload a converted mod to the Workshop or anywhere else unless both the pack's licence and Delver's
allow it; Mojang's own textures may not be redistributed at all. `out/`, packs and jars are git-ignored for
this reason.

## Layout

| Path | What it is |
|---|---|
| `tools/convert.ps1` | Converts a pack (builds the tool first if its source changed). |
| `tools/build.ps1` | Builds `tools/mcpack2delver/build/mcpack2delver.jar`, for Java 8 so it also runs on Delver's own Java. |
| `tools/mcpack2delver/src/` | The source: `Main` (the conversion), `Pack` (reads a pack in place), `Model` and `Json` (tell a picture from a 3D model's layout sheet), `Mapping` and `mapping.txt` (the table). |

Reference material for Delver (the game's extracted assets and decompiled classes) is in the sister repo
`..\Doom Delver\reference`, whose README also explains how Delver loads mods.

## Delver HD (a second mod)

`mods/HDDelver` is a shader mod, separate from the converter: per-pixel lighting from moving lights, an "HD"
full-screen filter (glow, clarity, film-like contrast) and smoother water. Its own `README.md` says how to switch
the filter on and what each setting does. It works alongside a converted pack. In the game, F8 switches between
Delver HD and the game as it comes, for before-and-after comparisons (see its README). With its code half
running, a **Delver HD** button in the main and pause menus (or **Tab** in play) opens a window that changes
every setting in the game itself, as the app's HD settings page does.

`tools\check-shaders.ps1` compiles a mod's shaders with Delver's own Java and libGDX and reports any that fail,
which the game itself only shows as magenta.

## Normal and shine maps

A pack that follows the LabPBR standard has, beside each block texture, a `_n` and an `_s` texture saying how the
surface is shaped and how it shines. The converter writes those out as a second and third sheet beside each sheet
of walls (`textures_n.png`, `textures_s.png`), and Delver HD, with its code half running, lights those textures
from them. The converter says how many cells had such maps. Packs without them convert as before, and Delver HD
works relief and shine out from the pictures. Only walls, floors and ceilings are covered, and the maps are used
for lighting only: the depth some packs also carry in them is not.

## Maps for textures that have none

Delver's own textures, and packs without maps, can have maps worked out from the pictures: the app's "Make maps
for Delver's own textures" button, or `java -jar DelverHD.jar makemaps`, writes them for the game's wall sheets
into a mod folder of their own, `mods\HD-Maps`, on your PC. `makemaps <mod folder>` does the same for a texture
mod's sheets, beside them, and for Doom Delver's imported Doom textures (`mods\DoomDelver-MyMaps`), which
the app also keeps up to date as it starts the game. Light and dark are read as height after smoothing at several scales; flat, bright,
strongly coloured parts are taken as smooth, and gold as metal. Delver HD uses maps only with the sheet they
were made from. Maps made from the game's art stay on your PC; they are not part of this repo or of the app.

## The DelverHD app

One window that does what the scripts here do, for people who don't have a developer kit installed. Each
thing is done in one place: the look is chosen on Play, the effects tuned on HD settings, packs made on Texture
packs, and the game found and set up on Setup.

- **Play**: the page it opens on. Choose the look: the textures from a drop-down (Delver's own or one converted
  pack; only one pack can show, so choosing one puts the others away, and HD-Maps goes on only with Delver's
  own textures, which its maps are made for), and the HD config that comes with them each time they are
  chosen ("None" keeps whatever is set). Tick the other mods, the Workshop's included; they are listed in the
  order the game loads them (its own mods folder in name order, then the Workshop), numbered, each with how it
  gets along with the rest: works with the others, shows over an earlier one where both change the same
  pictures, partly hidden by a later one, runs its own code, or its folder is gone.
  It checks the set: two mods that replace the same pictures, a mod in the game's list whose folder is gone,
  mods that run their own code, an Delver HD or loader older than the app's, the HD filter not chosen. What it
  can put right, Play puts right before starting the game (through Steam when the game came from Steam).
  It follows the game as it runs: it knows when Delver isn't showing what is chosen (new code, a pack converted
  again, mods switched while it ran) and offers Restart Delver, which closes the game as its own close button
  would, puts the changes in and starts it again. The look is the exception: choose other textures while
  the game runs and it shows them within a second or two, as it does a slider (Delver HD in the game watches
  the game's list of mods for a converted pack or HD-Maps switched, and has the game load its art again).
  Other mods switched while the game runs wait for the restart, because only art is safe to change under a
  running game. Under the textures, "Convert a Minecraft pack..." goes to the
  Texture packs page. When the app can't find Delver, the main button chooses its folder.
- **HD settings**: Delver HD's strengths, in eleven tabs down the side: Fire and torches, Light, Shadow,
  Enemies, Items and objects, Water, Lava, Walls and floors, Air, Colour and lens, and Sharpness and speed.
  Each tab has headings, and beside each strength three bars say how much it changes the picture: a lot,
  clearly, a little, or hardly at all. That was found by photographing the game with each one at its lowest
  and its highest. Those that hardly show are together at the end of their tab, under **Little or no effect**.
  A strength that can do nothing as the others stand is dimmed and says what it needs (Sway speed, while
  nothing sways). **Simple** shows the ones most worth changing; **Expert** shows them all (at the top right;
  the app remembers which you chose).
  At the top is the **Delver HD effects** switch (off shows Delver as it comes; the mod stays installed) and
  the **config**: a named set of every strength, with a line under it saying what the chosen one is for. The app
  comes with sixteen. By how much they ask of the graphics card: Off (every effect the sliders reach switched off, to
  compare with the game's own look), Handheld, Performance, Balanced and Full (the mod as it comes). Kinds of light:
  Natural, Cinematic, Moody, Subtle and Steady. Looks that show one thing off: Solid (monsters that sway), Comic,
  Papercraft, Noir, Flooded (water) and Infernal (fire and lava). Change the sliders and **Save as new...** keeps
  them as a config of yours, by name, in the app; **Save** keeps further changes in it, **Delete** removes it.
  **Share...** copies a config as one line to paste to someone (or pastes one), and exports or imports a file.
  Your configs are small text files in a "DelverHD presets" folder in your user folder. Which config comes
  with which textures is chosen on the Play page. If Delver HD isn't installed, is older than the app, or the loader is
  missing, the page says so with a button to put it right (restarting the game first if it is running).
  Settings are written into the installed mod's shader files, so they work with or without the loader. With
  the loader, a game that is running picks a change up within a second: keep the app beside the game
  (windowed) and move a slider. Without the loader a change shows the next time the game starts. They are
  also kept in `save\hd-settings.txt` in Delver's folder, so installing the mod again, or a Workshop update,
  doesn't lose them.
- **Texture packs**: pick a Minecraft resource pack (and optionally a second one to fill its gaps), and it is
  converted and written into the game's `mods` folder; the app then offers to show it. "Make maps for Delver's
  own textures" gives the game's own textures relief and shine. Your converted packs are listed with the day
  each was made and which one shows, and each can be deleted; which one shows is chosen on Play.
- **Setup**: the Delver folder (the one that holds delver.jar; the app finds the Steam one itself). Installs the code mod loader into Delver (keeping the untouched jar as `delver.jar.original`),
  installs the Delver HD mod, switches it on in the game's Mods list, and chooses the HD filter with post
  processing on. It says what is and isn't in place, including when a game update has removed the loader.

Build it with `tools\build-app.ps1`; that makes `dist\DelverHD\DelverHD.jar` and `DelverHD.bat`. Those two
files are all a player needs: the jar carries the loader, the mod and the converter, and runs on the Java that
comes with Delver, which the .bat looks for where Steam usually puts the game. None of the game's code or art
is in it.

Close Delver, and anything else that has `delver.jar` open, before installing or removing the loader.

Every job is also a command, which is how the app is tested:

    java -jar DelverHD.jar [--game <folder>] status        (and what Play would put right)
    java -jar DelverHD.jar play                            (puts right what it can, then starts the game)
    java -jar DelverHD.jar install | install-loader | remove-loader | install-mod | remove-mod
    java -jar DelverHD.jar preset low|medium|high
    java -jar DelverHD.jar set c_mist=0.2 c_wet=0
    java -jar DelverHD.jar convert <pack> [<fallback pack>] [--name <mod name>] [--size <pixels>]

## Code mods (a loader)

Delver 1.08 only loads data, art and shaders from mods, but it still has the hook its own switched-off script
loader used. `tools\install-loader.ps1` adds two small classes to `delver.jar` (source in `tools\modloader\src`)
and makes one the game's starting point; it fills that hook in and starts the game as usual. No class of the
game is changed, and the untouched jar is kept beside it as `delver.jar.original`.

```powershell
.\tools\install-loader.ps1
```

```powershell
.\tools\install-loader.ps1 -Uninstall
```

With the loader in, every enabled mod's `java` folder is put on the game's class path, so its classes can be
named in `entities.dat` and the like, and each class listed in `java\main.txt` is created and run at start-up.
`modloader-log.txt` beside the game says what was loaded.

- Code mods are not sandboxed. This includes subscribed Workshop mods that have a `java` folder: only enable
  mods you trust.
- Steam's "verify integrity of game files" removes the loader; run the script again.
- It is not ZephaniahNoah's Delver ModLoader or the Zila Script Loader, and mods that rely on those loaders'
  own events won't get them. The published source of Delver ModLoader replaces the game's `Level` class with
  one that doesn't match 1.08, which is why this one changes no game classes.

Delver HD's code half (`mods\HDDelver\src`, built by `tools\build-hd.ps1 -Install`) is the first user of it.
