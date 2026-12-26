# Putting Delver HD on the Steam Workshop

Uploading is done with your own Steam account: by the script below, or by hand from Delver's editor.

## Harminoff's Mod Loader

The page and the players' README send players to the loader's item, by its Workshop id. The number, and nothing else, is in
`workshop\loader-id.txt`: the scripts put it in place of `{LOADER_ID}` in the description, the change notes and
`README.txt`. While that file is empty the package can be made for trying (it warns), and `upload-workshop.ps1` refuses to
upload. Lines that start with `;;` in those texts are notes for whoever edits them, and are not sent.

After the upload, list the loader as a required item of this one, with `tools\set-required.ps1` of the loader's repository.

`DelverHD\DelverHD.jar` stays in the item for good, at that place: the launch options of everyone set up before the loader
name it, and without it their Delver does not start. The package script fails when it is not there.

## With the script

Steam must be running and signed in. The script asks for no name or password: Steam itself uploads, as the
account signed in there.

```powershell
.\tools\upload-workshop.ps1 -Check
```

uploads nothing: it says what would be sent, what Steam has for the item now and whether it is yours.

```powershell
.\tools\upload-workshop.ps1
```

makes the upload folder (`tools\package-workshop.ps1`, with its checks) and uploads it to the item in
`mods\HDDelver\modInfo.json`, with `workshop\changenotes.txt` as the change notes and
`workshop\description.txt` as the description. Add the update to `CHANGELOG.md` and rewrite
`workshop\changenotes.txt` first, and commit. `-Visibility public` (or `friends`, `private`) changes who sees
the item; without it that stays as it is. `-NoDescription` leaves the description on Steam alone.
`-Screenshots` replaces the item's screenshots with the pictures in `workshop\screenshots`, in the order of
their names (those whose names start with `alt-` are left out); without it they are left alone.
Steam takes no picture of a megabyte or more, so a bigger one goes up as a JPEG made from it; the files here
stay as they are.

`-PageOnly` leaves the mod's files and its change notes as they are and only changes the page, with what else is
given: `-PageOnly -Visibility public` shows the item to everyone, `-PageOnly -Screenshots` replaces its
screenshots.

A YouTube video goes on the page from `workshop\video.txt`, which holds its id (the part after `v=` or
`shorts/` in its address). It is added once, by any upload or `-PageOnly`, and kept when the screenshots are
replaced.

It needs a JDK of version 22 or newer on the path (`java` and `javac`).

The rest of this page is the same by hand.

## Make the upload folder

```powershell
.\tools\package-workshop.ps1
```

It builds the mod and the launcher, writes `dist\Workshop\HDDelver` (the mod with no source; `modPreview.png`; the
players' `README.txt`; the changelog; `DelverHD\DelverHD.jar`), and checks it: everything there, no source, none of Mod
Tools' own classes, the shaders build. Commit first, so the upload
is what's committed (it warns if not).

## Upload

1. **Close Delver** (and anything else that started the game's Steam library, such as a test run), then start
   **DelvEdit** (`DelvEdit.exe` in Delver's folder) with Steam running. DelvEdit only shows its Mods menu when
   it can reach Steam, and it can't while the game has Steam's library file open.
2. **Mods > Upload Mod to Workshop**.
3. **Pick Mod Folder**: `dist\Workshop\HDDelver`.
4. **Title**: `Delver HD`.
5. **Preview Image > Choose Image**: `dist\Workshop\HDDelver\modPreview.png`.
6. **Create New Mod** the first time, **Update Mod** after that.
7. If it says you need to accept the Steam Workshop agreement, do that on Steam's page and try again.

The first upload writes `modInfo.json` into `dist\Workshop\HDDelver` with the item's id. Copy it to
`mods\HDDelver\modInfo.json` and commit it, so later uploads update the same item (the script carries it over
until you do).

## On the item's Steam page

1. **Visibility: Hidden** at first, to test it as a subscriber before anyone else sees it.
2. **Description** (Edit title & description): paste `workshop\description.txt` without the lines that start with `;;`,
   and with the number in `workshop\loader-id.txt` in place of each `{LOADER_ID}`.
3. **Add/edit images & videos** > upload the files in `workshop\screenshots`, in their numbered order: eight
   1080p shots from real levels (lightning over water, lava falls, a lava pool, two water rooms, torches and
   pots), four of the settings window in the game (the pause menu, its first page, the Fire and torches page
   and Presets, with Delver's own textures), then four of the tools in the game (the Tools list, a
   Minecraft pack ready to convert, the pack once made, and the other mods). `alt-preview-lava.png` is a second choice of preview image.
   The preview (the square image with the title) is `mods\HDDelver\modPreview.png`, which DelvEdit uploads.

## Test it as a subscriber (item hidden)

1. Move the local copy out of the way: rename `<Delver>\mods\HDDelver` (with both on, the mod switches one off from the
   next start).
2. Subscribe to the item.
3. **Shaders only**: start Delver, Options > Graphics > Post Filter: HD. Check the filter, water and lava.
4. **A new player**: subscribe to Harminoff's Mod Loader, run its `Install.cmd`, and take any line out of Delver's launch
   options. Start Delver from Steam.
   - `modloader-log.txt` says it loaded code from the Workshop folder (`...\workshop\content\249630\3848328436\java`).
   - The HD filter is chosen, and the settings are the Full preset.
   - The main menu has **Mod Tools** and **Delver HD**, and the tools open from both.
5. **A player set up before**: Steam > Delver > Properties > Launch Options, with the old line:

       "C:\Program Files (x86)\Steam\steamapps\common\Delver\jre-x64-windows\bin\javaw.exe" -jar "C:\Program Files (x86)\Steam\steamapps\workshop\content\249630\3848328436\DelverHD\DelverHD.jar" launch %command%

   It starts as usual, with no window in between, and `save\hd-launch.txt` says which loader is in.
6. **After an update**: change a setting, upload an update, let Steam update the item, start Delver: the setting is still as
   you set it.
7. **After a Delver update** (or Steam's "verify integrity"): with Harminoff's Mod Loader nothing need be done; with the old
   line alone, the next start puts the older loader back.

The old line's paths are whole, not relative to Delver's folder: Steam starts the first word as Windows does, from Steam's
own folder, so a relative one fails with "The system cannot find the path specified".

## Updating later

1. Add the update at the top of `CHANGELOG.md` and write it for Steam in `workshop\changenotes.txt`. Commit,
   then run `.\tools\package-workshop.ps1`. The package includes the changelog as `CHANGELOG.txt`.
2. DelvEdit > Mods > Upload Mod to Workshop > pick `dist\Workshop\HDDelver` > **Update Mod**.
3. On the item's **Change Notes** page, edit the new entry ("Mod Changed!") and paste in
   `workshop\changenotes.txt`. If `workshop\description.txt` changed, paste it as the description too.
4. Players need do nothing: their next start from Steam picks it up.
