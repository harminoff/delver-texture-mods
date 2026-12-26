# Delver HD changelog

What changed in each Steam Workshop upload of Delver HD
([item 3848328436](https://steamcommunity.com/sharedfiles/filedetails/?id=3848328436)). The newest is first.
`workshop/changenotes.txt` holds the newest entry formatted for Steam's change notes.

## December 26, 2026

Everything is in the game now. The separate DelverHD app is gone, new players need no launch options, and all of it works
with a controller.

**Already set up? Do nothing.** The launch line goes on working, and settings, presets and converted packs are kept. The
tools below need [Harminoff's Mod Loader](https://steamcommunity.com/sharedfiles/filedetails/?id=3863781492) from the
Workshop. Without it Delver HD runs as before, and its window says where to get them. Anyone who unsubscribes from Delver
HD must take its line out of Delver's launch options first, or Delver will not start.

### The tools

Under Tools in the Delver HD window, and behind the main menu's Mod Tools button.

- **Minecraft texture packs** are converted in the game: the pack, a second one to fill gaps, a name and the size. The
  game goes on meanwhile. The new pack can be used as the Look at once, and your packs are listed, to use or delete.
- **Maps for textures**, for Delver's own art and for Doom Delver's imported maps. The Doom ones are made by themselves a
  few seconds after an import.
- **Presets for looks:** the preset that comes on with each look, and presets sent to you as a file.
- **Other mods:** on or off, and whether each gets along with Delver HD.

### Starting

- **No launch options for new players:** Harminoff's Mod Loader is set up once, for all our mods.
- **The HD filter is chosen once**, the first time. A player who then chooses another keeps it.
- **On a Steam Deck** the first start uses the Handheld preset, if no settings have been chosen yet.
- With two copies of Delver HD on, one is switched off.
- The old launch line only makes sure a loader is in and starts the game. It leaves `delver.jar` alone where Harminoff's
  Mod Loader is in, and takes the old app's "Delver HD" out of the Start menu.

### The Delver HD window

- **Controller:** B goes back a page, instead of closing the window from any page.
- The shaders have been checked with Mesa, the graphics drivers a Steam Deck uses. They have not been tried on a real one.

## December 18, 2026

Open land under the sky looks right again, the picture is quicker to draw, and the Delver HD buttons sit tidily beside
other mods' on the game's menus.

- **Open land under the sky is no longer washed out.** An outdoor land (such as Delver: Expeditions') looked far brighter
  with Delver HD than without it: the sky's light was spread as if each open square were a lamp, and the filter's lift for
  torchlit halls was used under the open sky too. Both are put right; dungeons look as they did. New setting, on the
  Picture tab: Softer under the open sky (off for the old look).
- **Quicker to draw.** The filter is worked out at the window's size rather than a bigger one, and haze, mist and the light
  passed between surfaces at half size (new setting, on the Picture tab: Soft light at half size). Monsters, plants and
  items no longer send their models to the graphics card every frame. In one town outdoors on an RTX 3080 that went from
  64 to 81 frames a second.
- **The pause menu keeps Quit at the bottom.** The Delver HD button goes just above Quit, so Quit stays last with other
  mods' buttons there too.
- **The main menu's Delver HD button stays with the others.** Where the row of buttons has no room for it (with Delver
  Multiplayer's button there too), it says "HD", or stands at the row's left-hand end, instead of jumping to the corner.

## December 17, 2026

Lava and falling water are made anew. Lava is thick plates of rock afloat on glowing liquid, its falls pour in ropes
with crust carried down in them, and waterfalls bend over the lip and fall clear of the rock.

### Lava

- **A crust with thickness.** The plates are slabs of grey rock that stand up from the liquid, each to its own height, and
  hide the gaps behind them as you move. They drift, crack and tear open, hottest along the middle of a gap.
- **Lava falls** pour over the lip in round ropes and quicken, with scraps of the pool's crust riding down in them. Further
  down a tall fall the skin sets into dark plates.
- **Where a fall lands** the lava folds into glowing ropes that are carried out across the pool, and gobs are thrown up.
- **Bubbles** well up under the crust, tear it open and burst.
- **New settings**, on the Lava tab: Heat of lava, and Thickness of lava's crust.

### Waterfalls

- **A sheet of their own.** The water bends over the lip, falls in a curve clear of the rock and parts into strands, with dark
  wet rock behind them. The pool mirrors it.
- **Where they land** white water piles up and wells in boils, and a lace of foam is carried out across the pool, with a ragged
  crown of splash and mist over it.
- **New settings**, on the Water tab: Depth of waterfalls (0 is the flat fall of before) and Speed of waterfalls.

Your settings and saved configs are kept. The new waterfalls and the thickness of the crust need the code half, which the Steam
launch line sets up.

## December 13, 2026

Every Delver HD setting can be changed in the game. A **Delver HD** button in the main menu and the pause menu
opens a window with all of them, and **Tab** opens and closes it while you play: change something, look, and
change it again.

### Settings in the game

- **The Delver HD window.** The same settings as the app's HD settings page, in the same tabs, Simple or
  Expert: sliders and tick boxes, each with a line at the foot saying what it does. It works with the mouse,
  the keys or a controller, and fits the screen at every UI size.
- **Tab** opens it from play, the pause menu or the main menu, and closes it again straight back to play. It
  opens where you left it: the same page, tab and place in the list. If Tab is one of your keys in the game's
  options, F7 does this instead.
- **Presets.** Choose one of the sixteen the mod comes with, save your own, delete them, copy one to share as a
  line of text, or paste one. They are the app's configs, so one saved in either shows in both. **Reset all**
  puts every setting back as the mod comes, once you press **Sure?**.
- **Look.** Choose Delver's own textures or a converted pack. In a game it changes at once.
- **The game's own look (F8)** as a tick box, to compare.
- **No freeze scare.** Each change rebuilds the picture, which stops the game for about half a second. The
  window says "Applying the change..." (or "Loading the new look...") until it is done.
- **Long hints** come in pages marked (1/2), (2/2), which turn by themselves, or at a click on the hint, or
  with the controller's map or shoulder buttons.

The window comes with the code half, which the Steam launch line sets up. With the HD filter alone, the
DelverHD app still changes every setting. Installing, converting texture packs, making texture maps and
switching your other mods stay in the app. Your settings and saved configs are kept.

## December 11, 2026

Delver HD works under Delver Diorama's view from above: torches, flames, lights and the other effects made
near you show there as they do in first person.

### Fixes

- **Effects in a view from above.** Delver Diorama looks down on the level from twenty to fifty tiles off, and
  Delver HD counted what is near you from the camera. So living flames, the light of torches and moving lights,
  grass, smoke, chips off walls and solid shots were left out, or only showed close to the middle of the
  picture. Near is now counted from the place the view looks at.
- **Shadows and mist from far overhead.** Shadows lifted off the floor they fall on, and mist was worked out
  wrongly, with the camera that far above the level. Both are sized for it now.

First-person play is unchanged. Your settings and saved configs are kept.

## December 8, 2026

Enemies are solid. Everything that burns has living flames, explosions are balls of fire, and shots knock
chips off the walls. Water mirrors fire, magic and what you hold. Light carries round corners and glows by how
bright it is. There are seven new configs, and the settings page is in eleven tabs that say how much each
setting does.

### Enemies

- **Solid enemies.** Each is a solid figure built from its own pictures, one for every step of a walk or an
  attack, turned a little so that a side always shows. They can sway as well, in time with their steps (off as
  the mod comes). "Solid enemies" off brings back the game's flat pictures.
- **They burst into blocks.** A solid enemy breaks up into the blocks it was made of as it dies.
- **Looks for enemies.** Backlight, cel shading with an ink line, comic dots, richer colour, paper cut-outs and
  card standees. All off as the mod comes, and on enemies only.

### Fire and hits

- **Living flames on everything that burns.** Burning enemies, doors and crates, braziers, camp fires and you
  yourself, each in its fire's own colour. A hit with an enchanted weapon flares in the weapon's colour.
- **Explosions are balls of fire.** Bombs and fire wands, in place of the flat picture.
- **Torches.** A flame is the size of its picture; some were drawn nearly twice too big. The flat red puffs
  beside a torch are now licks of flame off its top. Torch brightness and the glow round flames have settings.
- **Chips off walls.** A shot, bolt, bomb or arrow throws small blocks out of the wall, floor or ceiling it
  hits. They are only seen: the level and your save stay as they are.
- **Broken bits in the right colours.** What a weapon knocks off takes the colour of what it struck, in place of
  the same pale bits off everything.

### Water

- **Fire and magic in the water.** Flames, bolts, beams and explosions show in water, wet floors and ice.
- **What you hold** is mirrored too, and so are torches with their sticks, pots and other solid things.
- **Reflections from the map.** A reflection that leaves the screen is followed through the level's map to the
  wall or ceiling it meets. Looking down into a pool no longer shows a smear of the room at the screen's edge.
- **No lines between tiles** of water, and fog fades where it meets the water.

### Light and walls

- **Light brighter than full.** The picture keeps light past full white, so a torch's flame, lava and lit stone
  no longer end up the same white, and the glow round them grows with how bright they really are.
- **Light carried across the level.** Light thrown back by lit stone carries a few tiles through the level,
  round corners and down passages but never through a wall: a lit room spills into the hall beside it and
  lava reddens the walls round it.
- **Shade in closed-in places.** Corridors, alcoves, dead ends, small rooms and places under a low roof are
  darker than open halls. Torches still light their corridors.
- **Raised stone has solid sides.** The depth in walls and floors was drawn in thin layers, seen as stripes from
  the side. Each raised pixel now has a clean side, lit by the way it faces.

### Smoothness and speed

- **Smooth edges over frames.** Each frame is drawn a fraction of a pixel aside from the last and blended
  with the frames before: edges, mortar lines and far floors stop stepping and crawling. Textures come out a
  little softer. Needs OpenGL 4.1; on an older driver it stays off.
- **FSR upscale.** With the picture size set below 1, the smaller picture is drawn up to the window with
  AMD's FidelityFX Super Resolution 1 and sharpened, in place of a plain stretch.

### The app and the keys

- **Settings in eleven tabs**, down the side, with headings in each. Three bars beside a setting say how much it
  changes the picture. The ones that hardly show are together at the end of their tab, and one that can do
  nothing as the others stand is dimmed and says what it needs.
- **Seven new configs.** Solid, Comic, Papercraft, Noir, Flooded and Infernal are whole looks; Handheld is the
  lightest, for a handheld or an old laptop. Balanced now has the full look at the window's own size, which is
  much quicker than Full. The app says what the chosen config is for.
- **F8** in the game switches between Delver HD and the game as it comes, and back.

### Fixes

- **Hard texture pixels are hard.** With "Smooth texture pixels" at 0, and in the Off config, stone was blurred
  with red seams.
- **Settings changed in a running game** reach see-through surfaces at once, not at the next start.

Your settings and saved configs are kept. New effects come on as the mod comes; each has a setting in the app,
and the Off config switches them off.

## December 4, 2026

More of the dungeon answers to what is in it: water wets the stone beside it and lights the walls over it,
torches leave soot, broken things fly apart as solid bits. The look can be changed while the game runs, and
converted Minecraft texture packs come out at Delver's sizes more exactly, with the right pictures.

### New effects

- **Wet stone beside water.** Stone at the water's edge is darker, glossy, and mirrors the room.
- **Light off water.** Walls and ceilings close over water catch its rippling light.
- **Drips.** Under a roof, a drop falls into water near you now and then and rings it.
- **Soot over flames.** A torch blackens the wall over it and the ceiling above.
- **Worn stone.** Walls and floors vary a little in brightness and warmth from patch to patch, so one
  texture over a whole room looks less the same everywhere.
- **Solid broken bits.** The bits that fly off a broken barrel, crate or pot, and the halves of a snapped
  arrow, are solid: they tumble as they fly and lie flat where they land.
- **Vanishing monsters burst.** A monster the game gives no death, which would only vanish, bursts into
  chunks of its own picture; a ghost goes up in a drift of glowing motes.
- **Tone of the place.** Each place's shade leans to the colour of its own fog (red in the dungeon, green in
  the caves, violet among the undead), so every area, and other mods' levels, get a grade of their own.
- **Eyes in the dark.** Where there is little light about you, the darkest parts of the picture lose their
  colour and lean blue.
- **Highlights the size of the flame.** A torch close to a glossy surface makes a highlight as wide as its
  flame, in place of a pinprick.

Each has a setting in the DelverHD app, and 0 switches it off.

### Comfort and speed

- **Brighter darks.** Lifts the darkest half of the picture and leaves the light as it is: for a dim screen
  or tired eyes. Off as the mod comes.
- **Colour-blind aid.** For red-weak, green-weak or blue-weak eyes: the differences those eyes miss are moved
  into colours they see. Off as the mod comes.
- **Steady config.** A new config in the app that holds wavering air and light, streaking and soft distance
  still.
- **Size of the picture drawn.** The game draws its picture bigger than the window, often over twice the
  pixels. The new setting draws exactly the window's pixels instead, much quicker on a weak graphics card;
  the Performance config uses it.

### Fixes

- **Wands and guns fire from the hand.** With solid held items on, a wand could cast from where it was
  picked up, or from the corner of the map: the charge was used and nothing was seen.
- **Shade stays put through a swing.** Swinging a weapon, or a shake of the screen, made shade and shadows
  slide over the walls for as long as it lasted.

### Texture packs

- **Ladders, sugar cane, maces and axes** are no longer nonsense in packs that bring their own 3D models.
  Such a pack's texture is made for its model: the model's sides laid out beside each other, or one part of
  the thing (an axe's head, the handle drawn from elsewhere). The converter now reads the pack's model, and
  where the texture is no picture of the thing it takes the next pack's instead, or keeps Delver's own.
  The report names each texture passed over.
- **Arrows and bones** are as long as Delver's. Minecraft draws them from corner to corner of the picture,
  and they came out nearly half as long again. Maces and the smallest swords are a little shorter for the
  same reason.
- **Flower pots** are fitted to Delver's pots; they came out up to a sixth too big.
- **Nothing a pixel over.** A plant, ladder, torch or item made smaller to fit could keep a faint edge that
  the game still counted, and stand a pixel or two bigger than Delver's. A picture is now measured as the
  game measures it.
- **The look changes as the game runs.** Choose other textures on the DelverHD app's Play page and the
  running game shows them within a second or two, as it does a moved slider: no restart. Other mods still
  wait for one.
- **Packs converted before this update keep their old sizes and pictures.** The DelverHD app marks them
  on the Texture packs page ("older converter, convert it again") and says so on Play when one is showing.
  Convert the pack again under the same name to replace it.

### For every game

- **Solid plants and pots** are the size the game draws their pictures. With a soft-edged picture, as many
  texture packs have, they came out bigger: a dead bush in one pack by more than a quarter.

## December 2, 2026

Delver HD now works with **Doom Delver**, the mod that brings Doom's maps, monsters and guns into Delver.
Each mod works alone. With both installed, Delver HD builds on Doom Delver's lighting instead of doubling it.

### With Doom Delver

- **Lighting.** Doom's levels are lit and graded the way Delver HD lights Delver, only a little grimier.
  - Lamps, torches, candles and burning barrels light the room around them.
  - Slime barrels glow green.
  - Shadows fall from real light sources (light panels, lamps, glowing liquids, the sky), not from Doom's
    evenly spread brightness.
- **No doubled lights.** Delver HD takes over Doom Delver's lamp and lava lights, so rooms come out as
  bright as they should, not twice as bright.
- **Glow.** Screens and ceiling light panels glow in their own colour.
- **Relief and shine for Doom's textures.**
  - Bricks, panels and metal stand out, and metal catches the light.
  - Doom's tall wall textures keep their relief inside their own texture.
  - DelverHD makes these maps when the game starts, so newly imported maps get them too.
- **Solid things.** Columns, floor and tech lamps, torches, candles and burning barrels are solid, not flat
  pictures. Lamps stand on the floor, and fires burn as living flames. Candelabras stay still.
- **Slime and blood.** Slime glows from within and bubbles, and blood lies dark, thick and glossy. Both
  were drawn as water or lava before. Turn this off with the new "Slime and blood" setting under Water.
- **Guns.**
  - Shots are visible: a tracer from the muzzle, a muzzle flash, and sparks where the shot hits.
  - A gun in your hand has depth.
  - Guns, wands and bows fire from the hand, not from above your view, when the held weapon is solid.
- **Monsters** catch the light of Doom's lamps, lit from that side.

### For every game

- **Material shine.** Monsters, pickups and Delver HD's own models shine by what they're made of. Steel
  and gold glint where a light catches them; skin, cloth and wood stay mostly matte.
- **Halos off.** The game's own hard-edged halos round torches and lamps are now off by default. Turn them
  back on with "The game's halos round lights".
- **Softer depth of field.** Thin things far away go soft instead of showing as two or three copies.
- **Sparks** settle on the floor instead of hanging in the air.

## November 30, 2026

- The solid held weapon is on by default.
- Applying a config no longer stops at the "Light by texture pixel" setting.

## November 29, 2026

- First upload, then fixes on the same day:
  - Saves no longer pick up the mod's models.
  - There's no crash on changing level.
  - Steam's launch line now uses full paths.
