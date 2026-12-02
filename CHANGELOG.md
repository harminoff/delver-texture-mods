# Delver HD changelog

What changed in each Steam Workshop upload of Delver HD
([item 3848328436](https://steamcommunity.com/sharedfiles/filedetails/?id=3848328436)). The newest is first.
`workshop/changenotes.txt` holds the newest entry formatted for Steam's change notes.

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
