# Normal, specular and emissive maps for Doom textures: what the Doom community and source ports do

Research note, 2026-12-01. Access note: zdoom.org (wiki), doomwiki.org and doomworld.com either refused automated fetches (HTTP 403) or dropped the connection ("socket hang up"). So the GZDoom facts below come mostly from GZDoom's own source and data on GitHub (ZDoom/gzdoom, read through the GitHub API), which is the primary source anyway. The wiki and forum facts come from search-result snippets, which are weaker and are marked as such.

## 1. GZDoom material system (GLDEFS material/brightmap, auto folders, shader maths, sizes and scaling)

### Takeaway
GZDoom attaches extra maps to a texture by name in two ways: a GLDEFS `material` (or older `brightmap`) block, or same-named images in auto-search folders. It supports two lighting models:
- **Specular (Blinn-Phong):** normal + specular map, with `glossiness` (default 10) and `specularlevel` (default 0.1).
- **PBR (metal/rough):** normal + metallic + roughness + AO.

The maps only affect dynamic lights; sector light still lights everything flatly. The brightmaps GZDoom ships for the IWADs cover **sprites only, not wall textures or flats**. Texture and flat brightmaps for the IWADs come from the separate community pack "Brightmaps Plus".

### Cited Findings
- The GLDEFS material parser accepts the map keywords `brightmap`, `normal`, `specular`, `metallic`, `roughness` and `ao`. It also accepts `glossiness <float>`, `specularlevel <float>`, `disablefullbright`, `thiswad`, `iwad`, a user `shader`, `texture <name> <image>` for extra shader textures, and `define NAME[=value]`. — [GZDoom src/r_data/gldefs.cpp](https://github.com/ZDoom/gzdoom/blob/master/src/r_data/gldefs.cpp)
- Defaults when a material does not set them: `Glossiness = 10.f` and `SpecularLevel = 0.1f`. — [GZDoom src/common/textures/textures.h](https://github.com/ZDoom/gzdoom/blob/master/src/common/textures/textures.h)
- With `iwad` the definition applies only if the texture's lump comes from the IWAD. With `thiswad` it applies only if the texture comes from the same file as the GLDEFS. This is how packs avoid putting IWAD-made maps on a PWAD's replacement texture that has the same name. — [gldefs.cpp](https://github.com/ZDoom/gzdoom/blob/master/src/r_data/gldefs.cpp)
- Auto-search folders. A texture picks up a map automatically from a same-named image in any of these folders:

  | Map | Auto-search folder(s) |
  |---|---|
  | Brightmap | `brightmaps/` (legacy, short names only) and `materials/brightmaps/` |
  | Detail map | `materials/detailmaps/` |
  | Glow map | `materials/glowmaps/` |
  | Normal map | `materials/normalmaps/` |
  | Specular map | `materials/specular/` |
  | Metallic map | `materials/metallic/` |
  | Roughness map | `materials/roughness/` |
  | Ambient occlusion | `materials/ao/` |

  — [GZDoom src/common/textures/gametexture.cpp `AddAutoMaterials`](https://github.com/ZDoom/gzdoom/blob/master/src/common/textures/gametexture.cpp). Forum guides describe these as `.../auto` subfolders (for example `materials/normalmaps/auto`) — [ZDoom forum materials thread (search snippet)](https://forum.zdoom.org/viewtopic.php?f=39&t=59473)
- GZDoom picks one of six material shader types: normal, brightmap, specular, specularbrightmap, pbr and pbrbrightmap. — [gldefs.cpp](https://github.com/ZDoom/gzdoom/blob/master/src/r_data/gldefs.cpp)
- **Specular shader:** Blinn-Phong with the half vector. The Phong exponent is `glossiness * 4`, so the default is 40. The specular term is `attenuation * specularLevel * pow(dot(H,N), exponent)` times the RGB specular texture. Lambert N·L applies only to lights flagged "attenuated". Results are desaturated and clamped to 1.4 in the default blend mode. The final colour is `base * dynlight + specularTex * specular`. — [GZDoom wadsrc/static/shaders/glsl/material_specular.fp](https://github.com/ZDoom/gzdoom/blob/master/wadsrc/static/shaders/glsl/material_specular.fp)
- **PBR shader:** standard GGX / Schlick-GGX / Fresnel-Schlick, F0 = mix(0.04, albedo, metallic). Albedo goes from sRGB to linear with pow 2.2, and sector "ambient" light is linearised the same way. — [GZDoom material_pbr.fp](https://github.com/ZDoom/gzdoom/blob/master/wadsrc/static/shaders/glsl/material_pbr.fp)
- **Generated brightmaps:** GZDoom does generate "fake brightness maps", but only for textures affected by a colormap with fullbright entries, by translating through a global brightmap palette. It does not auto-detect lights in Doom wall textures. — [GZDoom brightmaptexture.cpp](https://github.com/ZDoom/gzdoom/blob/master/src/common/textures/formats/brightmaptexture.cpp)
- **What GZDoom ships:** its brightmaps pk3 (`wadsrc_bm`) defines 331 brightmaps for Doom, all `brightmap sprite ...`. Examples are muzzle-flash frames for PLAY/POSS/SPOS/CPOS, the Archvile, Cyberdemon and Mastermind, and FCAN/CELL/TRED. It has no `brightmap texture` or flat entries. Heretic has 99, Hexen 39 and Strife 191, also sprites only. Entries use the `iwad` flag; player and monster firing frames add `disablefullbright`. — [gzdoom wadsrc_bm/static/filter/doom.id/gldefs.bm](https://github.com/ZDoom/gzdoom/blob/master/wadsrc_bm/static/filter/doom.id/gldefs.bm)
- **Licence of GZDoom's default brightmaps:** "You may not sell this work… may not be distributed with commercial standalone games". Works must comply with id's original licences, meaning they only work on the original game, and must credit id, Raven and Rogue. — [gzdoom wadsrc_bm/static/license.md](https://github.com/ZDoom/gzdoom/blob/master/wadsrc_bm/static/license.md)
- **Glow:** GLDEFS also has `Glow { Flats { ... } Walls { ... } Texture "NAME", color[, height][, fullbright] }`. When no colour is given, the glow colour is the texture's average colour. A glowing flat tints the adjacent walls with its colour; this is GZDoom's way of handling nukage, lava and light flats. — [gldefs.cpp ParseGlow](https://github.com/ZDoom/gzdoom/blob/master/src/r_data/gldefs.cpp); [gametexture.cpp GetGlowColor](https://github.com/ZDoom/gzdoom/blob/master/src/common/textures/gametexture.cpp). I could not find the default Doom glow list (it is not in `wadsrc_lights/.../doom.id/gldefs.txt`, which holds only dynamic light definitions).
- **TEXTURES lump scaling:** `XScale` and `YScale` are inverted factors. A 256×256 image meant to show at 128×128 uses `XScale 2, YScale 2`. In the binary TEXTUREx format, 8 means normal and 16 means double resolution. `WorldPanning` makes offsets count in world units, for replacing low-res textures with high-res ones. — [Realm667 tutorial (search snippet)](https://www.realm667.com/en/articles/tutorials-mainmenu-138/91-editing/1345-creating-graphics-with-textures); [ZDoom wiki TEXTUREx (search snippet)](https://zdoom.org/wiki/TEXTUREx)
- **Normal maps need dynamic lights:** normal-mapped materials show only under dynamic lights, so you need maps with lots of them to see the effect. — [Doomworld PBR thread (search snippet)](https://www.doomworld.com/forum/topic/100298-pbr-for-original-doom-textures/)

### Inferences
- A converter can copy GZDoom's split: one per-texture record holding normal, specular or roughness, and an emissive mask, plus two scalars (gloss/exponent, specular level). GZDoom's defaults (exponent 40, level 0.1) are a tested baseline for flat-shaded 64×128 Doom art.
- Flat sector light gets no N·L in GZDoom. Normal maps only modulate dynamic lights, which keeps the classic look when there are no lights. A port to an engine where every light is directional will look much more relief-heavy than GZDoom does.
- Packs key maps by texture name and gate them with `iwad`. A converter for arbitrary WADs must key by name and by source file (or by content hash). Otherwise a PWAD's custom texture named STARTAN3 inherits maps made for the IWAD art.

### Gaps
- I could not read the zdoom.org GLDEFS, Brightmaps and TEXTURES wiki pages directly (connection refused). Material-block details that exist only on the wiki (for example VKDoom-only fields) are unverified.
- Non-power-of-two and tall textures in GZDoom: I found no primary source on how the GL renderer stores 64×72 or 256×128 textures (no POT padding is assumed but not verified). Search snippets only say that GL ports have no practical height limit with PNGs.
- Where (if anywhere) GZDoom defines default glowing flats for Doom was not found.

## 2. Community PBR, normal-mapped and upscaled Doom packs: how they were made, what worked

### Takeaway
Almost every community material set for Doom is either **batch-generated from the albedo** (ShaderMap, similar tools) or **hand-tuned grayscale masks** (brightmaps). Wide experience says auto-generated normals from Doom textures look wrong because the baked shading in the art becomes fake relief. The best-documented automated-friendly component is brightmaps: hand-made masks for about 130 Doom 1 and about 140 Doom 2 textures and flats, with later releases turning off ambient-ish ones to keep dark areas dark.

### Cited Findings
- **"PBR and Parallax maps for vanilla Doom textures"** (Doomworld): normal, roughness, metallic and AO maps for the vanilla textures, aimed at keeping the pixelated look. It uses GZDoom's native PBR, and parallax needs a custom shader. It was in alpha, with a MediaFire zip download. — [Doomworld thread (search snippet)](https://www.doomworld.com/forum/topic/100298-pbr-for-original-doom-textures/)
- Parallax in GZDoom is "so, so prone to these weird banding/striping artifacts". One user's workaround was trilinear filtering plus NormalNx upscaling, which keeps a pixelated look while interpolating parallax depth. — [Doomworld PBR thread p7 (search snippet)](https://www.doomworld.com/forum/topic/100298-pbr-and-parallax-maps-for-vanilla-doom-textures/?page=7)
- A relighting mod's palette tonemap caused "merciless color reduction and banding" in dark areas. — same thread (search snippet)
- **Baked lighting problem:** Doom textures already contain shading, so normal maps generated from them pick up fake lighting. For normal mapping to look good you need unlit textures. Also, sector lighting has no direction. — [Doomworld "Doom textures with normal maps" (search snippet)](https://www.doomworld.com/forum/topic/88729-doom-textures-with-normal-maps/)
- "The only thing necessary is to make normal maps… will take even more effort to make look good at such texture low resolutions" (2018). — [ZDoom forum "Normal mapping in Doom?" (search snippet)](https://forum.zdoom.org/viewtopic.php?f=124&t=59926)
- **AI Upscaled Alternate DHTP:** HD textures made with Topaz Gigapixel AI, with GZDoom brightmaps included. An optional specular and normal add-on was generated in batch with ShaderMap 3 and was "not perfect" and unfinished. The pack recommends "Precache GL textures" to avoid stutter. — [ModDB AI Upscaled Alternate DHTP](https://www.moddb.com/mods/ai-upscaled-alternate-dhtp)
- **All Doom AI Upscale (DOOM4U 1.0):** 1,263 graphics at 4×, covering Doom, Doom II, Final Doom, NRFTL, Sigil and Sigil II, tested in GZDoom. The "Redone" variant aims to stay closest to vanilla, using several Gigapixel models. — [ModDB DOOM4U](https://www.moddb.com/games/doom/addons/all-doom-ai-upscale-doom4u-10); [ModDB Redone](https://www.moddb.com/games/doom/addons/all-doom-ai-upscale-redone1)
- **Freedoom HD:** 2,553 Freedoom assets upscaled 4× with Real-ESRGAN, open source. Freedoom's art is BSD-licensed, so it is reusable, unlike id-derived packs. — [GitHub m4cd4r4/freedoom-hd](https://github.com/m4cd4r4/freedoom-hd)
- **.DDS_TexturesPBR_PLUS:** a Doom/Doom II texture and material pack in DDS with pre-generated mipmaps for GZDoom/UZDoom 4.8.2+, to cut load stutter. — [GitHub RENEGADE-ANDROiD/.DDS_TexturesPBR_PLUS](https://github.com/RENEGADE-ANDROiD/.DDS_TexturesPBR_PLUS)
- **Filtering:** GZDoom's default linear filtering is widely disliked on low-res Doom textures ("blurry mess"), and guides recommend no filtering. — [eev.ee recommended GZDoom settings (search snippet)](https://eev.ee/blog/2021/12/11/recommended-gzdoom-settings/); [Doomworld filtering thread (search snippet)](https://www.doomworld.com/forum/topic/120480-why-do-people-despise-the-texture-filtering-in-gzdoom/)
- **Brightmaps Plus (NightFright, v1.75, Dec 2025):** texture and flat brightmaps for Doom, Doom II, Final Doom, Heretic and Hexen, GZDoom only. Doom brightmaps are by TheUnbeholden; Heretic/Hexen by DrVenom8. Made with XWE and paint.net, so by hand. — [readme](https://github.com/NightFright2k19/gzdoom_brightmaps/blob/master/bmplus_textures/readme.txt)
  - v1.6 converted all coloured brightmaps to grayscale "to preserve original sprite colors".
  - v1.7 turned off flat brightmaps CEIL1_2, CEIL1_3, CEIL3_4, CEIL3_6, FLAT2, FLAT17, FLOOR1_7, TLITE6_1, TLITE6_5 and GRNLITE1 "to improve dark level areas".
  - v1.75 turned off MARBFACE and MARBFAC2.
  - There is a `_noflats` variant.
  - Its syntax is one line per texture, for example `brightmap texture comp2 { map "brightmaps/textures/doom/comp2.png" iwad }`. — [doom_textures.bm](https://github.com/NightFright2k19/gzdoom_brightmaps/blob/master/bmplus_textures/brightmaps/textures/doom_textures.bm)
  - The repo has no separate licence file; the readme credits id, Raven, Rogue and TeamTNT for the base graphics. — [repo](https://github.com/NightFright2k19/gzdoom_brightmaps)
- **2024 Doom + Doom II (Nightdive/KEX):** multi-threaded software rendering at high resolution, Vulkan/DX11/WARP backends, Boom/MBF/MBF21/ID24 compatibility. I found no source saying it adds normal maps, brightmaps or upscaled textures. — [GamingOnLinux](https://www.gamingonlinux.com/2024/08/doom-doom-ii-get-bundled-together-with-new-enhanced-versions/); [Doom Wiki "Doom + Doom II" (search snippet)](https://www.doomwiki.org/wiki/Doom_%2B_Doom_II)
- **PrBoom+rt (sultim-t, path-traced Doom):** materials are not per-pixel maps. A plain-text name list, `textures_metainfo.txt`, puts texture names into sections:
  - `@WATER`
  - rasterised-with-light (name, hex colour, falloff)
  - vertical cone light
  - `@EMISSIVE` (name and emission strength)
  - `@EMISSIVE_WITHOUT_INDIRECT_ILLUMINATION`
  - monochrome-for-colormaps

  Custom maps need `-iwadrt` metainfo files. — [prboom-plus-rt rt_textures_metainfo.c](https://github.com/sultim-t/prboom-plus-rt/blob/master/prboom2/src/RT/rt_textures_metainfo.c); [release notes](https://github.com/sultim-t/prboom-plus-rt/releases)

### Inferences
- The consistent lesson: generating normals from Doom albedo works only with strong smoothing and low strength, and better on textures with real geometric detail (tech panels, bricks) than on painted gradients (SKIN, marble faces, gradient metal). The baked top-left lighting in id art produces "embossed" relief that disagrees with real light direction.
- An emissive mask per texture name, plus an emission strength, is the most robust thing to borrow (Brightmaps Plus, PrBoom+rt). An automatic converter for arbitrary WADs could combine a name list for IWAD textures with a heuristic for unknown ones: high-value saturated pixels in palette ranges such as the bright reds, yellows, blues and greens. Treat that heuristic as an inference; no source here validates it.
- Big area emitters (light flats such as CEIL1_2, TLITE6_x, FLAT2, FLAT17) were deliberately turned off by the most-used pack because they flatten dark rooms. Expose emission strength per category: small lamps and screens high, large flats low or off.
- Licences: GZDoom default brightmaps are non-commercial and only for the original game. Brightmaps Plus has no explicit licence (credits only). AI packs derived from id art cannot be redistributed freely. A converter that generates maps from the player's own WAD at runtime avoids redistributing anything.

### Gaps
- I found nothing on how NeoDoom, "Doom Remake 4" or Brutal Doom HD texture packs made their materials. Searches returned nothing relevant.
- Concrete per-material strength values (normal intensity, roughness ranges) from the ARL PBR pack could not be read (Doomworld blocked).
- Whether the Nightdive/KEX 2024 release has any material or brightmap layer is unconfirmed.

## 3. Doom texture structure, sizes, world units and aspect ratio

### Takeaway
Wall textures are built from patches (PNAMES + TEXTURE1/2) and drawn at **1 texel = 1 map unit** horizontally and vertically in world space. Most walls are 64×128, flats are always 64×64 on a world-aligned grid, and there are many odd heights (72, 96, 16). The original 320×200 display on 4:3 stretched everything vertically by 1.2; most ports keep that correction by default.

### Cited Findings
- TEXTURE1 and TEXTURE2 define how patches combine into wall textures, with patch names in PNAMES. Entries carry width and height. Vanilla loads only one PNAMES, TEXTURE1 and TEXTURE2 each (the last one found), and the first texture in TEXTURE1 is a null texture. Most engines except the GZDoom family assume the last PNAMES has everything. — [Doom Wiki TEXTURE1 and TEXTURE2 (search snippet)](https://doomwiki.org/wiki/TEXTURE1_and_TEXTURE2); [ZDoom wiki TEXTUREx (search snippet)](https://zdoom.org/wiki/TEXTUREx)
- Most wall textures are 64×128, so standard rooms are at most 128 units tall unless they tile. Flats are on a 64×64 grid anchored at the world origin.
  - Exceptions: DOOR1 and DOOR3 64×72, BIGDOOR1 128×96, MIDBARS3 64×72, EXITSIGN 64×16, STEP textures 16 high.
  - Many entrance rooms are 72 high.
  - Player 32×56, eye height 41, step 24.
  - Scale conventions: 32 units ≈ 1 m (Doom Wiki), or 16 units = 1 ft (Doom Bible, from Wolfenstein's 128-unit, 8-ft walls).

  — [eev.ee "Doom scale"](https://eev.ee/blog/2016/10/10/doom-scale/)
- **Vertical tiling:** a texture that must tile vertically should be exactly 128 high (multiples 128/256/384 for vanilla) or "tutti-frutti" appears. Most advanced ports fixed this, and PrBoom+ and later support taller textures. Patch posts are at most 254 px, which puts the software height limit around 508. GL ports with PNGs have no practical limit. — [Doom Wiki Wall texture / Vanilla mapping reference (search snippets)](https://www.doomwiki.org/wiki/Wall_texture); [Doomworld posts (search snippets)](https://www.doomworld.com/forum/post/543660)
- **Aspect ratio:** vanilla ran at 320×200 on 4:3 displays, so pixels were not square. Aspect ratio correction ("pixel stretching") draws world, HUD and sprites at 120% height. Assets were drawn squished to suit. Chocolate and Crispy Doom expose `aspect_ratio_correct`, default 1. One poster says correction is always on in most ports. — [ZDoom wiki Aspect ratio correction (search snippet)](https://zdoom.org/wiki/Aspect_ratio_correction); [Doomworld thread (search snippet)](https://www.doomworld.com/forum/topic/133884-the-problem-with-dooms-original-resolutionaspect-ratio/)
- One unconfirmed user report on the DERP port says it corrected the HUD but not the 3D world, giving square wall texels that look "20% squat". The flaterco test method says vanilla-correct textures look slightly taller than wide. — [GitHub robongrui/derp #38](https://github.com/robongrui/derp/issues/38); [flaterco test method](https://flaterco.com/kb/DOOM/testmethod.html)
- eev.ee notes that vertical and horizontal scale differ "because pixels weren't square". The author doubts the distortion was intended, since wall and switch textures do not look distorted. — [eev.ee](https://eev.ee/blog/2016/10/10/doom-scale/)

### Inferences
- For a converter, a Doom wall texel covers 1×1 map unit in texture space, but on screen the original look had texels 1.2× taller than wide. A target engine with square pixels and correct 3D projection reproduces this only if it scales world height (or texture V) by 1.2. Pick one convention and apply it to geometry and textures together, so normal-map texel aspect stays consistent.
- Normal-map generation should run on the composed texture (after patch compositing), not on individual patches. Seams between patches inside a texture are real art; the edges of the composed texture tile (64×128 tiles horizontally and, in ports, vertically).
- Wrap-aware filtering (tileable Sobel or height blur) is needed: flats tile on a fixed 64-grid and walls tile horizontally. Non-128-high textures such as DOOR1 (72) and BIGDOOR1 (96) usually do not tile vertically. Clamping vertically for them avoids bleed.

### Gaps
- Doom Wiki's "Aspect ratio" and "Texture" pages could not be fetched (403), so exact wording on which ports correct by default is from snippets.
- No source found on how GZDoom specifically handles the 1.2 stretch for 3D world rendering (beyond "most ports do it by default").

## 4. Which Doom textures are emissive and how ports mark them

### Takeaway
Ports mark emissive surfaces by **texture-name lists**:
- GZDoom: per-texture grayscale brightmaps in GLDEFS, plus `Glow` lists for liquid and light flats.
- PrBoom+rt: `@EMISSIVE name strength` in a text file.

The de facto Doom emissive list is the Brightmaps Plus set: computer screens, lights, switches, exit signs, fire walls, lava, nukage, slime, blood-falls and red rock lava cracks.

### Cited Findings
- **Brightmaps Plus, Doom 1 texture and flat brightmap images:** — [repo tree](https://github.com/NightFright2k19/gzdoom_brightmaps)

  | Category | Textures and flats |
  |---|---|
  | Computers and tech | COMP2, COMPOHSO, COMPSTA1/2, COMPTALL, COMPTILE, COMPUTE1–3, PLANET1, TEKWALL1/2/5, PIPE6 |
  | Doors and signs | DOORBLU, DOORBLU2, EXITDOOR, EXITSIGN, EXITSTON |
  | Fire walls | FIREBLU1/2, FIREMAG1–3, FIREWALA/B, FIREWALL |
  | Lights | LITE2–5, LITE96, LITEBLU1–4, LITEMET, LITERED, LITESTON |
  | Lava and blood | ROCKRED1–3, BLODRIP1–4 (also used for BLODGR1–4) |
  | Nukage walls | NUKE24, NUKEDGE1, NUKEPOIS, NUKESLAD, SLADRIP1–3, SLADSKUL |
  | Faces and skulls | MARBFACE/MARBFAC2 (later turned off), WOODGARG, WOODSKUL, WOOD4 |
  | Steps | STEP1, STEP5 |
  | Switches | SW1BLUE, SW1BRCOM, SW1COMM, SW1DIRT, SW1STON1, SW1STRTN, SW2BLUE, SW2BRCOM, SW2BRN2, SW2BRNGN, SW2COMM, SW2COMP, SW2DIRT, SW2EXIT, SW2GARG, SW2GRAY, SW2GRAY1, SW2GSTON, SW2HOT, SW2LION, SW2METAL, SW2SATYR, SW2STON1/2, SW2STRTN, SW2VINE, SW2WOOD |
  | Flats | BLOOD1–3, CEIL1_2, CEIL1_3, CEIL3_4, CEIL3_6, CEIL4_3, CONS1_1/5/7, DEM1_1–4, FLAT17, FLAT2, FLAT22, FWATER1–4, GATE1, GATE4, LAVA1–4, NUKAGE1–3, TLITE6_1, TLITE6_5 |

  The list also includes the bare names "100" and "66"; "66" is used for COMPBLUE.
- **Brightmaps Plus, Doom 2 additions:** — [repo tree](https://github.com/NightFright2k19/gzdoom_brightmaps)
  - Falls: BFALL1–4, SFALL1–4
  - Lights and windows: BRICKLIT, BRWINDOW, GRNLITE1, LITEGRN1, LITERED2, LITEYEL2/3
  - Metal and stone: BRONZE4, BSTONE3, CRACKLE4, METAL3/6/7, SILVER2/3, YELMETAL
  - Red rock: RROCK01/02/05–08
  - Slime flats: SLIME01–12
  - Misc: PANBOOK, PIPEWAL1, SPACEW3, SPCDOOR1/3/4, ZZZFACE4
  - Tech: TEKBRON2, TEKGREN1/3/5, TEKLITE, TEKLITE2, TEKWALL6
  - Switches: SW1WDMET, SW2MARB, SW2PANEL, SW2SKULL, SW2WDMET, SW2ZIM

  Plutonia and TNT add more, including TNT's MC1–MC20 and ANI* animated screens, BTNTMETL, BTNTSLVR, CUBICLE, DOC1, M_RDOOR, M_TEC, PNK4EXIT and A-YELLOW.
- Brightmaps Plus deliberately **dropped** brightmaps on large light flats (CEIL1_2, CEIL1_3, CEIL3_4, CEIL3_6, FLAT2, FLAT17, FLOOR1_7, TLITE6_1, TLITE6_5, GRNLITE1) because they made dark areas too bright. It also corrected wrong maps for STEP1, STEP5 and SW1STARG over versions. — [readme changelog](https://github.com/NightFright2k19/gzdoom_brightmaps/blob/master/bmplus_textures/readme.txt)
- A GZDoom brightmap is grayscale: brighter pixels ignore sector light more. Colour brightmaps were converted to grayscale because they shifted colours. — [readme v1.6](https://github.com/NightFright2k19/gzdoom_brightmaps/blob/master/bmplus_textures/readme.txt)
- GZDoom's `Glow` block marks flats and walls whose average colour tints nearby walls (used for liquids and lights), with optional height and `fullbright`. — [gldefs.cpp](https://github.com/ZDoom/gzdoom/blob/master/src/r_data/gldefs.cpp)
- PrBoom+rt marks emitters by name with a strength value, and separately marks water and "rasterized with light" surfaces (name + hex colour + falloff). — [rt_textures_metainfo.c](https://github.com/sultim-t/prboom-plus-rt/blob/master/prboom2/src/RT/rt_textures_metainfo.c)
- PrBoom+rt can light rooms from flowing lava, so lava flats act as area emitters. — [PC Gamer (search snippet)](https://www.pcgamer.com/heres-classic-doom-with-ray-tracing)

### Inferences
- A good default emissive whitelist for IWAD names is the Brightmaps Plus set: switches, screens, exit signs, fire walls, lava, nukage, slime and blood-falls. Leave large ceiling-light flats as opt-in or low-strength.
- Animated sequences (NUKAGE1–3, SLIME01–12, FIREWALA/B/L, BFALL/SFALL) need the mask on every frame, generated per frame from that frame's pixels.
- For PWAD textures with unknown names, the community has no automatic method. Brightmaps are hand-painted, and GZDoom only auto-generates from colormap fullbright ranges. Any colour or brightness heuristic is new work and should be conservative: masks for small saturated bright regions, not whole bright textures.

### Gaps
- I did not inspect Brightmaps Plus mask images pixel by pixel to derive thresholds (for example which palette indices count as lit). That would need downloading the images.
- The GZDoom default glow-flat list for Doom (if one exists) was not located.
- Heretic texture and flat emissive names (lava, etc.) exist in Brightmaps Plus (`heretic_textures.bm`, `heretic_flats.bm`) but were not listed here.
