# Rendering Convincing Lava Surfaces (flat pools/channels) in a GLSL 1.20 single-pass shader

Scope note: sources found were mostly shader-author material (Shadertoy ports, iq, Catlike Coding, a WebGPU magma component, Minecraft shaderpack source) plus geology references (USGS/NPS). No public, technically detailed breakdowns were found for Teardown, Doom Eternal, Elden Ring/Dark Souls, Diablo IV or Path of Exile lava (see Gaps). Everything under "Inferences" is the researcher's own GLSL-level synthesis, not a sourced claim.

## How notable games, packs and shader authors do lava

### Takeaway
The public, readable implementations split into two families: (a) "turbulent flow" fBm with a reciprocal colour map (nimitz's Shadertoy "Lava", the look the mod already has, and which reads as swirling noise), and (b) "plates and seams" Voronoi crust where glow lives only in the cracks between dark plates (shadcn Magma, the stylised Voronoi lavas). Production game lava (Nature Manufacture, Complementary) leans on authored textures + emission driven by brightness, with bloom doing much of the "hot" read.

### Cited Findings
- **Complementary Reimagined (Minecraft)**: lava is the vanilla texture, darkened (`color.rgb *= 0.84`), with emission derived directly from texture luminance: `emission = GetLuminance(color.rgb) * 7.48 + 0.5`; directional shading and lightmap are disabled (`noDirectionalShading = true; lmCoordM = vec2(0.0)`). In the Nether a noise texture sampled at a pixel-snapped world position (`floor(worldPos.xz * 16.0)`) slowly scrolled (`frameTimeCounter * 0.012`) perturbs colour via `pow(color, 1 + noise*0.1)`. — [Complementary lava.glsl](https://github.com/ComplementaryDevelopment/ComplementaryReimagined/blob/main/shaders/lib/materials/specificMaterials/terrain/lava.glsl)
- The pixel-snapped noise coordinate in Complementary (`floor(worldPos.xz*16)`) keeps its variation locked to the 16 px texel grid. — [Complementary lava.glsl](https://github.com/ComplementaryDevelopment/ComplementaryReimagined/blob/main/shaders/lib/materials/specificMaterials/terrain/lava.glsl)
- **nimitz "Lava" (Shadertoy lslXRS)**: 6 octaves; each octave takes a finite-difference gradient of a noise texture (4 extra fetches), rotates the gradient by a time- and position-dependent angle, displaces the coordinate by it, accumulates `sin(noise(p)*7)*.5+.5` weighted by a growing `z`, and partially relaxes back to an un-warped base (`p = mix(bp, p, .77)`). Colour is reciprocal: `col = vec3(.2,.07,.01)/rz; col = pow(col, vec3(1.4))`, so low `rz` "bands" become bright. Cost ≈ 6 × 5 = 30 texture fetches. — [Godot port of nimitz Lava](https://godotshaders.com/shader/lava-shader/) (original: https://www.shadertoy.com/view/lslXRS)
- **shadcn Magma shader (WebGPU)**: plane split into Voronoi cells = crust plates; feature points move on slow orbits while the whole pattern drifts; noise warp makes borders ragged; per-pixel distance to the nearest border defines the seam; a noise field widens seams where plates "pull apart" (widest = hottest); some plates split across the middle as thinner, cooler cracks; seam colour from Planck's law with a `temperature` parameter 800 K (dull red) to 2000 K (yellow-white), default 1300 K, and brightness follows temperature; separate `crustColor`; with `flow = 0` plates hold still while seam heat "keeps breathing". Reported ≈1.4 ms at 1280×720 on M2 Max. — [shadcn Magma shader](https://www.shadcn.io/shaders/magma-shader)
- **Nature Manufacture (Unity asset, 80.lv)**: one texture set: Albedo, Normal, packed Metallic/AO/Height/Emission; emission intensity from emission × height maps; emission also varies with surface inclination and is randomly mixed to break tiling; glow shaped mainly by bloom; rim light on edges/sharp angles; heat sliders let users cool areas; the hardest problem was flowmap resets causing visible flashing/jumps on an emissive surface, mitigated by blending crust with the cooled surface. — [80.lv: Making Lava for Games](https://80.lv/articles/making-lava-for-games/)
- **Godot "Stylized lava"**: iq-style smooth Voronoi (`exp(-sharp*d)`, `-(1/sharp)*log(res)`) blends `dark_lava_color` to `light_lava_color`; emission = same colour × intensity; cells animate via `0.5+0.5*sin(t + 6.2831*pnt)` and the pattern drifts in y with a `sin(t)` side wobble; no quantisation. — [Godot Shaders: Stylized lava](https://godotshaders.com/shader/stylized-lava/)
- A Unity community critique of a Voronoi-only lava: it "needs more detail than just a voronoi". — [r/Unity3D thread (mirror)](https://redlib.hackliberty.org/r/Unity3D/comments/194bqs1/reworked_and_simplified_my_lava_shader_does_it)
- Unreal-side examples (only summaries obtained): a community "Cracked Lava Rock" UE5 tutorial (3D noise, burning cracks) — [Epic forums](https://forums.unrealengine.com/t/community-tutorial-cracked-lava-rock-material-in-ue5-3d-noise-burning-cracks-instance-control-tutorial/2834641); Pablo Blanes "Flowing Lava" uses vertex colour to switch emissive intensities — [ArtStation](https://pabloblanes.artstation.com/projects/x3yw5E); a Houdini-to-UE project bakes temperature and noise attributes into an Alembic that drives the material — [Epic forums](https://forums.unrealengine.com/t/lava-in-unreal-engine-personal-r-d-project-houdini-to-unreal/1418187/5).

### Inferences
- The mod's current look (domain-warped fBm → ramp) is essentially family (a). The strongest single change toward "reads as lava" is family (b): make the dominant structure dark plates with glow confined to thin seams, so most of the surface area is dark and only ~10-25 % emits. fBm should be demoted to (1) a warp of the Voronoi domain to rag the borders and (2) a low-frequency temperature/coverage field.
- Complementary's approach (brightness-derived emission, unlit, pixel-snapped noise) is the cheapest fallback and is consistent with a pixel-art base texture.

### Gaps
- No technical breakdowns found for Teardown, Doom Eternal, Elden Ring/Dark Souls, Diablo IV, Path of Exile, SEUS, BSL, Photon or Iterration lava (searches returned nothing usable within budget). Do not attribute specific techniques to these titles.
- iq has no dedicated "lava" article located; Shadertoy pages are JS-rendered and could not be read directly (only ports).
- Tanner Helland's Kelvin→RGB article returned HTTP 403; Mitchell Charity's table was not fetched.

## Crust: cooled plates that crack and drift

### Takeaway
Use Voronoi plates with a *true* edge distance (iq two-pass, 9+25 cells) rather than F2−F1, rag the borders with a cheap warp, drive seam width by a low-frequency "pull-apart" noise, and let crust coverage rise with a cooling coordinate (distance downstream/from source). Real lava crust tears when it moves faster than the melt can heal it, forms slabs that break and overturn, and transitions from smooth to rough with distance from the vent.

### Cited Findings
- F2−F1 is "not a distance really, as it expands and contracts depending on the distance between the two cell points", so thresholding it gives uneven line widths; the correct measure is distance to the bisector between the nearest point and its neighbours. — [iq: Voronoi edges](https://iquilezles.org/articles/voronoilines/)
- iq two-pass algorithm: pass 1 finds nearest feature point over 3×3 cells; pass 2 over the 5×5 cells around that nearest cell computes `d = dot(0.5*(mr + r), normalize(r - mr))` and takes the min; 34 cell evaluations total; border mask `1 - smoothstep(0.0, 0.05, d)`. A single-pass version is left as future work. — [iq: Voronoi edges](https://iquilezles.org/articles/voronoilines/)
- Magma shader: seam width modulated by a noise field (wider = hotter where plates pull apart), plus intra-plate secondary cracks that are thinner and cooler; borders warped by noise to look ragged. — [shadcn Magma shader](https://www.shadcn.io/shaders/magma-shader)
- Geology: pāhoehoe ropiness forms as shear strain accumulates while lava moving downstream drags the cooling crust; slabby pāhoehoe is jumbled plates of crust that broke and overturned; crust tears when it moves faster than the underlying lava can heal the tear. — [USGS Volcano Watch: pāhoehoe and ʻaʻā](https://usgs.gov/news/volcano-watch-pahoehoe-and-aa-lava-flows); [NPS: Lava flow forms](https://home.nps.gov/articles/000/lava-flow-forms.htm)
- Cooling with distance: pāhoehoe→ʻaʻā surface transitions begin 0.5–4 km from the vent (one Kīlauea flow at 1.9 km) and take 1.5–7 km; causes include steeper slope or continuous heat/gas loss with distance. — [Cashman et al. 1999](https://pages.uoregon.edu/cashman/pdfs/Cashmanetal1999.pdf); [USGS PP1801 ch.9](https://pubs.usgs.gov/pp/1801/downloads/pp1801_Chap9_Cashman.pdf)
- A cooled crust insulates the molten interior; brittle lava's skin bursts into plates with molten lava oozing through cracks; lava entering cracks makes crack walls glow. — [USGS image: lava emerges under crust](https://www.usgs.gov/media/images/lava-emerges-under-crus); [USGS image: lava in cracks](https://www.usgs.gov/media/images/lava-flowing-preexisting-cracks-and-cavities)
- Nature Manufacture exposes heat sliders to "cool areas or stop heating points", and supports painting frozen lava via vertex colour. — [80.lv](https://80.lv/articles/making-lava-for-games/)

### Inferences
- Concrete GLSL (cost ≈ 34 hash2 calls + 1–2 value-noise octaves for warp):
  ```glsl
  // p: world xz * plateScale (≈ 1.5–3 plates per tile)
  vec2 q = p + 0.35*vec2(vnoise(p*1.7), vnoise(p*1.7+17.0)) - 0.175; // rag borders
  vec3 v = voronoiEdge(q, t);        // x = edge dist, yz = nearest cell id
  float pull = vnoise(p*0.4 + t*0.01);           // low-freq "rift" field
  float w = mix(0.015, 0.09, pull) * (1.0 - cool); // seams close as lava cools
  float seam = 1.0 - smoothstep(0.0, w, v.x);
  float seamHeat = seam * (0.6 + 0.4*pull);       // wide seams hotter
  ```
  Use the cell id hash for per-plate variation (age/darkness, slight tilt for specular, secondary-crack orientation).
- Secondary cracks inside plates: a second, smaller-scale Voronoi edge (or a cheaper single-pass F2−F1 at 2–3× frequency, since thin hairlines tolerate uneven width) masked by plate-id hash so only ~30 % of plates show them, at lower temperature. Cost +9 cells if F2−F1.
- Plate motion: advect the Voronoi *domain* along the flow (p − flowDir·t·speed) and give feature points a tiny orbit (radius ≤ 0.1 cell, period tens of seconds). Because Voronoi cells are rigid-looking, translating the domain makes plates drift as units, which is what reads as crust (unlike flow-map-crossfaded noise, which shears and smears).
- Breaking/reforming: keep a slowly scrolling "age" per cell, e.g. `age = fract(hash(id) + t/period)`; seam width grows with a `smoothstep` near age≈1 (plate rifts open) then the cell id is re-hashed per period, so plates occasionally split rather than everything breathing in sync. Stagger by hash to avoid global pulsing.
- Crust coverage vs cooling: compute `cool` from a cheap source-distance proxy. On a tile grid without a solver, the Java side can upload a small per-tile texture (e.g. BFS distance from "source" lava tiles / from lava-tile edges, or distance from the nearest non-lava tile); in-shader `cool = smoothstep(0, D, dist)` mixed with low-freq noise. Near banks (lava meeting stone) crust should be thicker; mid-channel hotter.

### Gaps
- No source found for how specific games animate plate splitting; the "age re-hash" scheme above is untested.

## Emissive temperature ramps (blackbody, HDR, avoiding "orange soup")

### Takeaway
Map a *temperature* field (not a colour index) through a blackbody fit, and separately scale *intensity* steeply with temperature, so cool crust is near-black, warm seams dull red, and only the hottest cores reach yellow-white. Real lava colour bands per USGS: red ≈600–800 °C, orange ≈800–1000 °C, yellow ≈1000–1200 °C.

### Cited Findings
- USGS: yellow ≈ 1,000–1,200 °C; orange ≈ 800–1,000 °C; red ≈ 600–800 °C. — [USGS FAQ: How hot is a Hawaiian volcano?](https://www.usgs.gov/faqs/how-hot-hawaiian-volcano); older USGS CVO page gives orange-to-yellow above ~900 °C and dark-to-bright cherry red ~630 °C — [USGS CVO archive](https://webarchive.library.unt.edu/eot2008/20081105225334/http://vulcan.wr.usgs.gov/Outreach/AboutVolcanoes/how_hot_is_a_volcano.html) (sources disagree on thresholds; colour is a rough guide).
- Metalworking "red heat" scale: cherry red 815–870 °C, orange 982–1,092 °C, yellow 1,093–1,258 °C (not lava-specific, not standardised). — [Wikipedia: Red heat](https://Www.Wikipedia.org/wiki/Red_heat)
- Compact GLSL blackbody fit (from Trinity), valid 1000–40000 K, rational function `m[0]/(T + m[1]) + m[2]` with two coefficient matrices split at 6500 K; for T ≤ 6500: `m = mat3(vec3(0,-2902.1955373783176,-8257.7997278925690), vec3(0,1669.5803561666639,2575.2827530017594), vec3(1,1.3302673723350029,1.8993753891711275))`; clamp to [0,1]. — [Gist: colorTemperatureToRGB](https://gist.github.com/jamornsriwasansak/42a43d69c51a10f59d2b90d993faf6b4)
- Blender replaced its blackbody code with a faster Cycles fit, piecewise per channel over ~800–12000 K, accurate to 8-bit; EEVEE uses a precomputed LUT over 965–12000 K. — [Blender commit](https://developer.blender.org/rB77062e8bbb09049ac76d210bacb9b0945bad783e); [Blender manual: Blackbody node](https://docs.blender.org/manual/en/dev/render/shader_nodes/color/blackbody.html)
- Ground truth: integrate Planck's law 380–780 nm against CIE colour-matching functions → XYZ → RGB; use to validate fits or bake a LUT. — [Scratchapixel: Blackbody](https://scratchapixel.com/lessons/cg-gems/blackbody/blackbody.html)
- zubetto's real-time blackbody separates luminance and chromaticity; output is linear sRGB and can go negative (out of gamut) at low temperatures. — [zubetto/BlackBodyRadiation](https://github.com/zubetto/BlackBodyRadiation)
- Magma shader ties brightness to temperature (800 K dull red → 2000 K yellow-white) and multiplies by a separate `intensity`; crust colour is a separate parameter, not on the ramp. — [shadcn Magma shader](https://www.shadcn.io/shaders/magma-shader)
- Complementary sets very high emission from luminance (`lum*7.48+0.5`) and relies on the pipeline's bloom/tonemap. — [Complementary lava.glsl](https://github.com/ComplementaryDevelopment/ComplementaryReimagined/blob/main/shaders/lib/materials/specificMaterials/terrain/lava.glsl); Nature Manufacture says glow intensity depends mainly on bloom strength — [80.lv](https://80.lv/articles/making-lava-for-games/)

### Inferences
- Recommended mapping (cheap, no LUT): temperature field `T01` in [0,1] → Kelvin `K = mix(700, 1500, T01)`; chroma from a 1D texture baked on the Java side from Planck/CIE (e.g. 64×1 RGBA, one fetch) — that sidesteps the 1000 K clamp of the Trinity fit, which flattens everything below 1000 K to the same orange. Intensity from Stefan–Boltzmann-like falloff: `I = pow(K/1500.0, 4.0..8.0)` (physical radiance in the visible band rises much faster than T⁴ at these temperatures, so an exponent of 6–10 is closer to the visual effect). This automatically gives near-black at 700 K and keeps orange from flooding everything.
- Anti-"orange soup" rules: (1) area budget — most pixels crust (dark, 0.02–0.06 albedo, slightly desaturated brown/grey), seams ~10–25 %, yellow-white cores < 3 %; (2) hue must move with brightness (dark→deep red→orange→yellow→near-white), never an orange tint scaled by brightness; (3) let the hottest cores desaturate toward white before tonemapping clips; (4) keep crust colour off the ramp (separate albedo lit by scene light + a little red underglow), as Magma does.
- For a non-HDR LDR pipeline (GL2, likely RGBA8), emulate HDR by computing in linear, applying a simple Reinhard/exposure curve per channel so channels saturate in order R→G→B, producing the natural red→yellow→white progression.

### Gaps
- Tanner Helland's per-channel Kelvin formulas and Mitchell Charity's table could not be retrieved (403 / not fetched); verify any numbers from those against Scratchapixel before use.
- No source found for an exact exponent mapping blackbody temperature to perceived lava brightness.

## Surface relief: normals, crust specular/sheen, glow through cracks, Fresnel

### Takeaway
Crust should be the only part that reacts to scene light: give it a height (plate dome + fine noise, falling into the seams) and derive normals from that height; add a weak, slightly glossy specular on cooled plates; let seam glow "bleed" a short distance onto plate edges (crack walls glow). Production lava uses normal + height + emission maps and a rim light; bloom does the leak.

### Cited Findings
- Nature Manufacture: single normal map; emission × height drives intensity; rim light at edges/sharp angles; emission varies with inclination. — [80.lv](https://80.lv/articles/making-lava-for-games/)
- Catlike Coding flow: sample a derivative-plus-height map, sum derivatives across phases, normal `N = normalize(vec3(-dx, -dy, 1))`; wave height scale can be modulated by flow speed `h = |v|·s·Hmod + Hconst`. — [Catlike Coding: Texture Distortion](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)
- Lava flowing into cracks makes the crack sides glow (real-world observation). — [USGS image](https://www.usgs.gov/media/images/lava-flowing-preexisting-cracks-and-cavities)
- Complementary disables directional shading entirely on lava (it is treated as self-lit). — [Complementary lava.glsl](https://github.com/ComplementaryDevelopment/ComplementaryReimagined/blob/main/shaders/lib/materials/specificMaterials/terrain/lava.glsl)

### Inferences
- Height without extra noise calls: `h = smoothstep(0.0, wEdge, edgeDist)` (plates dome up away from seams) `+ 0.15*fineNoise`. Normals via `dFdx/dFdy` of `h` (GLSL 1.20 has derivatives only with `GL_OES_standard_derivatives`/desktop GL 2.0+ — desktop GL2 fragment shaders do support `dFdx`) — zero extra noise evaluations, but 2×2-quad blockiness; acceptable at 16–32 px-art scale and arguably on-style. Analytic alternative: Voronoi already gives the vector to the nearest bisector; its direction is a free in-plane gradient for the dome.
- Crust shading: Lambert × dark albedo + Blinn-Phong spec (power ~16–40, strength 0.05–0.15) on crust only, masked by `1-seam`; per-plate roughness from cell hash so some plates glint (glassy fresh crust) and older ones are matte. Fresnel (Schlick, F0≈0.04) mostly matters at grazing views in an FPS like Delver — use it to brighten crust spec at distance, which also helps the floor read as a hard surface rather than glowing fog.
- Glow leak onto crust: `emitEdge = exp(-edgeDist / leakWidth)` with leakWidth ≈ 2–3× seam width, coloured at a lower temperature than the seam core; this is the cheap substitute for bloom when the pipeline lacks one, and it makes cracks look deep rather than painted.
- Underglow tint: add `0.02–0.05 × seamColour` to crust diffuse so plates look lit from below/around.

### Gaps
- No public source on Fresnel/spec values used by commercial games for lava crust.

## Motion: viscous flow speed, rotation, avoiding pulsing

### Takeaway
Real channel lava moves on the order of 1–3 m/s in channels (ʻaʻā), slower for pāhoehoe; in game terms crust plates should drift slowly and rigidly (translate the domain), with the hot field evolving even more slowly; avoid global synchronous modulation. Two-phase flow-map crossfades cause visible pulsing/flashing on emissive surfaces unless the phase is offset by noise — or avoid crossfades for plates entirely.

### Cited Findings
- Channel velocities of 1–3 m/s inferred from ʻaʻā clinker size, higher than at the flow front; pāhoehoe generally low-velocity and thin. — [Cashman et al. 1999](https://pages.uoregon.edu/cashman/pdfs/Cashmanetal1999.pdf); [USGS Volcano Watch](https://usgs.gov/news/volcano-watch-pahoehoe-and-aa-lava-flows)
- Flow-map technique first described by Alex Vlachos (Valve), "Water Flow in Portal 2", SIGGRAPH 2010. — [Catlike Coding](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)
- Two-phase formulas: `p = fract(t + φ)` (φ = 0, 0.5); weight `w = 1 − |1 − 2p|` so wA + wB = 1; `uv' = (uv − v·s·(p + f))·tiling + φ + (t − p)·j` with jump j ≈ 0.2–0.25 changing UVs only between phases; time offset `t = Time·speed + noise` spreads the fade timing into an organic wave instead of uniform pulsing. — [Catlike Coding](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)
- Flow-map resets produced visible flashing and jumps on emissive lava; scaling/accelerating the surface gave unpredictable results. — [80.lv](https://80.lv/articles/making-lava-for-games/)
- nimitz Lava rotates per-octave gradients by `t*6 - (0.05x + 0.03y)*40` and uses time scale 0.04 — the rotation is what produces the characteristic swirl. — [Godot port](https://godotshaders.com/shader/lava-shader/)
- Magma: slow orbits of feature points + whole-pattern drift; plates slide against each other. — [shadcn Magma](https://www.shadcn.io/shaders/magma-shader)
- Complementary Nether lava scroll speed: `frameTimeCounter * 0.012` in noise-texture UV units. — [Complementary lava.glsl](https://github.com/ComplementaryDevelopment/ComplementaryReimagined/blob/main/shaders/lib/materials/specificMaterials/terrain/lava.glsl)

### Inferences
- Speed targets at Delver scale (1 tile ≈ 1 unit, a dungeon pool not a volcanic channel): plate drift 0.02–0.08 tiles/s along the current; feature-point orbit ≤ 0.1 cell at periods 20–60 s; heat field evolution ≥ 30 s timescale. Faster than ~0.1 tile/s reads as water.
- Rotation: no swirling/rotating noise for the crust — rotation is what makes nimitz-style lava read as "generic swirling noise". Allow plates only to translate and very slightly rotate per-cell (≤ a few degrees, via the orbiting feature points).
- Avoid pulsing: replace the two-phase crossfade for the plate layer with pure domain translation (no reset needed because Voronoi is infinite and aperiodic in practice); keep the flow-map crossfade (if at all) only for the low-contrast molten layer visible in seams, with noise-offset phase per Catlike. Any "breathing" of seam brightness should use per-cell hashed phases, never a global `sin(t)`.
- For channels with a direction, a per-tile flow vector (uploaded small texture, or derived from tile neighbours on the Java side) feeding `p -= flow * t * speed` gives coherent drift; at tile boundaries with different flow, a single crossfade between two translated Voronoi evaluations would double cost (~68 cells), so prefer smoothly interpolated (bilinear-sampled) flow and accept slight shear.

### Gaps
- No source found for measured surface velocities of slow pāhoehoe pools/lava lakes; no source on perceptual "too fast" thresholds in games.

## Heat shimmer / haze (brief)

### Takeaway
Heat shimmer is screen-space refraction: offset the scene sample by a small scrolling noise, masked to the region above hot surfaces; keep strength tiny (< 0.01 UV).

### Cited Findings
- Heat haze = sampling the already-rendered frame at a slightly offset coordinate, with a mask to confine it near the ground. — [GameDev.net shaderlab: heat haze](https://gamedev.net/shaderlab/38-heat-haze-distortion/)
- Scroll the distortion texture upward over time, relying on repeat wrap. — [SFML wiki: HeatHazeShader](https://github.com/SFML/SFML/wiki/Source:-HeatHazeShader)
- Godot version: time-animated noise UV, RG as 2D offset × strength, strength recommended below 0.01. — [Godot Shaders: Yoshi's Island shimmer](https://godotshaders.com/shader/yoshis-island-shimmer-heat-haze-distortion/)
- Mask image (non-scrolling) restricts where haze appears. — [TGC forum](https://forum.thegamecreators.com/thread/175042)

### Inferences
- In Delver this needs a post pass with the scene colour texture and a "heat" mask; if the mod already has a post-process stage (it has GTAO/contact-shadow passes per recent commits), haze can reuse a lava mask written from the lava pass plus depth (distort pixels whose view ray passes within ~0.5 units above lava). Cost: 1 noise-texture fetch + 1 scene fetch per masked pixel. Cheap in-surface substitute: jitter the lava's own sample coordinate by a tiny upward-scrolling noise (does not distort what's behind).

### Gaps
- No source on how specific games mask haze to lava volumes.

## Pixel-art-friendly / stylised variants

### Takeaway
Retro lava animated by palette cycling; modern pixel-art-compatible shaders snap noise to the texel grid (Complementary's `floor(worldPos*16)`) and quantise colour to a few ramp steps.

### Cited Findings
- 8-bit era water/lava tiles were animated by cycling colours in the palette rather than redrawing pixels; GrafX2 supports colour-cycling. — [OpenGameArt thread](https://opengameart.org/node/162341)
- Lospec hosts lava-tagged palettes (e.g. a 4-colour lava palette). — [Lospec lava palettes](https://lospec.com/palette-list/tag/lava)
- Complementary pixel-snaps its lava noise to 1/16 block. — [Complementary lava.glsl](https://github.com/ComplementaryDevelopment/ComplementaryReimagined/blob/main/shaders/lib/materials/specificMaterials/terrain/lava.glsl)
- Pixel-art critique: rock/lava boundaries that are too clean-cut look unnatural. — [itch.io thread](https://itch.io/t/4210477/pixel-art-top-down-doom-part-2-rocks-and-lava-nsfw)

### Inferences
- "HD but faithful" option: evaluate the whole lava field at a snapped coordinate `floor(world.xz*R)/R` with R = 32–64 per tile (2–4× the base texture resolution), quantise temperature to ~6–8 steps before the blackbody lookup, and optionally ordered-dither between steps. This also makes the shader ~R²-pixel-coherent, so cost can be cut further by evaluating at lower resolution conceptually (no savings per pixel in a single pass, but no shimmer/aliasing on thin seams).
- Palette-cycle analogue: compute a static temperature field and animate `fract(T + t*k)` through a cyclic palette only in molten regions — the classic cheap look.
- Use the original 16–32 px lava texture's luminance as a low-frequency temperature hint (as Complementary does for emission) so the HD lava keeps the game's recognisable pattern.

### Gaps
- No technical write-up found for lava in specific modern pixel-art games (e.g. Noita, Terraria shaders); not researched within budget.

## Cost summary (researcher synthesis)

### Takeaway
A plates-and-seams lava fits the "few dozen evaluations" budget: ~34 hashes for iq Voronoi edges + 2–4 value-noise for warp/temperature + 1 LUT fetch; nimitz-style flow alone already costs ~30 fetches.

### Cited Findings
- iq Voronoi edges: 34 cell evaluations, >100 fps at 1280×720 on a laptop GPU (article era). — [iq](https://iquilezles.org/articles/voronoilines/)
- nimitz Lava: 6 octaves × (1 + 4 gradient) noise-texture fetches. — [Godot port](https://godotshaders.com/shader/lava-shader/)
- Magma (Voronoi plates + Planck seams): ≈1.4 ms at 720p on M2 Max. — [shadcn Magma](https://www.shadcn.io/shaders/magma-shader)

### Inferences
- Suggested budget: Voronoi edges 34 hashes; secondary F2−F1 cracks 9; border warp 2 vnoise; temperature/cool field 2 vnoise (or 1 fetch from a small baked noise texture); blackbody 1 fetch; molten-seam detail 2 vnoise (only where seam > 0, via branch — GL2 dynamic branching is coherent enough at plate scale). Hash calls can be replaced by a 64×64 random-vec2 texture fetch uploaded from Java to save ALU.

### Gaps
- No measured timings on GL2-class hardware.
