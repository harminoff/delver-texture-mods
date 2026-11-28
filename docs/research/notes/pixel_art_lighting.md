# Pixel-art-preserving lighting in modern low-res 3D games and Minecraft shader packs: lessons for HD Delver

Research date: 2026-11-28. Primary sources were preferred. Where only secondary or weak sources exist, the note says so. "GL2" below means OpenGL 2.0/2.1 with GLSL 1.10/1.20, the level the libGDX Delver renderer targets.

## Q1. Minecraft shader packs: block-light (torch) lighting, shadows, colored light, handheld light, AO, LabPBR specular, and keeping textures crisp

### Takeaway
Modern packs split lighting into two systems. The sun and moon get a real shadow map. Torches, which Minecraft calls "block light", are lit from the game's baked per-vertex light level, and the newest packs (Complementary Reimagined, Photon, Rethinking Voxels) add a voxelized flood-fill volume for colored torch light, with optional ray-traced occlusion. Pixel crispness comes from snapping lighting inputs (position, normal, shadow lookup coordinate) to the centre of the albedo texel with a derivative-based offset. That trick is cheap, runs per fragment, and works under GL2, so it transfers directly to Delver. The flood-fill volume as the packs implement it needs compute shaders or image stores (GL4.3+). A tile grid lets Delver precompute the same idea on the CPU.

