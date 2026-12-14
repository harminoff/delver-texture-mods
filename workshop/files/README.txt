Delver HD
=========

Light, shadow, water, lava and solid things for Delver, made with shaders and a little code.

WHAT'S NEW (December 13, 2026)

- Every setting can be changed in the game: the Delver HD button in the main menu or the pause menu, or
  Tab while you play. Tab again goes back to play, so you can change something, look, and change it again.
- Presets (the app's configs) there too: choose, save, delete, copy to share and paste. Reset all puts
  every setting back as the mod comes.
- The textures (Delver's own or a converted pack) can be chosen in the game, and change at once.

The full list is in CHANGELOG.txt.

TWO WAYS TO USE IT

1. Shaders only (nothing else to do)
   In Delver: Options > Graphics > Post Filter: HD.
   You get the HD filter, the water, the lava and the lighting the shaders do on their own.

2. Everything (recommended): one line in Steam, once
   In Steam: right-click Delver > Properties > General > Launch Options, and paste the line from the
   Workshop page, which is this:

     "C:\Program Files (x86)\Steam\steamapps\common\Delver\jre-x64-windows\bin\javaw.exe" -jar "C:\Program Files (x86)\Steam\steamapps\workshop\content\249630\3848328436\DelverHD\DelverHD.jar" launch %command%

   That is for Steam's usual folder. If Delver is in another Steam library (say D:\SteamLibrary), put
   that folder in place of C:\Program Files (x86)\Steam, in both places, and keep the quotes.

   From then on, each time you start Delver from Steam, Delver HD checks, in a moment, that it is set up:
   it puts in the code mod loader it needs (and again after a Delver update takes it out), chooses the
   HD filter, and puts back your settings (a Workshop update puts the mod's files back as they ship).
   Then it starts the game. The first time, it also adds "Delver HD" to your Start menu.

SETTINGS

In the game (with way 2 above): the Delver HD button in the main menu or the pause menu, or Tab while you
play, opens a window with every setting, the presets and the textures. It works with the mouse, the keys or
a controller. Tab closes it again and goes straight back to play; it opens again where you left it. If Tab
is one of your keys in the game's options, F7 does this instead. F8 switches Delver HD off and on, to
compare.

"Delver HD" in the Start menu (or "Delver HD settings.bat" in this item's DelverHD folder) opens the
DelverHD app: Delver HD's strengths (with configs you can save and share), Minecraft texture packs made
into Delver ones, and the setup. Changes show in a running game within a second.

WHAT THE SETUP CHANGES

The code half of Delver HD is Java, which Delver only runs with a code mod loader. The loader is two small
files added to delver.jar; the untouched jar is kept beside it as delver.jar.original. With it in, any mod
you switch on that has a "java" folder runs code with the same access to your PC as the game: switch on
only mods you trust. To undo it: the app's Setup page > Remove the loader, and take the line out of
Delver's launch options.

Your settings are kept in Delver's save folder (save\hd-settings.txt). What the launch did last time is
in save\hd-launch.txt.
