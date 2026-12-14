# Putting Delver HD on the Steam Workshop

Uploading is done with your own Steam account: by the script below, or by hand from Delver's editor.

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

It builds the mod and the DelverHD app, writes `dist\Workshop\HDDelver` (the mod as the app carries it, no
source; `modPreview.png`; the players' `README.txt`; a `DelverHD` folder with the app and `Delver HD
settings.bat`), and checks it: everything there, no source, the shaders build. Commit first, so the upload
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
2. **Description** (Edit title & description): paste all of `workshop\description.txt` (the id 3848328436 is
   already in it).
3. **Add/edit images & videos** > upload the files in `workshop\screenshots`, in their numbered order: eight
   1080p shots from real levels (lightning over water, lava falls, a lava pool, two water rooms, torches and
   pots), four of the settings window in the game (the pause menu, its first page, the Fire and torches page
   and Presets, in the Camp with Delver's own textures), then four of the settings app. `alt-preview-lava.png` is a second choice of preview image.
   The preview (the square image with the title) is `mods\HDDelver\modPreview.png`, which DelvEdit uploads.

## Test it as a subscriber (item hidden)

1. Move the local copy out of the way: rename `<Delver>\mods\HDDelver` (or let the setup switch it off,
   which it does).
2. Subscribe to your own item.
3. **Shaders only**: start Delver, Options > Graphics > Post Filter: HD. Check the filter, water and lava.
4. **Everything**: Steam > Delver > Properties > Launch Options: the line from the description, with the id.
   Start Delver from Steam.
   - It starts as usual, with no window in between.
   - `save\hd-launch.txt` says the loader is installed, "Delver HD mod: from the Steam Workshop", switched
     on, and the HD filter chosen.
   - `modloader-log.txt` says it loaded code from the Workshop folder (`...\workshop\content\249630\<id>\java`).
   - In game: solid torches and items, the HD settings changing live.
   - The Start menu has **Delver HD**, and it opens the app on this game.
5. **After an update**: change a setting in the app, upload an update (Update Mod), let Steam update the item,
   start Delver: the setting is still as you set it.
6. **After a Delver update** (or Steam's "verify integrity"), which takes the loader out: start Delver from
   Steam; the setup puts it back.
7. The launch line's paths are whole, not relative to Delver's folder: Steam starts the first word as
   Windows does, from Steam's own folder, so a relative one fails with "The system cannot find the path
   specified" (found in the first real test). Worth a look: that Windows doesn't block the batch file.

What was tested before upload, with a stand-in library (`steamapps\common\Delver` and
`steamapps\workshop\content\249630\9999`): from the game's untouched jar, the launch line put the loader in,
chose the HD filter, switched the mods folder's copy off, wrote the saved settings into the Workshop copy,
and started the game; the mod put saved settings back into its shaders as the game started.

## Updating later

1. Add the update at the top of `CHANGELOG.md` and write it for Steam in `workshop\changenotes.txt`. Commit,
   then run `.\tools\package-workshop.ps1`. The package includes the changelog as `CHANGELOG.txt`.
2. DelvEdit > Mods > Upload Mod to Workshop > pick `dist\Workshop\HDDelver` > **Update Mod**.
3. On the item's **Change Notes** page, edit the new entry ("Mod Changed!") and paste in
   `workshop\changenotes.txt`. If `workshop\description.txt` changed, paste it as the description too.
4. Players need do nothing: their next start from Steam picks it up.