### Cited Findings
**Texel-snapped ("pixel-locked") lighting in Complementary Reimagined**
- Complementary Reimagined ships `shaders/lib/misc/pixelation.glsl`. Its header comment reads "Thanks to Nestorboy … Computes axis-aligned screen space offset to texel center", links the Unity forum thread "The Quest for Efficient Per-Texel Lighting" (post 7536023), and says it was "Later tweaked by plazmal". — [Complementary Reimagined source, pixelation.glsl (repo last commit 2026-11-18)](https://github.com/ComplementaryDevelopment/ComplementaryReimagined/blob/main/shaders/lib/misc/pixelation.glsl)
- Algorithm, verbatim in essence:
  - `dUV = (floor(uv*texSize)+0.5)/texSize - uv` is the UV-space vector to the texel centre.
  - Solve the 2×2 system built from `dFdx(uv)` and `dFdy(uv)` (a=dot(dx,dx), b=dot(dx,dy), c=dot(dy,dy)) to convert that UV offset into a screen-space offset. Return 0 when `det <= a*c*0.01`, which covers degenerate or grazing angles.
  - Apply the offset to any interpolated quantity with `TexelSnap(value, off) = value + clamp(dFdx(value)*off.x + dFdy(value)*off.y, -1, 1)`, with overloads for float, vec2, vec3 and vec4.
  - A `PIXEL_SCALE` option scales the texel grid from 4× coarser down to 1/16 (`PIXEL_TEXEL_SCALE` 4.0 … 0.0625).
  - The repo search shows `TexelSnap` is consumed in `lib/lighting/mainLighting.glsl`.
  — [pixelation.glsl](https://github.com/ComplementaryDevelopment/ComplementaryReimagined/blob/main/shaders/lib/misc/pixelation.glsl)
- The original technique thread names the approach "texel space shading" / "object space rendering" and discusses snapping world position to the nearest texel in the fragment shader. — [Unity forum: The Quest for Efficient Per-Texel Lighting](https://discussions.unity.com/t/the-quest-for-efficient-per-texel-lighting/700574)
- Users describe Complementary's shadows as pixelated and aligned to the pixel grid of whatever they fall on. They contrast this with Bedrock Vibrant Visuals shadows, which only align to block-sized pixels. — [Minecraft Feedback post "Actually pixel consistent shadows"](https://feedback.minecraft.net/hc/en-us/community/posts/37763017828877-Actually-pixel-consistent-shadows-Vibrant-Visuals); a related bug report [MCPE-216759](https://mojira.dev/MCPE-216759) points at pixelation.glsl as the reference implementation that adapts to texture resolution.
- Mojang/Microsoft's own Vibrant Visuals exposes a "blocky shadows" style that quantizes shadows to a configurable texel size. This shows first-party adoption of the same aesthetic. — [Microsoft Learn: Vibrant Visuals shadows customization](https://learn.microsoft.com/en-us/minecraft/creator/documents/vibrantvisuals/shadowscustomization)
- A Godot community shader applies texel snapping to both the lighting vertex position and NORMAL, then posterizes the lighting. A forum thread notes that the normal must be snapped with the same formula or shading still varies inside a texel. — [godotshaders: Texel Space Quantization](https://godotshaders.com/shader/texel-space-quantization/); [Godot forum: Problems with per texel shading](https://forum.godotengine.org/t/problems-with-per-texel-shading/126791)

**Colored block light via voxelization and flood fill**
- Complementary's light volume is `voxelVolumeSize = (N, N/2, N)`, where N is the `COLORED_LIGHTING_INTERNAL` option (Y is capped at 256). Voxels store block IDs as `uint` read with `texelFetch(voxel_sampler, …)`. Dropped-item and entity lights are encoded with ID offsets of 4096 and 8192, so moving emitters enter the same volume. — [lightVoxelization.glsl](https://github.com/ComplementaryDevelopment/ComplementaryReimagined/blob/main/shaders/lib/voxelization/lightVoxelization.glsl)
- Propagation runs in a compute pass (`shadowcomp.glsl`, `layout(local_size_x=8,y=8,z=8)`). It writes `image3D floodfill_img` / `floodfill_img_copy` in a ping-pong scheme: each frame reads the previous frame's volume, re-offset for camera movement, and writes the other copy. Light sources are forced to alpha 1, and the result is clamped "to prevent a random NaN from consuming the volume". The light is therefore temporally propagated, one step per frame, rather than solved in one pass. — [shadowcomp.glsl](https://github.com/ComplementaryDevelopment/ComplementaryReimagined/blob/main/shaders/program/shadowcomp.glsl)
- Sampling uses trilinear `texture(ff_sampler, pos)`. An optional `ACT_CORNER_LEAK_FIX` path filters manually from `texelFetch` to stop light leaking around corners. — [lightVoxelization.glsl](https://github.com/ComplementaryDevelopment/ComplementaryReimagined/blob/main/shaders/lib/voxelization/lightVoxelization.glsl)
- The repo also has separate voxelizations for reflections and puddles (`reflectionVoxelization.glsl`, `puddleVoxelization.glsl`) and a colored-light fog (`coloredLightFog.glsl`). — [Complementary repo tree](https://github.com/ComplementaryDevelopment/ComplementaryReimagined)
- Rethinking Voxels (gri573) is "Complementary Reimagined by EminGT, with voxelisation, ray traced occlusion checks and coloured flood fill block light by gri573". It needs Minecraft 1.19.2+ and Iris. It has a Per-Pixel Lighting toggle that drops the sharp ray-traced shadows on weaker hardware. — [rethinking-voxels GitHub](https://github.com/gri573/rethinking-voxels); toggle detail from a third-party listing, [feed-the-mods](https://www.feed-the-mods.com/rethinking-voxels/)
- Photon (sixthsurge) uses a flood-fill algorithm for colored lighting. It is enabled in the Ultra profile and requires Iris. — [shaderLABS wiki: Photon](https://shaderlabs.org/wiki/Photon)

**Handheld light**
- Complementary's `GetHeldLighting` has no shadow map and no ray. It takes the held item's light level (0–15) and subtracts distance from the eye, with the eye position offset up 0.7 and distance multiplied by 1.33. The result goes through the same "smooth lightmap" tone curve used for block light and is squared (`pow2(heldLight*color)`). Colored-lighting mode looks up a per-item colour. A "Subtle" mode multiplies the result by 0.065. — [heldLighting.glsl](https://github.com/ComplementaryDevelopment/ComplementaryReimagined/blob/main/shaders/lib/lighting/heldLighting.glsl)

**LabPBR (specular/normal maps, as found in many resource packs)**
- `_n` texture: R/G hold the normal in DirectX (Y−) convention, B holds linear material AO (0 = fully occluded), A holds height (0 = 25% depth, 255 = surface; min 1 recommended for POM).
- `_s` texture: R is perceptual smoothness (roughness = (1−s)²). G holds F0 linear 0–229 (229 ≈ 90%), 230–237 hardcoded metals, 255 albedo-as-F0 metal. B is porosity (0–64) or SSS (65–255). A is emission 0–254, with 255 ignored.
- Only R and G of `_s` are required for a pack to count as LabPBR-ready. The current version is v1.3 (F0 now linear).
- Source: [shaderLABS: LabPBR Material Standard](https://shaderlabs.org/wiki/LabPBR_Material_Standard)

### Inferences
- **Texel snapping is the single most transferable technique.** It runs per fragment, needs only `dFdx`/`dFdy` (core in GLSL 1.10 fragment shaders; GLES2 needs `OES_standard_derivatives`) and a uniform for the texture or atlas size, because `textureSize()` is GLSL 1.30+. It applies to any interpolated lighting input in HD Delver's per-wall and per-sprite shaders: world position fed to torch-direction and shadow tests, normals, and screen-space shadow or AO lookup coordinates. Every effect then quantizes to the source texture's pixel grid and does not swim across it. With HD (16× and up) Minecraft textures, `PIXEL_SCALE`-style coarsening, for example snapping to a 16- or 32-texel grid per tile, can keep lighting at "Delver resolution" while the albedo stays HD.
- **In a pure post-process filter, texel snapping is not possible.** Atlas UVs are gone by then, unless the scene pass writes a UV or texel-ID buffer. The snapping therefore belongs in the geometry shaders, with post effects sampling inputs that were already snapped.
- **Delver can precompute the flood-fill colour volume on the CPU.** Static torches on a tile grid make the GPU ping-pong unnecessary. A BFS over tiles with per-channel decay, stored as a tiny 2D texture (tilesX × tilesZ, with height packed or ignored) or a GL1.2-core 3D texture, can be sampled in the wall shader. Nearest filtering gives one light value per tile (very retro). Bilinear filtering plus texel snapping gives smooth but pixel-locked light.
- **Corner leaks are the known artifact.** Complementary needed a manual filtered fetch for them. On a tile grid the walls are known, so the filter can mask out wall-tile samples.
- **Handheld light the Complementary way is shadowless, distance-falloff-only light from the eye.** It is essentially free and consistent with Delver's existing look.

### Gaps
- BSL, SEUS (PTGI) and Sildur's block-light and handheld implementations were not fetched. Treat any claim about them as unverified. Common knowledge, unverified here: BSL relies on the vanilla lightmap plus a sun shadow map, and SEUS PTGI path-traces against a voxelized scene.
- Exactly which mainLighting inputs Complementary snaps (position, normal, shadow coordinate) was not read line by line. Only the file-level usage was confirmed.
- The Photon flood-fill source was not read.

## Q2. Teardown (Dennis Gustafsson): voxel-volume ray marching, shadows, AO, temporal accumulation

### Takeaway
Teardown keeps a world-sized 1-bit volume and ray-marches it for shadows, AO, specular occlusion and fog. It uses one or two stochastic rays per pixel with blue noise, then a depth/normal-aware spatial blur and temporal reprojection. It mixes short screen-space traces for fine detail with voxel traces for long range. The architecture needs 3D textures, motion vectors and a large GPU budget, so it is not GL2-cheap. Some lessons do transfer: a coarse occupancy grid for shadows, a screen-space-then-grid hybrid, light-position jitter to hide grid blockiness, and the fact that blurry reflections hide artifacts.

### Cited Findings
- Gustafsson's prototype (2018) moved to "full raytracing in voxel space instead of the screen space counterpart":
  - The shadow volume is binary (no material data) at 5 cm voxels over a 100×100×25 m world, about 292 MB with 1-bit packing and 20 cm / 40 cm mips.
  - Moving objects are re-rasterized on the CPU with `glTexSubImage3D`.
  - Fixed-step tracing leaks light, while supercover traversal is exact but slower.
  - Sharp shadows reveal the voxel grid at shallow angles, so the light position is jittered over a 30 cm radius.
  - AO with 5 rays per pixel showed acne. A normal offset fixes the acne but loses detail, so the ray traces a short distance in screen space first, then switches to voxel space. Lights and volumetric fog use the same hybrid.
  - Where SSR misses, reflections fade to black, since the voxel data has no surface information. "Blurry reflections hide voxel artifacts better than sharp ones."
  - About 9 ms at 1080p on a GTX 1080 for roughly 10 lights with fog, soft shadows, AO and reflections, including denoising.
  — [blog.voxagon.se, "From screen space to voxel space", 2018-10-17](https://blog.voxagon.se/2018/10/17/from-screen-space-to-voxel-space.html)
- Frame analysis of the shipped game (Steven Wittens):
  - The G-buffer is albedo, normal, material, velocity and linear depth.
  - Objects are 8-bit palette-indexed 3D textures, ray-marched inside rasterized bounding boxes, with 2×2×2 and 4×4×4 mips for empty-space skipping.
  - A 1-bit world shadow volume, each texel covering 2×2×2 voxels (e.g. 1752×100×1500, 262 MB), drives shadows, AO, reflections and puddle masks.
  - Emissive voxels do not emit. Placed lights with proxy meshes do, each casting one stochastic shadow ray per pixel to a random point on the light.
  - AO uses 2 cosine-weighted rays per pixel plus a one-voxel screen-space step.
  - Noise comes from a static blue-noise texture combined with Roberts R-sequences.
  - Diffuse denoising is a depth- and normal-weighted spiral blur, then temporal blending with motion-vector reprojection, then albedo is applied.
  - Volumetrics run at half resolution. Transparency uses screen-door dithering, smoothed by a 2×2 jittered downscale/upscale and TAA.
  - Bloom is a thresholded half-res Gaussian pyramid.
  — [acko.net, "Teardown Frame Teardown"](https://acko.net/blog/teardown-frame-teardown/)
- Gustafsson's 2024 summary notes Teardown stores every shape as a dense, uncompressed regular 3D voxel grid. — [blog.voxagon.se year summary, 2024-12-29](https://blog.voxagon.se/2024/12/29/year-summary.html)

### Inferences
- **Delver's tile grid is already a coarse occupancy volume.** A GL2 fragment shader can ray-march a 2D tile map texture (DDA over tiles, 1 texel per tile, wall = 1) from each fragment toward each nearby torch. That gives grid-exact, popping-free torch shadows that do not depend on the screen. It is the Teardown idea reduced to 2D, like GZDoom's 1D maps below, and far more robust than screen-space torch shadows, which fail off-screen and at depth discontinuities.
- **Jitter only if temporal accumulation exists.** Teardown's stochastic single-ray approach needs TAA or a denoiser. Without a history buffer and motion vectors, Delver should use deterministic analytic soft edges instead, such as a distance-to-wall-edge penumbra or a few fixed taps.
- **The screen-space-then-grid hybrid maps onto HD Delver.** Keep the existing screen-space contact shadows and AO for small detail (sprites, voxelized items). Use the tile grid for the long shadow.
- **Bloom pyramid and fog are cheap and GL2-compatible.** The motion blur, TAA and blue-noise dithering stack is costly and blurs pixel art, so it is a poor fit.

### Gaps
- I found no Voxagon post dedicated to Teardown's final lighting denoiser parameters. Shipped-game details come from Wittens' third-party frame capture.

## Q3. Retro FPS, boomer shooters and Doom/Quake source ports: lighting tech and how they keep the low-res look; texel-snapped lighting approaches

### Takeaway
Sector and tile games get dynamic shadows cheaply by exploiting map structure. GZDoom's shadowmaps are 1D per-light maps generated by ray-tracing the 2D linedef map on the GPU, which is the closest analogue to Delver's tile grid. Quake ports keep baked lightmaps and add GPU lightmap updates, palette quantization and dithering for authenticity. Prodeus reportedly lights at high resolution and pixelates afterwards. The texel-space family (Unity per-texel lighting, Godot quantization, t3ssel8r-style, "Texel Splatting") quantizes lighting to the texture or world texel grid. Applied per texel rather than in screen space, it is stable and has no popping.

### Cited Findings
**GZDoom**
- GZDoom shadowmaps are one-dimensional per light rather than 2D. The goal is real-time shadows from all lights without baked lightmaps, since 2D shadow maps would force choosing which lights cast shadows.
- Ceiling and floor limitations are the stated trade-off. Only one-sided lines and polyobjects block, not sector height differences.
- The developer's stress test: about 60 lights dropped roughly 115 to 70 fps on a GeForce GTX 550 Ti.
- These are forum sources (2017-era threads) and dated.
- Sources: [ZDoom forum: Shadowmaps for GZDoom](https://forum.zdoom.org/viewtopic.php?p=983376); [follow-up post](https://forum.zdoom.org/viewtopic.php?p=983519); [Doomworld comment on cost](https://www.doomworld.com/forum/post/1763259)
- GLDEFS has a per-light `noshadowmap` flag, and the menu has an "enable shadowmaps" option. Mappers argue for per-light opt-in. — [ZDoom forum thread](https://forum.zdoom.org/viewtopic.php?p=983830); [ZDoom Wiki: GLDEFS](https://zdoom.org/wiki/GLDEFS) (fetch failed this session; flag name from search snippet)
- ZDRay is a separate baked-lightmap tool for GZDoom. — [ZDoom Wiki: ZDRay](https://zdoom.org/wiki/ZDRay); [Doom Wiki: ZDRay](https://doomwiki.org/wiki/ZDRay)

**Ironwail (Quake)**
- Ironwail is a QuakeSpasm fork that moves culling and lightmap updates to the GPU. It requires OpenGL 4.3 (compute, instancing, persistent mapping, indirect multi-draw, bindless).
- It adds lightmapped liquids, lightstyle interpolation (smooths animated light such as pulsing styles), higher-precision colour and depth buffers to reduce banding, and real-time palettization with optional dithering "for a more authentic look".
- Source: [Ironwail GitHub README](https://github.com/andrei-drexler/ironwail)
- A forum thread mentions N64-style dithering options and a palette mode closer to Quake's software renderer. — [Doomworld thread](https://test.doomworld.com/forum/topic/126152-ironwail-the-superfast-quakespasm-fork-is-here)

**Prodeus (weak source)**
- Built on a custom Unity SRP. Lighting is reportedly computed at high resolution and the framebuffer then quartered through a mosaic filter, holding 60 fps. — [foro3d article, 2026-05-30](https://foro3d.com/en/2026/mayo/prodeus-y-el-pixelado-dinamico-en-unity-como-un-custom-srp-revive-los.html). Low-confidence aggregator; I found no developer primary source. Kotaku's description is that it replicates old-FPS looks "with modern graphical techniques". — [Kotaku](https://kotaku.com/prodeus-is-a-shooter-that-tries-to-replicate-the-look-o-1830698085)

**Texel-space / stable 3D pixel art**
- "Texel Splatting: Perspective-Stable 3D Pixel Art" (Dylan Ebert, arXiv, March 2026) renders into a cubemap from a probe whose origin is snapped to a world grid, shades per texel, then splats to screen. Effects applied per texel (posterization, outlines, lighting) inherit the stability. Screen-space effects such as bloom remain camera-dependent. It cites t3ssel8r's "3D pixel art rendering in Unity" video as prior work. — [arXiv 2603.14587](https://arxiv.org/html/2603.14587v1)
- Blender Studio's write-up on 3D pixel art covers producing the look in Blender. — [Blender Studio blog](https://studio.blender.org/blog/3d-pixel-art-in-blender)
- An 80.lv interview covers Project Shadowglass's fully 3D pixel-art look. — [80.lv](https://80.lv/articles/interview-how-project-shadowglass-creates-its-impossible-fully-3d-pixel-art-look) (not fetched)

### Inferences
- **The 1D shadowmap is a strong design precedent for Delver.** GZDoom traces the 2D map per light. Delver could precompute, per static torch, a 1D angular visibility map (e.g. 256 or 512 texels, distance to nearest wall tile per angle) on the CPU at level load or on the GPU once. All torch maps pack into one 2D texture (row = torch), which is GL2-friendly: fetch with `texture2D` and compare against fragment distance. It shares GZDoom's limits (no vertical occlusion), which suits a mostly single-height tile dungeon.
- **Quantize the light, not just the texture.** Ironwail's palette-plus-dither and the posterization in texel-space shaders show that banding lighting into a few levels, ideally per snapped texel, reads as "pixel art lighting". Smooth gradients read as "modern filter over retro". Ordered (Bayer) dithering in a GL2 post pass is cheap, but it must be screen-locked. Texel-locked dither is more stable under motion when done in the geometry shader with snapped UVs.
- **Screen-space effects cannot be pixel-stable.** Per Ebert's note, bloom, haze, SSAO and screen-space shadows stay camera-dependent and will shimmer against snapped texels. Keep them low-contrast or low-frequency, or derive their inputs from texel-snapped values.
- **Prodeus-style "light at high res, then mosaic" is cheap** (downsample by an integer factor with nearest filtering) but pixelates everything, which is not what an HD texture mod wants. Texel snapping is the better fit.

### Gaps
- I could not verify primary-source lighting details for Dusk, Ultrakill, Ion Fury (Build/EDuke32 Polymost/Polymer), Amid Evil or Prodeus within the tool budget. Treat any claims about their lighting as unverified. Likely known from training data but not confirmed here: Dusk uses Unity with mostly baked or vertex lighting and point filtering, and Ion Fury runs on EDuke32 with Build-style sector shading and palette lookup.
- t3ssel8r's own explanation is only in YouTube videos, which I did not access. The method attribution is via Ebert's citation.
- The Lone Fungus example was not researched; it is a 2D game, so it is likely irrelevant.

## Q4. Cheap and robust (no popping) versus expensive

### Takeaway
Cheap and robust: texel-snapped per-fragment lighting, CPU-precomputed grid light volumes (flood fill or BFS) sampled as a texture, per-torch 1D angular shadow maps or a tile-grid DDA ray march, eye-anchored handheld light, banded or palettized lighting with ordered dither, and bloom pyramids. Expensive or fragile: stochastic ray-traced shadows with TAA and denoising (Teardown, Rethinking Voxels), per-frame GPU flood fill (needs compute), 2D or cube shadow maps for many lights, and screen-space shadows, which pop at screen edges and depth discontinuities.

### Cited Findings
- Teardown-style lighting depends on denoising and motion-vector temporal reprojection to be usable at 1–2 rays per pixel. — [acko.net](https://acko.net/blog/teardown-frame-teardown/); its cost was about 9 ms on a GTX 1080 at 1080p in the 2018 prototype — [voxagon 2018](https://blog.voxagon.se/2018/10/17/from-screen-space-to-voxel-space.html)
- 2D shadow maps per light cost much more than GZDoom's 1D maps, which forces light selection. Even 1D maps fell from about 115 to 70 fps with 60 lights on a 2011-era GPU. — [ZDoom forum](https://forum.zdoom.org/viewtopic.php?p=983376)
- Complementary's flood fill uses compute (`local_size 8³`) and `image3D` writes, ping-ponged per frame, so it is GL4.3-class. — [shadowcomp.glsl](https://github.com/ComplementaryDevelopment/ComplementaryReimagined/blob/main/shaders/program/shadowcomp.glsl)
- Rethinking Voxels offers dropping per-pixel ray-traced shadows as a performance option. — [feed-the-mods listing](https://www.feed-the-mods.com/rethinking-voxels/)
- Ironwail's GPU lightmap path needs GL4.3. Its palettization and dither feature is a post or shading step with no special API requirement stated. — [Ironwail README](https://github.com/andrei-drexler/ironwail)
- The texel-snap helper uses only derivatives and arithmetic, and returns 0 at degenerate angles to avoid artifacts. — [pixelation.glsl](https://github.com/ComplementaryDevelopment/ComplementaryReimagined/blob/main/shaders/lib/misc/pixelation.glsl)

### Inferences
**GL2 capability flags for HD Delver**
- OK under GL2: `dFdx`/`dFdy`, `texture2D`, small 3D textures (core since GL 1.2; `texture3D` in GLSL 1.10), FBO post passes via the common extension, and float textures only via `ARB_texture_float`. Prefer RGBA8 encoding for light grids.
- Needs GL3+: `textureSize`, `texelFetch`, integer textures. Pass texel size as a uniform and use nearest-filtered `texture2D` at texel centres instead.
- Needs GL4.3: compute and image stores, which per-frame flood fill and Ironwail-style GPU lightmaps require.

**Popping sources to avoid**
- Screen-space torch shadows and AO at screen borders.
- Distance-culled light lists changing which torches contribute. Fade by distance instead of hard culling.
- Temporal accumulation without proper reprojection, which ghosts.
- Hard per-tile light changes without interpolation when the player moves, if the grid volume is camera-relative. Delver's static, level-space grid avoids this.

**Recommended priority for HD Delver**
1. Texel-snap the position, normal and lighting inputs in wall and sprite shaders. Snap to the HD texel, or to a coarser "logical pixel" grid such as 16 or 32 per tile.
2. Use a CPU-built per-torch visibility source: 1D angular maps, or a tile-map texture DDA in shader. This replaces or backs up screen-space torch shadows.
3. Optionally add a CPU flood-fill colour grid texture for coloured torch, lava and water light bleed, sampled with snapped positions.
4. Optionally band the lighting into N levels with texel-locked ordered dither.
5. Keep bloom, haze and SSAO low-frequency, and accept that they are not pixel-locked.
6. Use LabPBR `_s` smoothness and F0 for floor-reflection strength, `_n` B channel for AO, and `_s` A channel for emissive masks in converted packs.

### Gaps
- No measured GL2-hardware numbers were found for the cheap techniques above. Cost claims are inferred from their structure (a handful of texture fetches and ALU work per fragment).
