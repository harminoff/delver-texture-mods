# How Doom wall and flat textures flow through Delver, Doom Delver and Delver HD (local code)

Sources are local files, cited as `path:line`. Short names used below:
- DEC = `C:\Programming\Repos\Doom Delver\reference\delver-decompiled\com\interrupt\dungeoneer\gfx\` (decompiled game, source of truth)
- ENG = `C:\Programming\Repos\Doom Delver\reference\delverengine\core\src\main\java\com\interrupt\dungeoneer\gfx\` (open engine source; matches DEC on every point checked)
- DD = `C:\Programming\Repos\Doom Delver\.claude\worktrees\hd-crossover\tools\wad2delver\src\doomdelver\wad2delver\`
- HD = `C:\Programming\Repos\Delver Texture Mods\.claude\worktrees\doom-crossover\` (commit 5a87cd4)
- MM = `C:\Program Files (x86)\Steam\steamapps\common\Delver\mods\DoomDelver-MyMaps\` (inspected read-only with Python/PIL)

## 1. Delver: what rowScale does, how cell UVs are made, how walls and floors map a cell

### Takeaway
Every walltextures.dat sheet is loaded as a "repeating atlas": the sheet is cut into cells `spriteSize = width/columns` wide and `spriteSize*rowScale` tall and re-laid as ONE horizontal row (a strip one cell tall), with Repeat wrap. On walls, V advances 1/(rowScale*scale) per world unit, so a rowScale-2 cell (64x128 px) covers exactly 1 tile wide by 2 tiles high: texels stay square in the world (64 px per tile both ways), and the cell repeats vertically every 2 tiles, anchored to absolute world height, not to the wall's floor or ceiling.

### Cited Findings
- All walltextures.dat atlases are flagged `isRepeatingAtlas = true` and cached as repeating atlases — ENG `GlRenderer.java:272-277`. Repeating atlases load via `loadRepeating()` — DEC `TextureAtlas.java:241-249`.
- rowScale is documented as "Height to width ratio of sprite" — ENG `TextureAtlas.java:26-27`. Default 1 — DEC `TextureAtlas.java:21`.
- `loadRepeating()`: `spriteSize = pixmap.getWidth() / columns`; rowScale < 1 is forced to 1; `spriteVerticalSize = spriteSize * rowScale`; `atlasHeight = height / spriteVerticalSize`; a new pixmap `spriteSize * nextPow2(columns*atlasHeight)` wide and `spriteVerticalSize` tall is made and every cell is copied left-to-right, row-major, into it — DEC `TextureAtlas.java:139-157` (ENG `TextureAtlas.java:145-165`).
- The strip texture gets `TextureWrap.Repeat` on both axes; Linear filter only if the atlas asks — DEC `TextureAtlas.java:159-163`.
- Each cell's region is `TextureRegion(texture, i*spriteSize, 0, spriteSize, spriteVerticalSize)` (so V spans the full 0..1 of the strip), with U shrunk inward by `xMod = 1/pos * 0.001` on the left and twice that on the right — DEC `TextureAtlas.java:168-176`.
- The non-repeating `generateAtlas` path ignores rowScale (square `spriteSize` cells, `rows = height/spriteSize`) — DEC `TextureAtlas.java:183-194`. It is not used for walltextures.dat sheets (see above).
- Wall V: `GetTexVAt(posy) = scale==1 ? -posy+0.5 : (-posy + scale - 0.5)/scale` with `scale = rowScale * (int)atlas.scale` — DEC `GlRenderer.java:2635-2638` (ENG `GlRenderer.java:2951-2956`). For rowScale 2: V = (1.5 - y)/2, so V=0 at world y=1.5 and V=1 at y=-0.5; V increases downward.
- Wall vertex V = `GetTexVAt(height) + reg.getV() + wallYOffset/(atlas.scale*atlas.rowScale)` — DEC `Tesselator.java:936-941, 946, 959, 972, 985` (ENG `Tesselator.java:803-805`).
- Wall U: for `atlas.scale == 1`, U runs linearly from the region's U to U2 across the tile face (`(U2-U)*uMod + U`, uMod 0..1) — DEC `GlRenderer.java:2640-2644`. So one cell spans one tile's width.
- Delver's default tile is floor -0.5, ceiling 0.5 (one tile of height = 1 world unit) — ENG `..\tiles\Tile.java:76-77`.
- Floors/ceilings: `adjustFloorUvs`/`adjustCeilingUvs` do nothing when `scale == 1 && rowScale == 1` (ENG `Tesselator.java:1044-1046`); otherwise they repeat the cell over `scale` tiles in x and `rowScale*scale` tiles in y (DEC `Tesselator.java:1308-1360`). A rowScale-1, scale-1 flat sheet therefore puts one whole cell on each tile.
- No base-game sheet uses rowScale: the base `data\walltextures.dat` (8 sheets) has no `"rowScale"` key (grep of `C:\Programming\Repos\Doom Delver\reference\base-game\data\walltextures.dat`).

### Inferences
- The texture actually bound on the GPU for a wall sheet is the remapped strip, not the PNG: for a Doom wall set (8 columns x 16 rows of 64x128) it is 64*nextPow2(128) = 8192 px wide and 128 px tall; for the flats set (8x16 of 64x64) 8192 x 64. Any companion map must be remapped the same way (Delver HD does this, section 3).
- A rowScale-2 cell is not stretched or squished: 64 px across 1 tile, 128 px across 2 tiles. A wall taller than 2 tiles repeats the cell every 2 tiles; a shorter wall shows only part of it, chosen by absolute world height (top row of the cell at y = 1.5 + 2k, with no per-wall offset unless the tile's wall Y offset is set).
- Because the strip is one cell tall and wraps vertically, the bottom row of a cell is followed by its own top row on the wall. Maps should wrap vertically at the cell's full 128-px height.

### Gaps
- Did not trace the editor/picker paths (EditorApplication, TextureRegionPicker also reference rowScale); irrelevant to in-game rendering.
- Did not check mipmapping; `loadRepeating` sets no mipmaps (only optional Linear filter).

## 2. Doom Delver: how Doom textures become doomdelver-walls-N.png / doomdelver-flats-N.png

### Takeaway
No resampling at all: 1 texture pixel = 1 Doom unit = 1/64 tile. A Doom wall texture is composed from its patches and cut into 64-px-wide strips; each strip becomes one 64x128 cell made by tiling the texture (x mod width, y mod height), so textures shorter than 128 repeat and taller ones are cropped to their top 128 rows. Flats are their raw 64x64 lump in one 64x64 cell. rowScale 2 is there only because the cell is twice as tall as wide. Nothing is stretched; but because Doom Delver squeezes heights (about 70.6 Doom units per tile of height), Doom's vertical alignment of textures to walls is not kept.

### Cited Findings
- Design comment: a flat is one 64x64 cell; a wall texture is cut into strips 64 wide, each a cell 64 by 128, "a tile's width, and two tiles high (a set's rowScale)"; shorter textures are repeated to fill the cell — DD `Art.java:21-28`.
- Constants: `CELLS = 128` per set, `COLUMNS = 8`, `SIZE = 64`, `BIG = 128`, `HUGE = 256` — DD `Art.java:38`. Cell width 64 for walls/flats; cell height `SIZE*2` for walls (`'W'`), `SIZE` for flats — DD `Art.java:445-451`.
- Wall cell building: `strips = max(1, d.width / SIZE)`; for strip s, `px[x + y*64] = full[(s*64 + x) % d.width + (y % d.height) * d.width]` for x<64, y<128 — DD `Art.java:194-200`. The strip for a tile is `strips[floorMod(along, strips.length)]`, `along` being the tile's place along the wall — DD `Art.java:184-205`; called from `Surfaces.wallTex` — DD `Surfaces.java:299-316`.
- Patch composition fills with opaque black (`0xff000000`) where no patch reaches — DD `Art.java:382-385` (method `compose`).
- Flats: read from between F_START/F_END (or FF_), first 64*64 palette bytes, one cell — DD `Art.java:156-180`.
- Sheet layout and writing: each set image is `COLUMNS*cellWidth` by `(CELLS/COLUMNS)*cellHeight` = 512x2048 for walls, 512x1024 for flats (H sets excepted); cell n goes to `(n%8*cellWidth, n/8*cellHeight)` — DD `Art.java:466-494`. No padding/gutter between cells (cells are packed edge to edge); "PAD" entries only fill out the rest of a set so a sprite run doesn't straddle two sets — DD `Art.java:340-352`.
- walltextures.dat for My Maps is generated by `Art.setsJson`: `{"columns": 8, "filename": "doomdelver-walls-N.png", "scale": 1, "rowScale": 2, "name": "doomdelver_walls_N"}` for walls; flats the same without rowScale — DD `Art.java:502-522`; written to `data/walltextures.dat` in the My Maps folder by `MyMaps.save()` — DD `MyMaps.java:738-740`. Folder is `<Delver>/mods/DoomDelver-MyMaps` — DD `MyMaps.java:29, 41`.
- Re-import behaviour: "a cell keeps its place for good, since levels already converted name it by number" — DD `Art.java:30-31`. `save()` returns early if nothing was added; otherwise, for each set that received new cells, it reads the existing PNG, draws it into a fresh image, overwrites only the new cells' rectangles, and rewrites the PNG and `data/doomdelver-art.txt` — DD `Art.java:463-498`. A texture whose pixels changed gets a new cell (key includes CRC) — DD `Art.java:199-200, 433-439`.
- Height scale: `fitSteps` squeezes heights so Doom's 24-unit step is climbable (0.35 tile) — DD `Converter.java:87-91`; `g.v = fitSteps ? max(g.u, DOOM_STEP / (STEP_UP - 0.01)) : g.u` with `STEP_UP = 0.35`, `DOOM_STEP = 24` — DD `Converter.java:246, 249, 548-549`, i.e. ~70.6 Doom units per tile of height vs 64 per tile across (`unitsPerTile = 64`, DD `Converter.java:39`). Doom height 0 lands on Delver floor -0.5 — DD `Converter.java:244`.
- No wall Y offset is set from Doom's texture offsets/pegging in `Surfaces.java` (grep for YOffset/offset found none in wall texture code).
- `doomdelver-box-*.png` are pictures for small box meshes (columns, or wall pieces narrower than a tile): width = across+along Doom units (each ≤256), height = round(tilesHigh*64) clamped 8..512; left part shows texture X's strip, right part texture Y's, 1 px per Doom unit, tiled with mod; each has a mesh `meshes/doomdelver-box-AxBxH.obj` — DD `Art.java:731-760`; used by `Fixtures.java:1522, 2002`, `ThinWalls.java:178, 300`. Doors use `doomdelver-door-*` pictures where the strip is squeezed to a tile's height (`sy = (y%64)*d.height/64`) and mirrored — DD `Art.java:592-612`.

Real data in MM (read-only):
- `data\walltextures.dat` lists `doomdelver_flats_1` (columns 8, scale 1) and `doomdelver_walls_1..4` (columns 8, scale 1, rowScale 2).
- `doomdelver-walls-1..4.png`: each 512x2048 RGBA (8x16 cells of 64x128). `doomdelver-flats-1.png`: 512x1024 RGBA (8x16 cells of 64x64). All five written 25 Nov 2026 12:22:53-55.
- `data\doomdelver-art.txt`: 396 W cells, 96 F cells, 122 B, 35 H, 17 S; no PAD or "again" wall entries. walls-4 has 12 used cells and 116 fully transparent (alpha 0) empty cells; flats-1 has 32 empty cells (96-127).
- No used wall cell has any transparency (alpha min 255 in all 396). Cells whose top 64 rows equal bottom 64 rows (i.e. a 64-tall texture tiled twice): 18 in walls-1, 7 in walls-2, 3 in walls-3, 0 in walls-4.
- Examples: walls-1 cell 0 = LITE3 strip 0 (repeated halves); cells 1-4 = COMPUTE2 strips 0-3 (a 256-wide texture becomes 4 consecutive cells); walls-2 cell 5 = GSTONE1 strip 2; walls-3 cells 0-1 = GSTVINE1 strips 1-2.
- MM also holds 262 `doomdelver-box-*`, 604 `doomdelver-pillar-*` and 85 `doomdelver-door-*` PNGs, plus `meshes\`, `levels\`, `textures\gallery-mymaps-0N.png`. No `_n.png`/`_s.png` exist there.

### Inferences
- Doom textures are NOT stretched or squished on Delver walls: texels are square in the world. What is lost is Doom's alignment: cells are anchored at absolute heights (top at y=1.5), heights are scaled by 64/70.6 ≈ 0.91, and Doom's upper/lower pegging and y offsets are ignored, so a 128-unit Doom wall (≈1.81 tiles) shows ~116 of its 128 rows and seams can fall anywhere.
- Width remainders are dropped: a texture 96 px wide gives 1 strip (its first 64 columns); textures narrower than 64 are tiled across the cell (x mod width).
- Neighbouring strips of a wide texture sit in consecutive cells (usually side by side in the sheet, but can wrap to the next row or next set). Horizontally, strip s's right edge continues into strip s+1, not into itself; the last strip continues into strip 0.
- Existing cells' pixels never change on re-import, so maps made for them stay correct; but new cells land in previously empty slots (and new sets appear), so a map made earlier will not cover them. Only a full reset of the My Maps folder would renumber cells.
- The pillar PNGs are probably leftovers of an older naming (the current source only writes `doomdelver-box-*`; no `doomdelver-pillar` string found in DD).
- Box/door/pillar pictures are model textures, not walltextures.dat sheets, so Delver HD never gives them maps (section 3).

### Gaps
- Did not inspect actual Doom texture sizes per cell (would need the WAD's TEXTURE1); "repeated halves" counts are inferred from pixel equality.
- Did not verify whether any converted tile sets a wall Y offset elsewhere (e.g. Converter/Fixtures).

## 3. Delver HD: how normal and shine maps are found, laid out and read

### Takeaway
Delver HD loads `<sheet>_n.png` and `<sheet>_s.png` beside a sheet only if they come from the same mod folder as the sheet (or the sheet is the game's own), checks the map is `columns * spriteSize` wide, and re-lays the map exactly as Delver lays the sheet, honouring rowScale. So maps for Doom wall sheets must be full-sheet 512x2048 images (64x128 cells, same layout) in `mods\DoomDelver-MyMaps\`. The shader works with orthonormalised U/V directions, so non-square cells are fine for the tangent frame, but its "is this a level surface?" test assumes one V unit per tile and fails for rowScale-2 walls, which turns off the per-cell clamping of relief steps and of parallax.

### Cited Findings
Loader (HD `mods\HDDelver\src\hddelver\Main.java`):
- Maps are looked up for the sheet currently bound, among `TextureAtlas.cachedRepeatingAtlases`, loaded once per sheet texture and cached — `Main.java:592-616`.
- `loadMaps`: stem = filename minus `.png`; requires `mapsBelong(sheet, stem+"_n.png")`, then both `_n` and `_s` must load — `Main.java:697-710`.
- `mapsBelong`: both found via `Game.modManager.findFile`; accepted if the map's folder equals the sheet's folder, or the sheet's folder is empty/"." (the game's own) — `Main.java:712-724`.
- `loadMap`: `cell = map.width / atlas.columns`; `tall = cell * max(atlas.rowScale,1)`; `rows = map.height / tall`; rejected unless `cell == atlas.spriteSize`; re-laid into one row `cell * nextPow2(columns*rows)` wide, `tall` high, same order as the game, Repeat wrap — `Main.java:732-756`. (Map height is not compared with the sheet's; missing rows simply aren't there.)
- `u_sheetSize = (strip width, strip height, spriteSize)` of the bound sheet; the sheet is switched to Linear filtering — `Main.java:631-645`.
- `roughness(atlas)`: needs `_n` and `_s` same size; averages shine red where normal alpha ≥ 128 — `Main.java:668-695`.

Shader (HD `mods\HDDelver\shaders\main.frag`):
- Normal map: `.a > 0.5` means "this texel has maps"; `.rg*2-1` is the tilt, "red across the texture, green up it"; applied as `normalize(face + Udir*tilt.x - Vdir*tilt.y)` with Udir/Vdir the unit world directions of increasing U/V (Vdir points down the wall, so +green tilts up: OpenGL/Y+ convention); tilt length capped at 0.55; `.b` is how open to light (AO-like, `openMap = mix(1, b, 0.7*nearby)`) — `main.frag:272-284`.
- Shine map: `.r` smoothness (rough = (1-r)^2), `.g` reflectance with metal from ~0.85-0.92 (≈217-235/255), `.b` glow (`c_mapGlow = 0.7`), `.a` depth/height (255 = surface, used as `lay = 1 - a` for parallax and self-shadow) — `main.frag:289-299, 416-418, 192-235, 386-405`. The comments call this "as Minecraft's shader packs read the maps", but the B/A assignments differ from LabPBR (LabPBR puts height in normal alpha, AO in normal blue, emission in specular alpha).
- Tangent frame: from screen derivatives — `face = cross(dFdx(v_place), dFdy(v_place))`, `alongU/alongV = (r1*dUV.x + r2*dUV.y)/det` (world gradients of U and V), then divided by their lengths `perTileU/perTileV` — `main.frag:174-182, 247-258, 279`. So the frame does not assume square cells or square texels.
- Fallback relief (no maps): height = luma of the sheet; step `c_step = 1/32` tile in each direction (`stepU = c_step*perTileU`, `stepV = c_step*perTileV`) — `main.frag:98, 128-130, 253-269`.
- Level-surface test: `if (abs(perTileV - 1.0) < 0.25)` then `cells = exp2(round(log2(1/perTileU)))` and the U steps are clamped inside the cell — `main.frag:259-265`. Parallax uses the same test (`abs(length(gradV) - 1.0) < 0.25 ? ... : 0.0`); with `cells = 0`, `inCell` leaves U unwrapped — `main.frag:208-210, 134-137`.
- Parallax only runs when `u_pbrOn`, `v_hasUp`, the texel is mapped (`normalMap.a > 0.5`) and close (`pixel < 0.05`); depth `c_depthMap = 0.12` tiles — `main.frag:61, 202-235`.
- Smooth sampling clamps x within the cell using `u_sheetSize.z` (cell width); V is not clamped — `main.frag:117-126`.
- The note file explains relief/step design and that the one-row sheet is "recognised by the texture running once per tile up and down" — `mods\HDDelver\shaders\hd-lighting.glsl.txt:24-28, 37-42`.
- The only rowScale reference in HD/DelverHD Java is `Main.java:739`; no Doom Delver-specific code.

MapMaker (HD `tools\delverhd\src\delverhd\MapMaker.java`):
- Sheet list comes only from `data/walltextures.dat` inside delver.jar (filename + columns; rowScale not read) — `MapMaker.java:45-58`. `forGame` writes into `mods/HD-Maps/<sheet path>`; `forMod` only processes files in a mod whose names match the game's sheet list, writing beside them — `MapMaker.java:61-101`. Output names `stem_n.png`, `stem_s.png` beside the sheet — `MapMaker.java:103-112`.
- `make` assumes square cells: `cell = width/columns`, `rows = height/cell`, processes each `cell x cell` square independently; default fill normal `0xFF8080FF`, shine `0xFF000000` — `MapMaker.java:114-135`.
- Per texture: luma height; blur radius `fine = max(1, n/32)` (2 px for 64-px cells), heights = 0.15*raw + 0.4*blur(fine) + 0.3*blur(2*fine) + 0.15*blur(4*fine); each blur is 4 passes of a wrapping box blur (wrap modulo n, the square's side) — `MapMaker.java:152-155, 210-233`.
- Slopes: central differences with wrap mod n; normalised so the 95th-percentile steepness maps to 0.11 (scale ≤ 4) — `MapMaker.java:157-170`.
- Channels written: normal R = `0.5 - across*scale*0.5`, G = `0.5 + down*scale*0.5`, B = openness `1 - 0.3*clamp((wide - height)*4)`, A = 255; shine R = smoothness (≤0.9), G = 240 for "gold" else 10, B = 0, A = depth `max(level(1 - clamp((top - height)*3.5)), 1)` with top = 85th-percentile height — `MapMaker.java:182-198`. Transparent texels (alpha ≤ 25) get `0xFF8080FF` / `0xFF000000` — `MapMaker.java:184-188`.

### Inferences
- For Doom wall sheets the loader side is already right: `cell = 512/8 = 64 == spriteSize`, `tall = 128`, `rows = 2048/128 = 16`; maps placed as `mods\DoomDelver-MyMaps\doomdelver-walls-N_n.png` / `_s.png` (and `doomdelver-flats-1_n.png` / `_s.png`) would load. Maps placed in `HD-Maps` would be rejected by `mapsBelong` (different folder from a mod sheet).
- MapMaker cannot make them today: `forGame`/`forMod` only know the base game's sheet names, and `make` would treat each 64x128 cell as two 64x64 squares, wrapping blur and slopes at y=64 — a seam across the middle of every Doom wall cell and wrong continuity at the cell's top/bottom. A correct maker needs per-cell `w x (w*rowScale)` processing with vertical wrap at 128.
- Better still for wide textures: compute maps on the whole composed Doom texture (wrapping at its real width and height), then cut strips exactly as `Art.wall` does (`(s*64+x) % width`, `y % height` for 128 rows), so strip edges are continuous with their neighbours. If only the sheet is available, the strip order in `doomdelver-art.txt` (`W NAME crc strip`) gives each strip's neighbours.
- Because the shader normalises U/V directions and Doom texels are square in the world (64 px per tile both ways), slopes computed per pixel on the 64x128 cell are in consistent units horizontally and vertically: no aspect compensation is needed.
- Shader issue for rowScale 2 (not fixable from the maps): for Doom wall cells `perTileV ≈ 0.5`, so the `abs(perTileV - 1) < 0.25` test fails, so (a) fallback-relief U steps are not clamped to the cell (faint seams at strip edges reading the next cell), and (b) parallax gets `cells = 0` and can drift into the neighbouring cell near a strip's left/right edge. Vertical drift wraps within the same cell (the strip is one cell tall with Repeat), which is correct for vertically tiling textures. A shader fix would accept `perTileV ≈ 1/rowScale` (e.g. 0.5) as a level surface too.
- MapMaker writes alpha 255 even for empty/transparent cells, so a map made while a Doom set has empty slots would later mark newly filled cells as "mapped, flat, rough", suppressing the luma-relief fallback there until the map is remade. (Inference from `MapMaker.java:121-122, 184-188` and the shader's `.a > 0.5` test.)
- Flats (rowScale 1, 64x64, square) fit MapMaker's square assumption; only the sheet-name discovery and the output folder (must be DoomDelver-MyMaps) stop it today.

### Gaps
- Did not read the rest of main.frag's light loops or main-transparent.frag / main-dynamic.vert; the map channel use above is from main.frag only.
- Did not check the HD README's stated map format against the shader (the shader is treated as authoritative).
- Did not confirm in-game how visible the unclamped-cell seams are; that needs a live test.
