# Delver HD changelog

What changed in each Steam Workshop upload of Delver HD
([item 3848328436](https://steamcommunity.com/sharedfiles/filedetails/?id=3848328436)). The newest is first.
`workshop/changenotes.txt` holds the newest entry formatted for Steam's change notes.

## December 3, 2026

Converted Minecraft texture packs come out at Delver's sizes more exactly, and with the right pictures.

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
