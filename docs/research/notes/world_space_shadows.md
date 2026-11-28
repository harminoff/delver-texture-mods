# World-space shadow techniques for HD Delver (tile grid, static point lights, GL 2.x / GLSL 1.20)

Scope: shadows from walls, floors, ceilings and props that do not depend on the camera, for a 2D tile grid (up to about 64x64) where each cell has a floor and a ceiling height, with static point torches (range about 3-8 tiles). Target: libGDX + LWJGL2, GLSL ~1.20, FBOs; float and depth textures are not guaranteed; no compute.

Notation used below: "GL2-safe" means RGBA8 textures + FBO + GLSL 1.20 only. Anything else is flagged.

---

## 1. Tracing shadow rays through a tile height/occupancy texture (2D DDA in the fragment shader)

### Takeaway
This fits Delver best. A 64x64 grid is one 16 KB RGBA8 texture. A shadow ray of 8 tiles crosses at most about 16 cells, so the cost is a short, fixed-cap loop of texture fetches and compares per light per pixel. Because the level is a heightfield-like grid, each cell test is exact (no stepping misses). Results are camera-independent by construction, and opening a door is a single-texel `glTexSubImage2D`.

### Cited Findings
- Amanatides & Woo traversal: initialisation finds the start cell (X, Y), `stepX/stepY` (+1/-1 from the ray direction's sign), `tMaxX/tMaxY` (the t at which the ray crosses the first vertical or horizontal cell boundary), and `tDeltaX/tDeltaY` (the t needed to cross one cell width). The inner loop steps along whichever axis has the smaller tMax, adds that axis's tDelta, and visits the next cell. It visits every cell the ray touches, in order, with no preferred axis. — [Amanatides & Woo 1987, "A Fast Voxel Traversal Algorithm for Ray Tracing"](https://www.eecs.yorku.ca/~amana/research/grid.pdf)
- Cost per step: "two floating point comparisons, one floating point addition, two integer comparisons and one integer addition per iteration". Initialisation costs 33 FP ops when the origin is inside the grid and up to 40 otherwise. — [Amanatides & Woo 1987](https://www.eecs.yorku.ca/~amana/research/grid.pdf)
- The paper already suggests grid-based shadow-ray caching: "two bits per light source per voxel (one indicating that the voxel is completely in shadow, the other indicating that nothing blocks the voxel from seeing the light source)". — [Amanatides & Woo 1987](https://www.eecs.yorku.ca/~amana/research/grid.pdf)
- GPU voxel engines run an Amanatides–Woo DDA per pixel in shaders. roxlap-gpu uses a two-level DDA (an outer DDA over chunks that skips empty ones, an inner DDA over voxels). Heightmap self-shadow shaders march toward the light and test the heightmap at each step. — [roxlap-gpu scene_dda.wgsl](https://docs.rs/crate/roxlap-gpu/latest/source/shaders/scene_dda.wgsl); [Godot "Heightmap Voxel Traversal"](https://godotshaders.com/shader/heightmap-voxel-traversal/); [Godot "Basic Self-shadowing from Heightmap"](https://godotshaders.com/shader/basic-self-shadowing-from-heightmap/)
- Terrain "ray lighting" (an older, CPU-era technique) checks each point on the ray against the heightmap to decide occlusion. — [GameDev.net, "Ray Lighting: Creating realistic shadows for terrain"](https://archive.gamedev.net/archive/reference/programming/features/raylighting/page2.html)
- Teardown (the shipping game that leans hardest on this idea) keeps a whole-level 1-bit-per-voxel shadow volume. For the Marina level it is a 1752x100x1500 3D texture (262 MB), each 8-bit texel packing 2x2x2 voxels, plus 2 extra MIP levels. It is updated with small mid-frame texture uploads. Each lit pixel casts one shadow ray to a random point on the area light, using blue noise plus R-sequence temporal variation. The result is cleaned by a spiral blur weighted by depth and normal, then reprojected temporal accumulation. — [Steven Wittens, "Teardown Frame Teardown"](https://acko.net/blog/teardown-frame-teardown/)
- Teardown also uses a "sparse" fixed-distance stepping mode that can miss voxels (jagged results), and a "super sparse" mode that takes a few steps per MIP level as a rough cone trace. — [acko.net](https://acko.net/blog/teardown-frame-teardown/). PC Games Hardware reports Teardown's shadow volume at 5 cm resolution with fixed-step ray marching. — [PCGH Teardown tech test (German)](https://www.pcgameshardware.de/Teardown-Spiel-73677/Specials/PC-Game-Test-Benchmark-Voxel-Dynamic-Destruction-1394545/3/)
- Soft-shadow estimate from a march: `res = min(res, k*h/t)`, where h is the clearance distance and t is the distance along the ray. Larger k gives sharper shadows, and k relates to the inverse of the light's angular size. The improved version (Aaltonen) estimates the closest approach between consecutive samples: `y = h*h/(2*ph); d = sqrt(h*h-y*y); res = min(res, d/(w*max(0,t-y)))`. — [Inigo Quilez, "Soft shadows in raymarched SDFs"](https://iquilezles.org/articles/rmshadows/)

### Inferences (implementation design for Delver)
**Data layout (GL2-safe).** Use one RGBA8 texture, `W x H` = the level size (for example 64x64 = 16 KB), with `GL_NEAREST` filtering, no mipmaps, and CLAMP wrap:
- R = floor height, G = ceiling height. Quantise to 8 bits over the level's height range, for example 1/32 tile steps over 8 tiles. If the range is larger, use R+B as a 16-bit pair.
- B = flags: solid wall (floor >= ceiling), door, slope direction (2 bits), or "has prop" (index into a small prop table).
- A = slope rise (or a second height for stairs or slopes).
- Upload it once per level with `Pixmap` and `Texture`. When a door changes state, call `glTexSubImage2D` on a single texel (4 bytes).

**Per-pixel algorithm.**
1. Get the world position P. In Delver's forward shaders, pass world position as a varying; this is cheaper and more precise than reconstructing it from depth. If shadows are a post pass, reconstruct P from the depth buffer with the inverse view-projection. A 24-bit depth buffer is fine at dungeon distances.
2. Offset P by about 0.02 tile along the surface normal (to avoid self-shadowing, the trace equivalent of shadow-map bias).
3. Ray from P to L (the torch position). Run a 2D Amanatides–Woo DDA in XZ (the grid plane). For each cell, the entry and exit t give the ray's height interval `[y(t_in), y(t_out)]`, which is linear in t. The cell occludes if `min(y_in, y_out) < floor` or `max(y_in, y_out) > ceiling`. This is an exact test for flat cells, so there are no "missed thin wall" artifacts like fixed-step marching has.
4. Sloped cells: compare against the plane height at the entry and exit points (`floor + slope·xz`). Since both the ray and the plane are linear inside the cell, testing the endpoints is still exact.
5. Stop when t >= 1 (reached the light) or after `MAX_STEPS`. For an 8-tile radius, `MAX_STEPS = 2*8 + 2 = 18` is enough, since a 2D DDA visits at most |dx| + |dy| + 1 cells.
6. Skip the cell containing P and the cell containing L, or treat them specially: a torch is mounted on a wall cell's face, so start the light end about 0.1 tile out from the wall.

**Cost estimate (inference).** About 18 iterations × (1 texture fetch + about 8 ALU) per light. With about 4 lights touching a typical pixel, that is about 72 fetches per pixel. At 1920x1080 that is about 150M fetches per frame. The texture is tiny and stays in L1, so the fetches are cache-friendly. Reduce cost by:
- (a) Only tracing lights whose range sphere contains P. Pass the per-draw light list as a uniform array, which the mod already knows.
- (b) Tracing at half resolution into an FBO and doing a depth-aware upsample, as UE4 does for distance field shadows (cited in section 3).
- (c) Caching per light in world space (see the hybrid below).

**Soft shadows.** Options, cheapest first:
- *Vertical/horizontal clearance penumbra (IQ-style, 1 ray).* While stepping, track `res = min(res, k * clearance / t_world)`. Clearance is `min(y - floor, ceiling - y)` for open cells, plus the horizontal distance to the nearest solid cell. The horizontal part comes from a 2D distance field of the wall mask (section 3), so it needs a second 64x64 texture. This yields contact-hardening soft shadows from one ray.
- *Jittered light positions (N rays).* Use N = 2-4 rays toward points on a small sphere (torch flame radius about 0.1-0.2 tile), with a per-pixel blue-noise or interleaved-gradient offset, then a small blur. With no TAA in Delver, a stable 4-ray pattern is safer than temporal noise.
- *Pixel-art match.* Snap P to the texture-texel grid (for example 16 texels per tile: `P = (floor(P*16)+0.5)/16` in the surface's tangent plane) before tracing. Shadow edges then land on texel boundaries like the rest of the art, and it removes any sub-pixel shimmer as the camera moves. This is a strong stylistic fit for low-res textures.

**GLSL 1.20 caveats (flagged; verify on target drivers).**
- Use a constant loop bound with `break`. Desktop GLSL 1.20 allows dynamic loops, but some old compilers unroll, and a constant cap keeps it predictable.
- In non-uniform control flow, implicit-derivative `texture2D` is technically undefined. Mitigate with `GL_NEAREST` and no mipmaps, or compute texel coordinates and keep the fetch outside divergent branches. `texture2DLod` in fragment shaders needs `GL_ARB_shader_texture_lod` (unverified, see Gaps).
- Use integer-like math as float (`floor()`); GLSL 1.20 integer ops are emulated on some hardware anyway.

**Props and sprites.** Arches and columns are not grid cells. Two GL2-safe options:
- (1) A small uniform array of analytic occluders per light (AABBs for column shafts and arch piers, capsules for round columns). Test them with a ray-box or ray-capsule slab test after the DDA. That is about 8-16 occluders near the light, roughly 10 ALU each.
- (2) A finer "sub-cell" occupancy texture: for example 4x4 subcells per tile × 4 height bands, packed as bits into RGBA8 (16 bits per tile for the footprint and 4 bands → 64 bits = two RGBA8 texels). Rasterize props into it on the CPU at level load. A second-level DDA only runs inside cells flagged "has prop", which is the same two-level idea roxlap-gpu uses.

Billboard sprites (monsters, items) are best handled as a few analytic discs or capsules (see section 5).

**World-space cache hybrid (makes the cost nearly zero).** Since lights and geometry are static, precompute the trace for every surface texel once into a per-surface "shadow atlas" in world texel units (section 4). Keep the per-pixel shader trace only for things that change (doors, dynamic occluders).

### Gaps
- No published GL2-era benchmark (ms per frame) for a per-pixel 2D DDA in this exact grid setting was found. The cost figures above are estimates from instruction counts and should be measured on the user's GPUs.
- I did not find a write-up of a Wolfenstein/Build-style raycaster engine that does per-pixel point-light shadow rays. Classic raycasters (Wolf3D, Build) use baked or sector-level shading rather than shadow rays. That is general knowledge and was not verified from a primary source in this session.
- `texture2DLod` availability in GLSL 1.20 fragment shaders (I believe it needs ARB_shader_texture_lod) was not verified against the spec text.

---

## 2. Precomputed per-light omnidirectional shadow maps (cube-in-atlas or dual-paraboloid) for static lights

### Takeaway
This works in GL2 by packing depth into RGBA8 and laying out 6 faces per light in a 2D atlas (or 2 faces with dual-paraboloid). Static lights mean the maps are rendered once per level load, so the steady-state cost is only the lookup plus PCF. Shadow maps are the only option here that includes arbitrary meshes (arches, columns) and alpha-tested sprites for free. Their costs: memory (about 0.4-1.5 MB per light), bias/acne tuning, texel-resolution blockiness that does not line up with the pixel-art grid, and seams at face edges.

### Cited Findings
- Cube shadow maps render the scene 6 times from the light, are accurate, but "can result in poor performance due to the number of render passes". Only rendering faces that will be looked up helps (King & Newhall 2005). — [Osman, Bukowski, McEvoy 2006, "Practical Implementation of Dual Paraboloid Shadow Maps"](https://faculty.digipen.edu/~gherron/references/References/EnvironmentMapping/p103-osman.pdf)
- Dual-paraboloid shadow maps (DPSM, Brabec, Annen, Seidel 2002, CGI pp. 397–408) need one render per 180° hemisphere, so two per point light. — [Osman et al. 2006](https://faculty.digipen.edu/~gherron/references/References/EnvironmentMapping/p103-osman.pdf); [search summary of Brabec et al. 2002](https://faculty.digipen.edu/~gherron/references/References/EnvironmentMapping/Shadow-Mapping-Omnidirectional.pdf)
- The DPSM paraboloid transform is per-vertex, so large polygons near the light bend shadows. The fix for receivers is to pass world position and do the paraboloid transform per pixel, which removes the receiver tessellation requirement. Casters still need tessellation relative to their distance from the light; they used Xbox 360 hardware tessellation. — [Osman et al. 2006](https://faculty.digipen.edu/~gherron/references/References/EnvironmentMapping/p103-osman.pdf)
- DPSM distortion is worst at the splitting plane. The plane can be rotated by giving the light a full camera matrix; choose it to avoid casters, for example parallel to the floor. Image-space PCF near the paraboloid rim reads outside the valid region and "causes nearly as many problems as it solves". — [Osman et al. 2006](https://faculty.digipen.edu/~gherron/references/References/EnvironmentMapping/p103-osman.pdf)
- Shipping DPSM result: 4 simultaneous shadow-casting point lights, about 50k polygons, 30 fps on Xbox 360. — [Osman et al. 2006](https://faculty.digipen.edu/~gherron/references/References/EnvironmentMapping/p103-osman.pdf)
- LearnOpenGL point shadows use 1024x1024 per cube face, a 90° FOV with near 1 and far 25, and store *linear* distance/far_plane. Bias is 0.05 (basic) or 0.15 (with PCF). PCF uses 20 fixed offset directions with disk radius `(1 + viewDistance/far)/25`. It uses a GL 3.3 geometry shader with `gl_Layer` to render all 6 faces in one pass, and notes this "isn't necessarily faster" than 6 passes. — [LearnOpenGL, Point Shadows](https://learnopengl.com/Advanced-Lighting/Shadows/Point-Shadows)
- RGBA8 depth packing (three.js, GLSL ES 1.00 / WebGL1-compatible): `PackFactors = vec3(256^3, 256^2, 256)`; `pack: r = vec4(fract(v*PackFactors), v); r.yzw -= r.xyz*(1/256); return r*(256/255)`; `unpack: dot(v, (255/256)/vec4(PackFactors,1))`. — [three.js packing.glsl.js (r150)](https://raw.githubusercontent.com/mrdoob/three.js/r150/src/renderers/shaders/ShaderChunk/packing.glsl.js)
- Depth textures: `ARB_depth_texture` (DEPTH_COMPONENT16/24/32) requires only OpenGL 1.1 and was ARB-approved in 2002. — [Khronos ARB_depth_texture spec](https://registry.khronos.org/OpenGL/extensions/ARB/ARB_depth_texture.txt)

### Inferences (implementation design)
**GL2-safe path.** For each light, render 6 faces (90° FOV, far = light range) into one FBO with an RGBA8 colour attachment and a depth renderbuffer. Write `packDepthToRGBA(distance(worldPos, L)/range)` (linear radial distance, as LearnOpenGL does). Lay faces out in a 2D atlas. Look up by choosing the major axis of `P - L`, projecting to the face UV, offsetting into the atlas tile, and unpacking. Don't use hardware bilinear filtering on packed depth: it interpolates bytes and corrupts the value. Do manual PCF with N `texture2D` taps and compares.
- *Optional (flagged).* With `ARB_depth_texture` + FBO depth attachment, you get 16- or 24-bit depth directly, without packing. With `ARB_shadow` you get hardware compare and 2x2 bilinear PCF. Check for these at runtime and fall back to RGBA8.

**Memory (computed).**

| Option | Per light | 8 lights | 30 lights |
|---|---|---|---|
| Cube faces 128² RGBA8 | 384 KB | 3 MB | 11.25 MB |
| Cube faces 256² RGBA8 | 1.5 MB | 12 MB | 45 MB |
| DPSM 2×256² RGBA8 | 512 KB | 4 MB | 15 MB |

A 2048² RGBA8 atlas (16 MB) holds 256 tiles of 128², enough for 42 cube lights at 128². A light of range 8 tiles at 128² per 90° face gives about 0.06-0.1 tile per texel at mid range (inference). That is coarser than 16-texel-per-tile pixel art, so shadow edges will be blocky in a way that is not grid-aligned with the art unless the receiver P is texel-snapped as in section 1.

**Build cost.** Rendering is one-time per level: 30 lights × 6 faces = 180 small passes of the nearby level geometry. That is trivial at load (probably tens of ms; not measured). Cull faces whose frustum contains no receivers (King & Newhall). In a grid level you can test this on the grid: for example, a wall-mounted torch's face pointing into the wall can be skipped, saving about 1/6.

**DPSM vs cube.** DPSM halves memory and passes, but Delver's geometry is big axis-aligned quads (walls, floors), and those are exactly the large, untessellated casters that DPSM bends. You would need to subdivide level quads for the shadow pass. Combined with rim-filtering problems, cube-in-atlas is the safer GL2 choice here.

**Props and sprites.** Meshes are included automatically. For sprites, render the billboard facing the light with alpha test (`discard` if a < 0.5) in the shadow pass. For moving monsters this means re-rendering the affected faces every frame (see section 5).

**PCF / softness.** Use 4-16 manual taps in an offset pattern (LearnOpenGL's 20-direction set). Scale the radius by receiver-to-light distance for a fake penumbra. Fixed per-pixel rotation via a small noise texture reduces banding.

### Gaps
- I found no measured ms numbers for GL2-class GPUs doing 6-face RGBA8 point shadows. The Osman et al. data point (Xbox 360, 4 DPSM lights, 30 fps whole game) is the closest.
- The OpenGL version that promoted ARB_depth_texture to core was not stated in the fetched spec (commonly cited as 1.4; not verified here).

---

## 3. Signed distance field (SDF) shadows built on the CPU

### Takeaway
A 2D SDF of the wall mask (64x64 to 256x256, one 8-bit channel) is cheap (an O(n) exact EDT on the CPU, well under a millisecond for these sizes). It works best as an accelerator and penumbra source for the section 1 DDA, not as a standalone 3D SDF. A full 3D SDF of the level (needed to capture floor and ceiling heights, arches and stairs) is feasible in memory, about 2 MB at 4 voxels per tile. But it needs 3D textures (`glTexImage3D`), which are not in libGDX's `GL20` interface (flag), or a 2D slice atlas with manual trilinear filtering. It also gives approximate shadows with leaking and banding unless you use many steps.

### Cited Findings
- IQ soft shadows: one ray per pixel, penumbra `min(k*h/t)` "virtually for free" relative to the SDF evaluation cost. Reference loops are up to 256 iterations. Artifacts: banding and light leaking in step-size patterns, worst at sharp caster corners. The improved Aaltonen version reduces both. An "inner penumbra" variant marches through geometry with steps clamped to about 0.005-0.50 (scene-scale dependent). — [Inigo Quilez, rmshadows](https://iquilezles.org/articles/rmshadows/)
- UE4 distance field shadows trace through per-mesh SDFs toward the light. "The closest distance to an occluder approximates a cone trace", so soft area shadows cost about the same as a ray trace. Penumbra comes from the point light's Source Radius (sharp at contact, softer with distance). They are computed at half resolution with a depth-aware upsample. Fields are built offline into volume textures. Two-sided distance fields cost more because their shadows are never fully opaque. A larger light angle costs more. — [Unreal Engine docs, Distance Field Soft Shadows](https://dev.epicgames.com/documentation/en-us/unreal-engine/distance-field-soft-shadows-in-unreal-engine)
- Exact Euclidean distance transforms of sampled grids can be computed in linear time (Felzenszwalb & Huttenlocher), a "simple and fast method for computing the Euclidean distance transform of a binary image". — [Theory of Computing 8 (2012), "Distance Transforms of Sampled Functions"](https://theoryofcomputing.org/articles/v008a019/)
- Teardown uses MIP levels of its occupancy volume to skip space and as a rough cone trace ("super sparse"), an alternative to a true SDF. — [acko.net](https://acko.net/blog/teardown-frame-teardown/)

### Inferences
- **2D SDF texture (recommended companion to the DDA).** Compute the EDT of "solid wall" cells at 4 texels per tile (256x256, 64 KB as R8 or L8) at level load in Java. Felzenszwalb's separable 1D passes are about 65k cells × 2 passes, which is sub-ms (estimate). Uses:
  - (a) DDA empty-space skipping is not needed at 64x64.
  - (b) Horizontal clearance h for IQ penumbra: `res = min(res, k * sdf2D(xz)/t)`, combined with vertical clearance to floor and ceiling heights.
  - (c) A soft, ambient-like "wall proximity" term.

  Encode the distance as a signed value clamped to ±4 tiles in 8 bits (1/32-tile precision).
- **3D SDF.** A 64x64-tile level × 8 tiles tall at 4 voxels per tile is 256×256×32 = 2.1M voxels, 2 MB at 8 bits. At 8 voxels per tile it is 16.8 MB. Options:
  - 3D texture via LWJGL `GL12.glTexImage3D` directly (libGDX `GL30` exposes it, but `GL20` does not). Flag: requires GL 1.2 3D-texture support, which is near universal on desktop, but it is outside the libGDX GL20 abstraction.
  - Or pack Z slices into a 2D atlas (32 slices of 256² = 2048×1024 RGBA... or a 1-channel tile atlas) and do manual bilerp between two slice fetches.

  Each march step costs 2+ fetches. You need 16-48 steps for an 8-tile ray, and leaking still appears at thin walls (a wall 1 tile thick at 4 vox/tile is only 4 voxels). Overall it is more expensive and less exact than the grid DDA for axis-aligned tile geometry. Its advantage is arches, columns and stairs captured uniformly, plus free soft penumbra.
- **Not GL2-safe:** generating the SDF on the GPU (jump flooding) in 8-bit targets is possible but fiddly. Precision wants float targets. CPU generation sidesteps this.

### Gaps
- No public numbers for UE4 distance field memory or resolution per mesh in the fetched page, and no ms figures.
- No measured Java timing for EDT at these sizes; the sub-ms figure is an estimate.

---

## 4. Baking visibility-aware light on the CPU (per vertex, per tile, or lightmap texture) vs per pixel

### Takeaway
Baking is the most robust and cheapest at runtime, and it fits static torches perfectly: the classic Quake/Source lightmap approach. Delver's existing per-vertex bake has no visibility term, or only a coarse one, and its resolution is limited to wall and floor quad corners. A better bake can use the same grid DDA on the CPU, either into a lightmap texture with luxels in world units or into a per-tile "light visibility" texture that the shader samples. Per-pixel tracing is only needed for dynamic occluders.

### Cited Findings
- Quake-family lightmaps use 16 world units per luxel by default. The original software renderer had a strict 1:16 lightmap:texel ratio. Quake's light tool could sample 4 points per luxel (`-extra`) for smoother results. ericw-tools can decouple luxel scale with `-world_units_per_luxel`. — [ericw-tools light docs](https://ericw-tools.readthedocs.io/en/latest/_sources/light.rst.txt); [InsideQC forum archive (Spike, 2017)](https://www.quaddicted.com/webarchive/forums.insideqc.com/viewtopic.php%3Ff=3&t=5866.html); [Valve Developer Wiki, BSPX](https://developer.valvesoftware.com/wiki/BSPX)
- Source: "The 'lightmap scale' is the number of units per luxel." — [Valve Developer Wiki, Luxel](https://developer.valvesoftware.com/wiki/Luxel)
- Amanatides & Woo's suggestion of 2 bits per light per voxel for "fully shadowed / fully lit" lets most shadow rays be skipped. This is a direct precedent for a per-cell per-light visibility cache. — [Amanatides & Woo 1987](https://www.eecs.yorku.ca/~amana/research/grid.pdf)

### Inferences (design options, cheapest first)
1. **Per-light "potentially visible cells" mask (GL2-safe, tiny).** For each light, CPU-trace from the light to sample points in each cell within range (for example 4x4 points × floor/ceiling/wall faces). Store 0 = fully shadowed, 1 = fully lit, 0.5 = partial. Pack the masks in an RGBA8 texture: for example 4 lights per texel channel set, so 64x64 × 8 texture layers for 32 lights is about 128 KB. At runtime, the fragment shader reads the mask for its cell. If it is 0 or 1, it skips the trace entirely. If it is partial, it runs the section 1 per-pixel DDA. In dungeon levels most cells are fully lit or fully shadowed for most lights, so most pixels do no tracing (inference; worth measuring).
2. **World-space shadow lightmap (GL2-safe).** Give every floor, ceiling and wall face of each tile a lightmap tile at, for example, 8x8 luxels (2 texels of a 16-px tile per luxel), or 16x16 for 1:1 with the art. A 64x64 level with about 3000 open cells × (floor + ceiling + about 1.5 wall faces) × 64 luxels is about 670k luxels. That is a 1024x1024 atlas: 4 MB RGBA8, or 1 MB at 8x8 with one channel per shadow. CPU bake: luxels × lights-in-range (about 3) × about 16 DDA steps is about 32M steps, roughly 0.1-0.5 s in Java on one thread (estimate; easy to multithread or cache on disk per level). Store either the final shadowed torch irradiance (replaces the vertex colours) or a per-luxel visibility factor that multiplies existing vertex light. Bake with 4-16 jittered points on the flame sphere for soft penumbrae; it costs nothing at runtime.
3. **Better vertex bake.** Add a visibility term to Delver's existing vertex colour bake using the same CPU DDA. This is cheapest, but the shadow resolution equals mesh vertex density (quad corners), so shadow edges smear across whole walls. Not sufficient alone for crisp shadows unless the walls and floors are subdivided, for example 4x4 per tile face.

- *Bake vs per pixel.* The bake is free at runtime, has zero view dependence, and gives pixel-art-aligned results if luxels are aligned to texture texels. The downsides are load-time cost and memory, plus it cannot react to doors or monsters without rebaking. Per-pixel tracing reacts instantly.
- *Mesh props in a bake.* Trace props on the CPU with exact ray-triangle tests (libGDX `Intersector.intersectRayTriangles`), restricted to props inside the light's range. That is a few hundred triangles, so it is fine for an offline-ish bake.

### Gaps
- I did not inspect Delver's decompiled light-bake code in this session to confirm whether it already does any occlusion tests. A separate researcher or the code itself should confirm.
- No measured Java bake timings; the figures are back-of-envelope.

---

## 5. Dynamic elements (monsters, doors) and popping

### Takeaway
Trace-based approaches handle doors trivially and deterministically (update one grid texel). Monsters and sprites are best added as a handful of analytic occluders (discs or capsules) in the shader. Shadow maps need per-frame re-rendering of affected faces for any moving caster. Bakes need re-bake plus blending, or a dynamic overlay. For popping, both world-space trace and bake have none, because results depend only on world position. Shadow maps shimmer only if re-rendered while things move. A lerp of a binary door state pops unless the door is modelled with partial occupancy.

### Cited Findings
- Teardown handles destruction by updating its volumetric shadow map with many small texture uploads mid-frame (apparently CPU-rendered). — [acko.net](https://acko.net/blog/teardown-frame-teardown/)
- Static cube shadow maps can skip faces never looked up (King & Newhall 2005, cited in [Osman et al. 2006](https://faculty.digipen.edu/~gherron/references/References/EnvironmentMapping/p103-osman.pdf)). A dynamic caster means re-rendering the faces it occupies.
- UE4 distance field shadows only support rigid meshes with precomputed fields that "can't be generated at runtime". Movable objects with deforming shapes fall back to other methods. — [UE docs](https://dev.epicgames.com/documentation/en-us/unreal-engine/distance-field-soft-shadows-in-unreal-engine)
- Teardown's noisy stochastic shadows rely on temporal reprojection with motion vectors plus a spatial blur. Without TAA, stochastic soft shadows will visibly crawl. — [acko.net](https://acko.net/blog/teardown-frame-teardown/)

### Inferences
| Technique | Doors | Monsters/sprites | Popping risk |
|---|---|---|---|
| Grid DDA (per pixel) | Update 1 texel (`glTexSubImage2D`, 4 B). Animate the swing as partial "door height" or slope, or by a per-door uniform AABB. | Uniform array of N nearest discs/capsules (for example 8 × vec4), analytic ray test | None from camera. Discrete door toggle pops unless animated |
| Cube/DPSM maps | Re-render faces containing the door for the frames it moves | Re-render faces each frame the caster is in range (cost scales with movers) | Low. Aliasing crawl if casters move |
| 2D/3D SDF | Recompute local EDT region (cheap in 2D) | Combine analytic SDF of capsules with `min()` | Leaks near thin walls; stable otherwise |
| Bake (lightmap/vertex) | Pre-bake both states and crossfade, or let the per-cell mask fall back to per-pixel trace when its door changes | Needs a dynamic overlay (analytic blob or traced) | Bake itself none. Crossfades hide door pops |

- Popping robustness ranking (inference): bake ≈ grid trace > SDF > shadow maps (filtering and resolution artifacts can change as faces are re-rendered).

### Gaps
- No primary source found specifically on monster or sprite shadows in grid raycaster engines.

---

## 6. Which option best fits Delver (static lights, grid level, low-res pixel art, modest GPUs)

### Takeaway
Recommended: a **grid-native hybrid**.
1. Upload a 16 KB RGBA8 cell texture (floor, ceiling, flags, slope).
2. At level load, CPU-bake per-light per-cell visibility classes (lit / shadowed / partial) with the same DDA. Optionally bake a world-space shadow lightmap at texel-aligned luxels for the final look.
3. Run the exact 2D Amanatides–Woo DDA in the fragment shader only for "partial" cells and for cells near dynamic changes (doors). Snap P to the art's texel grid so shadow edges are pixel-art aligned. Add the IQ clearance penumbra from vertical clearance plus a 64 KB 2D SDF for softness.
4. Add props as analytic AABBs or capsules (or a sub-cell bitmask), and monsters as a few analytic discs.

All of this is GL2-safe: RGBA8 textures, `GL_NEAREST`, GLSL 1.20 loops, no float or depth textures. Omnidirectional shadow maps are the fallback if exact mesh-prop shadows matter more than pixel alignment and memory.

### Cited Findings
- The exactness and per-step cost of the grid traversal — [Amanatides & Woo 1987](https://www.eecs.yorku.ca/~amana/research/grid.pdf)
- A shipping precedent for whole-level occupancy textures used for shadow rays — [acko.net Teardown](https://acko.net/blog/teardown-frame-teardown/)
- Point-shadow-map setup and costs — [LearnOpenGL](https://learnopengl.com/Advanced-Lighting/Shadows/Point-Shadows); [Osman et al. 2006](https://faculty.digipen.edu/~gherron/references/References/EnvironmentMapping/p103-osman.pdf)
- A one-ray soft penumbra — [IQ](https://iquilezles.org/articles/rmshadows/)
- Lightmap scale precedent (16 units per luxel, 1:16 to texels) — [ericw-tools](https://ericw-tools.readthedocs.io/en/latest/_sources/light.rst.txt); [Valve Luxel](https://developer.valvesoftware.com/wiki/Luxel)

### Inferences (scored for this case)
| Criterion | Grid DDA (per pixel) | Cube/DPSM maps | SDF (2D/3D) | CPU bake (lightmap/vertex) |
|---|---|---|---|---|
| GL2-safe | Yes (RGBA8, NEAREST) | Yes with RGBA8 packing; better with ARB_depth_texture (flag) | 2D yes; 3D needs glTexImage3D outside libGDX GL20 (flag) | Yes |
| Memory | 16 KB (+64 KB SDF) | 3-45 MB for 8-30 lights | 64 KB 2D / 2-17 MB 3D | 1-4 MB lightmap; vertex ~0 |
| Runtime cost | ~18 fetches/light/pixel; near 0 with per-cell mask | 4-16 taps/light/pixel | 16-48 steps × 1-2 fetches | ~0 |
| Exactness for tile walls/floors | Exact | Resolution-limited, bias acne/peter-panning | Approx, leaks on thin walls | Exact at luxel res |
| Props (arches/columns) | Needs analytic list or sub-cell grid | Automatic | Automatic if voxelised (3D) | Exact (CPU tri tests) |
| Sprites/monsters | Analytic discs | Alpha-tested billboards; per-frame re-render | Analytic SDF union | Needs dynamic overlay |
| Doors | 1-texel update | Re-render faces | Local recompute | Rebake/crossfade |
| Pixel-art alignment | Easy (snap P) | Hard (map texels ≠ art texels) | Easy (snap P) | Easy (luxels on texel grid) |
| Soft shadows | IQ clearance or 2-4 jittered rays | PCF | Native | Free (bake many samples) |

- Avoid DPSM for Delver specifically. Large, untessellated wall and floor quads as casters are the documented DPSM failure case (Osman et al.).
- Avoid stochastic per-frame jitter unless a temporal filter is added. Delver has none, and Teardown's approach depends on one.

### Gaps
- No direct measurements were made on the target hardware. All ms and throughput figures are estimates and need profiling, for example the trace shader on a 1080p frame with 4 to 8 lights in view.
- How Delver encodes slopes and stairs per cell (corner heights vs a single plane) was not checked against the decompiled level format. The cell-texture layout above assumes floor and ceiling heights plus an optional slope.
