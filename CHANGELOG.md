# Delver HD changelog

What changed in each Steam Workshop upload of Delver HD
([item 3848328436](https://steamcommunity.com/sharedfiles/filedetails/?id=3848328436)). The newest is first.
`workshop/changenotes.txt` holds the newest entry formatted for Steam's change notes.

## December 4, 2026 (second update)

Light behaves more like light: bright things are kept brighter than white and glow by how bright they are,
light carries round corners, closed-in places are darker, and reflections no longer smear or vanish at the
edge of the screen. Edges are smoothed over frames, and a smaller picture is drawn up to the window with
AMD's FSR 1.

### Light

- **Light brighter than full.** The picture the game draws keeps light past full white, so a torch's flame,
  lava and lit stone no longer end up the same white, and the glow round them grows with how bright they
  really are. Lava, flames and glowing textures are drawn brighter than their pictures, and the living
  flames on torches and fires add to the glow. Toned down to the screen at the very end.
- **Light carried across the level.** Light thrown back by lit stone carries a few tiles through the level,
  round corners and down passages but never through a wall: a lit room spills into the hall beside it and
  lava reddens the walls round it. Works from the level's map, so it is there when its source is off screen.
- **Shade in closed-in places.** Corridors, alcoves, dead ends, small rooms and places under a low roof are
  darker than open halls, from the level's map. Torches still light their corridors.
- **Reflections from the map.** A reflection in water or a wet floor that leaves the screen is followed
  through the level's map to the wall or ceiling it meets, and drawn in that surface's colour and light.
  Looking down into a pool no longer shows a smear of the room at the screen's edge.

### Smoothness and speed

- **Smooth edges over frames.** Each frame is drawn a fraction of a pixel aside from the last and blended
  with the frames before, where the same place was seen: edges, mortar lines and far floors stop stepping
  and crawling. Textures come out a little softer. Needs OpenGL 4.1; on an older driver it stays off.
- **FSR upscale.** With the picture size set below 1, the smaller picture is drawn up to the window with
  AMD's FidelityFX Super Resolution 1 and sharpened, in place of a plain stretch: edges stay as clean as at
  full size.

Each has a setting in the DelverHD app (Picture, Lighting and shadows, and Water tabs), and the Off config
switches them all off.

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
