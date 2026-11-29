# HD Delver: what is still flat

Things the game still draws as flat pictures, in the order they are planned. Monsters, NPCs and corpses are
left flat on purpose for now.

Done: the level, torches, items lying about (decorations count as items), arrows and thrown things, bolts
of magic with their sparks and bursts, beams (lightning), lava and water, pots, urns and spider eggs (barrels and crates were
already models in the game), fires burning on the floor, grass and plants, puffs of dust and smoke.

- [x] **Pots, urns and spider eggs** (the game's breakables drawn as pictures): spun into round shapes from
      their outline, wrapped in their own picture. Barrels and crates were already models.
- [x] **Fires**: the living flames the HD filter draws on torches, a cluster of three tongues to a fire.
- [x] **Grass and plants**: two crossed solid layers of their picture, the same from every side, swaying a
      little; the picture kept beyond 14 tiles. (The bush, a breakable, is still flat.)
- [x] **Spell beams and trails**: the Storm wand's lightning and the Demonhorn Staff's beam (BeamProjectile) drawn
      whole by the filter, crooked and flickering. The streaks behind bolts (SpriteBeam, attached to them) were
      already gone: hiding a bolt hides what is attached to it.
- [x] **The solid held item** (`c_solidHeld`): checked in play with a dagger, sword, mace, hammer, bow, three
      wands, potion, food, scroll, skull, bones, lantern, book, note and arrows, against the game's pictures.
      Fixed on the way: magic items drawn black (now glinting), models losing their texture when a level
      loads, and the lights on the held model. (No empty hand: the game draws nothing when nothing is held.)
- [x] **Dust and smoke puffs**: lumpy balls of smoke drawn by the filter in place of the flat puffs, lit, wearing
      away as the game's do, soft where they meet walls and floors.

Nothing is left on this list but monsters, NPCs and corpses (left flat on purpose), the bush, and the game's
star and square hit flashes (dust_puffs pictures 4 and 5).
