# Delver HD

Light, shadow, water, lava and solid things for [Delver](https://store.steampowered.com/app/249630/Delver/) 1.08, and Minecraft texture
packs made into Delver ones. It works in every level, hand-made or generated.
[On the Steam Workshop](https://steamcommunity.com/sharedfiles/filedetails/?id=3848328436).

![A torchlit room with Delver HD](workshop/screenshots/08-torchlit-room.jpg)

This repository holds two things:

- **Delver HD** (`mods/HDDelver`): shaders, and a "code half" in Java that makes things solid, casts the shadows and has the settings
  window. [Its own README](mods/HDDelver/README.md) describes every effect and setting.
- **mcpack2delver** (`tools/mcpack2delver`): turns a Minecraft Java Edition resource pack into a Delver texture mod.
  [docs/CONVERTER.md](docs/CONVERTER.md) says how it works and what to expect of a pack.

## Playing it

1. Subscribe to [Delver HD](https://steamcommunity.com/sharedfiles/filedetails/?id=3848328436) and to
   [Harminoff's Mod Loader](https://steamcommunity.com/sharedfiles/filedetails/?id=3863781492) on the Steam Workshop.
2. Once, on Windows: in Steam, right-click Delver > Manage > Browse local files. Click `steamapps` in the address bar, open
   `workshop > content > 249630 > 3863781492` and double-click `Install.cmd`.
   Once, on a Steam Deck (made for it, not tried on one yet): the steps are on the loader's page.
3. Press Play in Steam. No launch options are needed.

In the game, **Delver HD** in the main or pause menu (or Tab in play) opens the settings, and F8 switches the mod off and on to compare. Minecraft
packs are converted there too, under **Tools**. Convert packs for your own play: they are their makers' art.

Without the loader you get the shaders alone: choose Options > Graphics > Post Filter: HD.

## Building it

You need Windows, Delver 1.08 and a JDK of 9 or later on the path (22 or later to upload). Scripts look for Delver in `C:\Program Files (x86)\Steam\steamapps\common\Delver`, and take `-GameDir` for anywhere else.

```powershell
.\tools\build-hd.ps1                          # compiles the code half into mods\HDDelver\java
.\tools\check-shaders.ps1                     # compiles every shader as the game does, and names any that fail
.\tools\convert.ps1 C:\path\to\MyPack.zip     # converts a Minecraft pack into out\MC-MyPack (-Install puts it in the game)
.\tools\make-test-copy.ps1 -Loader ..\delver-mod-loader   # a throwaway copy of the game in test\game; build the loader first
.\tools\run-test.ps1 tools                    # plays tests\tools.txt in that copy
```

## Where to read on

| | |
|---|---|
| [AGENTS.md](AGENTS.md) | For whoever changes this code, person or AI agent: how the parts fit, how to test, the rules |
| [mods/HDDelver/README.md](mods/HDDelver/README.md) | Every effect, every setting, the dev tools |
| [docs/CONVERTER.md](docs/CONVERTER.md) | The Minecraft pack converter, and the older loader |
| [docs/todo-2d-to-3d.md](docs/todo-2d-to-3d.md) | What the game still draws flat |
| [workshop/UPLOAD.md](workshop/UPLOAD.md) | Putting a new version on the Workshop |
| [CHANGELOG.md](CHANGELOG.md) | What changed |

## The other Delver mods

| Repository | What it is |
|---|---|
| [delver-mod-loader](https://github.com/harminoff/delver-mod-loader) | Runs code mods, and puts their tools in the game. All the others need it. |
| [delver-multiplayer](https://github.com/harminoff/delver-multiplayer) | Co-op. |
| [doom-delver](https://github.com/harminoff/doom-delver) | Doom maps, converted and played in Delver. |
| [DelverDiorama](https://github.com/harminoff/DelverDiorama) | Delver seen from above, in 2.5D. |
| [delver-floors](https://github.com/harminoff/delver-floors) | Delver: Expeditions: an outdoor adventure, and dungeons of stacked floors. |

## Licence

[MIT](LICENSE): use it, change it and share it, and keep the notice.

The licence covers what was made for this mod, not what is other people's:

- Delver, its art and its data are Priority Interrupt's, also where they show in pictures.
- Some shaders began as others' work, under licences of their own: see [THIRD-PARTY.md](THIRD-PARTY.md).

This is an unofficial fan mod, and needs your own copy of the game. No game code is in here.
