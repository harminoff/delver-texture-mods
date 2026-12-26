;; The players' README.txt, put into the Workshop item by tools\package-workshop.ps1. Lines starting with ";;" are left
;; out, and {LOADER_ID} becomes the Workshop id of Harminoff's Mod Loader. Keep it in step with workshop\description.txt.
Delver HD
=========

Light, shadow, water, lava and solid things for Delver, made with shaders and a little code.

WHAT'S NEW (December 26, 2026)

- Everything is in the game. The separate DelverHD app is gone: converting Minecraft texture packs, maps for textures,
  a preset for each look and your other mods are windows in Delver now, under Tools in the Delver HD window or behind
  the main menu's Mod Tools button. They need Harminoff's Mod Loader.
- No launch options for new players. The old launch line goes on working.
- Better with a controller, and on a Steam Deck it starts with the Handheld preset.

The full list is in CHANGELOG.txt.

SETTING IT UP

Already set up, with Delver HD's line in Delver's launch options? Do nothing: all still works. For the tools,
subscribe to Harminoff's Mod Loader as well.

New here? Once, for all our mods:

1. Subscribe on the Steam Workshop to this mod and to Harminoff's Mod Loader:
   https://steamcommunity.com/sharedfiles/filedetails/?id={LOADER_ID}
2. On Windows: in Steam, right-click Delver > Manage > Browse local files. Click steamapps in the address bar, open
   workshop > content > 249630 > {LOADER_ID} and double-click Install.cmd.
   On a Steam Deck (not tried on a real one yet): in Delver's Properties > Compatibility, force the newest numbered
   Proton. Then, in Desktop Mode, paste this in Konsole:

     bash ~/.local/share/Steam/steamapps/workshop/content/249630/{LOADER_ID}/install.sh

3. Press Play in Steam. No launch options, no other program.

Shaders only, with nothing to install: subscribe to this mod alone and choose Options > Graphics > Post Filter: HD in
Delver. You get the filter, the water, the lava and the lighting the shaders do on their own.

THE OLD LAUNCH LINE

Delver HD was first set up with a line in Delver's launch options that runs DelverHD\DelverHD.jar in this folder. It goes
on working, and that file stays here for it: it makes sure a code mod loader is in, and starts the game. Once you have
run the Install.cmd above you may take the line out; until then leave it, as it is what lets the game run code mods.
What it did last is in save\hd-launch.txt in Delver's folder.

Never unsubscribe with the line still there: Delver would not start from Steam. Take it out first.

IN THE GAME

The Delver HD button in the main menu or the pause menu, or Tab while you play, opens a window with every setting, the
presets and the Look (Delver's own textures, or a converted pack). It works with the mouse, the keys or a controller,
where B goes back a page. Tab closes it and goes straight back to play; it opens again where you left it. If Tab is one
of your keys in the game's options, F7 does this instead. F8 switches Delver HD off and on, to compare.

The tools, under Tools in that window or behind the main menu's Mod Tools button:

- Minecraft texture packs: turns a Minecraft Java Edition resource pack into a Look for Delver, and lists the ones you
  have made, to use or delete.
- Maps for textures: relief and shine for Delver's own textures, and for your imported Doom ones in Doom Delver.
- Presets for looks: the preset that comes with each Look, and presets sent to you as a file.
- Other mods: switches them on and off, and says how each gets along with Delver HD.

Your settings are kept in Delver's save folder (save\hd-settings.txt), so an update of the mod doesn't lose them. Your
own presets are files in the folder "DelverHD presets" in your user folder.

IF SOMETHING IS WRONG

Please send modloader-log.txt from Delver's folder. Code mods are not sandboxed: they run with the same access to your
PC as the game, so switch on only those you trust.

UNINSTALLING

If the old line is in Delver's launch options, take it out BEFORE you unsubscribe. Then unsubscribe. The page of Harminoff's Mod Loader says
how to take the loader out; keep it if you use other mods of ours. If you used the old line, the loader is in delver.jar
as well: right-click Delver > Properties > Installed Files > Verify integrity of game files puts the game's own back.
