# Putting HD Delver on the Steam Workshop

Uploading is done by hand, from Delver's editor, with your own Steam account. Nothing here uploads anything.

## Make the upload folder

```powershell
.\tools\package-workshop.ps1
```

It builds the mod and the DelverHD app, writes `dist\Workshop\HDDelver` (the mod as the app carries it, no
source; `modPreview.png`; the players' `README.txt`; a `DelverHD` folder with the app and `HD Delver
settings.bat`), and checks it: everything there, no source, the shaders build. Commit first, so the upload
is what's committed (it warns if not).

## Upload

1. Start **DelvEdit** (`DelvEdit.exe` in Delver's folder) with Steam running.
2. **File > Upload Mod to Workshop**.
3. **Pick Mod Folder**: `dist\Workshop\HDDelver`.
4. **Title**: `HD Delver`.
5. **Preview Image > Choose Image**: `dist\Workshop\HDDelver\modPreview.png`.
6. **Create New Mod** the first time, **Update Mod** after that.
7. If it says you need to accept the Steam Workshop agreement, do that on Steam's page and try again.

The first upload writes `modInfo.json` into `dist\Workshop\HDDelver` with the item's id. Copy it to
`mods\HDDelver\modInfo.json` and commit it, so later uploads update the same item (the script carries it over
until you do).

## On the item's Steam page

1. **Visibility: Hidden** at first, to test it as a subscriber before anyone else sees it.
2. **Description**: paste `workshop\description.txt`, with `ITEMID` replaced by the item's id (the number in
   the page's address). Also put the id into `workshop\files\README.txt` the same way.
3. Screenshots: torchlight and shadows, water, lava, solid torches and items, the settings app.

## Test it as a subscriber (item hidden)

1. Move the local copy out of the way: rename `<Delver>\mods\HDDelver` (or let the setup switch it off,
   which it does).
2. Subscribe to your own item.
3. **Shaders only**: start Delver, Options > Graphics > Post Filter: HD. Check the filter, water and lava.
4. **Everything**: Steam > Delver > Properties > Launch Options: the line from the description, with the id.
   Start Delver from Steam.
   - It starts as usual, with no window in between.
   - `save\hd-launch.txt` says the loader is installed, "HD Delver mod: from the Steam Workshop", switched
     on, and the HD filter chosen.
   - `modloader-log.txt` says it loaded code from the Workshop folder (`...\workshop\content\249630\<id>\java`).
   - In game: solid torches and items, the HD settings changing live.
   - The Start menu has **HD Delver**, and it opens the app on this game.
5. **After an update**: change a setting in the app, upload an update (Update Mod), let Steam update the item,
   start Delver: the setting is still as you set it.
6. **After a Delver update** (or Steam's "verify integrity"), which takes the loader out: start Delver from
   Steam; the setup puts it back.
7. Things only ever tested with a stand-in Steam library, so worth a look here: that Steam starts the launch
   option from Delver's folder (the line's paths are relative to it), that it takes the `.jar` and `.bat` in
   the item, and that Windows doesn't block the batch file.

What was tested before upload, with a stand-in library (`steamapps\common\Delver` and
`steamapps\workshop\content\249630\9999`): from the game's untouched jar, the launch line put the loader in,
chose the HD filter, switched the mods folder's copy off, wrote the saved settings into the Workshop copy,
and started the game; the mod put saved settings back into its shaders as the game started.

## Updating later

1. Commit, then `.\tools\package-workshop.ps1`.
2. DelvEdit > Upload Mod to Workshop > pick `dist\Workshop\HDDelver` > **Update Mod**.
3. Players need do nothing: their next start from Steam picks it up.
