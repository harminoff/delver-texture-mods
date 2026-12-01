# Normal maps on non-square texture cells and non-uniformly scaled textures

Scope: rules for generating (CPU, Java) and sampling (GLSL 1.20 / libGDX) normal and height maps when a texture cell is not square, when texels cover non-square world areas, or when u and v are scaled differently on a surface. Also covers atlas practice and how retro-engine ports deal with non-square pixels.

Notation used below. A cell is W x H texels. On the surface it spans Lu x Lv world units. The world size of one texel is therefore sx = Lu / W along u and sy = Lv / H along v. h is height in world units, or height in [0,1] times a depth scale k.

## 1. Per-axis gradient scaling, and the effect of non-uniform UV scale on tangent-space normals

### Takeaway
A height-derived normal is n = normalize(-dh/dx_world, -dh/dy_world, 1). Finite differences taken in texels must therefore be divided by each axis's own texel world size (sx, sy) before normalising. Equivalently, scale the X and Y of an unnormalised (slope-form) normal by 1/sx and 1/sy, then renormalise.

At runtime this correction can come for free from a derivative-built frame. Schüler's cotangent frame keeps the ratio between the u and v axes and normalises only the overall scale. It works in UV units, though, so the UVs fed to it must be in texel units (uv * textureSize) whenever a UV unit does not cover the same number of texels on both axes.

### Cited Findings
- Slopes have to be normalised per axis by texture size. Reference code uses `invSize = {1/width, 1/height}`, so each axis gets its own factor. Without it, "the height map would get taller as you increased the normal map size". When a map is downsampled, each texel covers more distance, so slopes are rescaled per axis (`scaleX = width/halfW`, `scaleY = height/halfH`). — [Liam Tyler, normal-to-height](https://liamtyler.github.io/posts/normal-to-height)
- Normal and height relate through dz/dx = -n.x/n.z and dz/dy = -n.y/n.z. Rearranged, n is proportional to (-dz/dx, -dz/dy, 1). The same source warns that changing the displacement scale without also changing the normals puts geometric and normal slopes out of sync. — [Liam Tyler](https://liamtyler.github.io/posts/normal-to-height)
- Under an affine tiling s = a*u + c, t = b*v + d, the slope (gradient) components become -a*dh/ds and -b*dh/dt (Eq. 13). Each axis is scaled by its own tiling factor, which is the same per-axis rule. A tangent-space normal converts to slope form as G = N_t / n_t.z (Eq. 14), and with tiling G = M_tile * N_t / n_t.z (Eq. 15). — [zero-radiance, Normal Mapping Using the Surface Gradient](https://zero-radiance.github.io/post/surface-gradient)
- In the surface-gradient framework, T = dS/du and B = dS/dv are in general neither unit length nor orthogonal. Only the final normal is normalised, so the frame keeps its "metric" (scale) information. The surface gradient is linear, so rescaling and blending are valid operations. — [zero-radiance](https://zero-radiance.github.io/post/surface-gradient)
- MikkTSpace hands out a unit-length tangent and bitangent plus their "true magnitudes" fMagS and fMagT, which "can be used for relief mapping effects". The bitangent "may not be perpendicular to fvTangent". The prescribed pixel-shader transform uses the *unnormalised* interpolated vectors: `vNout = normalize(vNt.x*vT + vNt.y*vB + vNt.z*vN)`, with `bitangent = fSign * cross(vN, tangent)`. — [MikkTSpace header (mmikk/MikkTSpace)](https://raw.githubusercontent.com/mmikk/MikkTSpace/master/mikktspace.h)
- MikkTSpace tangents are meant to be interpolated without normalisation (Blender developer, bug report on object scale changing Eevee's tangent output). — [Blender issue #62621](https://projects.blender.org/blender/blender/issues/62621). The Blender wiki says the same about the pixel shader working with unnormalised interpolated values. — [Blender wiki, Tangent Space Normal Maps](https://wiki.blender.jp/Dev:Shading/Tangent_Space_Normal_Maps)
- MikkTSpace can produce a non-orthogonal tangent and bitangent, which is "correct to do so when the UV mapping is skewed". Most renderers drop the bitangent and rebuild it with a cross product. — [zeux.io, Quantizing tangent frames](https://zeux.io/2026/04/30/quantizing-tangent-frames/)
- Schüler's derivative frame, as shipped in GZDoom's `main.fp`:
  ```glsl
  vec3 dp1 = dFdx(p); vec3 dp2 = dFdy(p);
  vec2 duv1 = dFdx(uv); vec2 duv2 = dFdy(uv);
  vec3 dp2perp = cross(n, dp2);
  vec3 dp1perp = cross(dp1, n);
  vec3 t = dp2perp * duv1.x + dp1perp * duv2.x;
  vec3 b = dp2perp * duv1.y + dp1perp * duv2.y;
  // construct a scale-invariant frame
  float invmax = inversesqrt(max(dot(t,t), dot(b,b)));
  return mat3(t * invmax, b * invmax, n);
  ```
  — [GZDoom wadsrc/static/shaders/glsl/main.fp](https://github.com/ZDoom/gzdoom/blob/master/wadsrc/static/shaders/glsl/main.fp) (fetched via the GitHub API)
- three.js exposes `normalScale` as a Vector2, so X and Y of a tangent-space normal can be scaled separately. Its docs say to negate Y for maps in the opposite (DirectX, green-down) convention. A maintainer said independent X/Y scaling is rarely used. — [three.js forum, normalScale is a Vector2](https://discourse.threejs.org/t/normalscale-is-a-vector2-what-for/36388)
- Substance Sampler's height-to-normal has a "world units" mode driven by a physical surface size. A small height difference over a large surface gives a small angle, and the same difference over a small surface gives a large one. — [Adobe Substance 3D Sampler, Height to Normal](https://helpx.adobe.com/substance-3d-sampler/filters/tools/height-to-normal.html)
- D3DX's ComputeNormalMap uses a 3x3 central difference with a single amplitude multiplier. It documents no per-axis texel-size option. — [Microsoft, D3DXComputeNormalMap](https://learn.microsoft.com/en-ca/Windows/Win32/direct3d9/d3dxcomputenormalmap)

### Inferences
- **Generation rule (CPU).** For texel (i, j): gx = (h[i+1,j] - h[i-1,j]) / (2*sx), gy = (h[i,j+1] - h[i,j-1]) / (2*sy), n = normalize(-k*gx, -k*gy, 1). Flip the sign of gy if the target is GL green-up and image rows run downward. GZDoom's shader uses `WITH_NORMALMAP_GREEN_UP` and flips y. Only the ratio sx:sy matters for *shape*. The absolute values matter for *strength*, so writing sx = 1 and sy = sy/sx bakes the aspect correction in and leaves k as the strength knob. This is derived from the cited slope formulas; I found no tool that documents it exactly.
- **Mathematical reason.** For a surface p = u*Lu*e1 + v*Lv*e2, the world gradient of a height field is k*(h_u*grad(u) + h_v*grad(v)), with grad(u) = e1/Lu and grad(v) = e2/Lv. Schüler's t and b are, up to one shared factor, these cotangent vectors. So the unnormalised frame already applies 1/Lu and 1/Lv. The `invmax` step multiplies both by the *same* scalar, so it **keeps** the ratio |t|/|b| = Lv/Lu (the relative anisotropy) and discards only absolute scale, which becomes "strongest axis = 1". As a result, a texture stretched 2:1 on a wall gets its stretched axis' relief correctly flattened relative to the other axis at runtime. A CPU bake that also divides by sx/sy would then **double-correct**. Pick one place to apply aspect correction. This is my own derivation from the GZDoom/Schüler code and the surface-gradient math; it needs a numeric test to confirm.
- **UV-unit trap.** Schüler's frame differentiates `uv`, but a normal map baked per texel holds per-texel slopes. The two agree only when one UV unit spans the same number of texels on u and v, which is true for a square texture or a square atlas. With a non-square atlas page (e.g. 256x512), or with UVs normalised per non-square cell (0..1 over a 64x128 cell), pass `uv * vec2(texW, texH)` (texel coordinates) into `cotangent_frame`. Otherwise relief comes out anisotropically wrong by texW/texH. The scale-invariant normalisation makes the extra multiply free.
- **Precomputed-tangent path.** When per-vertex tangents are used, normalising T and B in the vertex or fragment shader (common learnopengl-style code) **throws away** the 1/Lu : 1/Lv ratio. The map must then carry the aspect correction itself (bake with sx, sy), or the shader must scale map.xy by per-material `normalScale = (1/sx, 1/sy) / max(...)`.
- **Renormalisation.** Scaling n.xy of a unit normal per axis and then renormalising gives the same direction as working in slope form (G = n.xy/n.z, scale, rebuild (G,1), normalise), because z is a shared factor. Either way is correct.
- **Skew.** For skewed UVs (u and v not perpendicular in world), only a full T/B frame such as the derivative frame or unnormalised MikkTSpace is correct. A per-axis scale cannot represent skew. Doom walls, flats and Delver-style boxes have axis-aligned UVs, so per-axis scaling is enough there.

### Gaps
- I could not fetch Schüler's original article (thetenthplanet.de returned an SSL error and the archive was blocked). The code and its "scale-invariant frame" comment were verified from GZDoom's copy and a Panda3D forum reproduction ([Panda3D discourse](https://discourse.panda3d.org/t/normal-mapping-without-tangent-binormal/15234)). His own wording on the assumptions is not quoted here.
- I found no authoritative source (GPU Gems, RTR) stating the exact "divide by texel world size per axis" formula for height-to-normal. It is derived above from cited slope relations.

## 2. Resample to square, generate at native aspect, or bake aspect into strength?

### Takeaway
Generate at native aspect and resolution, with per-axis texel spacing (sx, sy) in the finite differences. Resampling to square blurs or invents pixels in pixel art and changes the texel grid the colour map uses. Folding aspect into a single scalar strength is wrong, because aspect is a per-axis effect. Decide once whether the bake or the runtime frame handles aspect, never both.

### Cited Findings
- Tools that force square or power-of-two export distort aspect. Sampler users reported having to rescale exports to 2x1 or 1x1. Adobe staff said non-square export is possible with the lock icon, but only at power-of-two dimensions. — [Adobe community, normal-to-height thread](https://community.adobe.com/t5/substance-3d-sampler-discussions/normal-to-height/td-p/13544827)
- Resolution changes slope values: after downsampling, each texel covers a larger distance, so slopes must be rescaled per axis. — [Liam Tyler](https://liamtyler.github.io/posts/normal-to-height)
- Minecraft's MaterialMaps mod skips a material map whose dimensions do not match the base texture. Maps must be at native size, so animated strips (tall, non-square) need equally tall maps. LabPBR packs height into the normal texture's alpha and AO into blue. — [MaterialMaps (Modrinth)](https://modrinth.com/mod/materialmaps); [shaderLABS LabPBR Materials](https://shaderlabs.org/wiki/LabPBR_Materials)

### Inferences
- **Native aspect (recommended).** The normal map stays texel-aligned with the colour map (1:1 pixel registration, as MaterialMaps-style loaders require), there is no resampling blur, and the correct anisotropy comes from sx and sy. The cost is that the generator needs per-cell metadata (world size, or at least the aspect ratio).
- **Resample to square.** This only helps if the renderer's frame or UVs assume square texels and cannot be changed. It adds blur and bleeds detail across pixel-art edges, and it doubles memory on 2:1 cells. Avoid it.
- **Bake aspect into normal strength.** A single scalar cannot fix anisotropy. A *per-axis* strength (normalScale.xy, or sx/sy in the bake) can. Baking it is fine if the runtime normalises T and B. It is wrong if the runtime uses the cotangent frame on world-proportional UVs (double correction, see Section 1).
- For Doom-style content where one texture is mapped at different scales on different surfaces (per-sidedef X/Y scale), a single baked correction cannot be right everywhere. Runtime correction from derivatives handles every mapping, which argues for baking in pure texel space (sx = sy = 1) and letting the derivative frame do the rest.

### Gaps
- I found no published benchmark comparing these strategies. The trade-offs above are reasoned, not measured.

## 3. Atlas practice: wrap-around per cell, gutters, mip bleeding, half-texel, arrays vs atlases (GL 2.x)

### Takeaway
When generating, compute the finite differences and blur with **per-cell wrap** (index modulo the cell, not the atlas) so tiling seams match. At runtime, padding only protects a few mip levels. Repeating textures inside an atlas need either duplicated borders plus capped mips, or `fract()` wrapping in the shader (which causes derivative and mip seams). Array textures avoid all of this but on GL 2.x are an extension (EXT_texture_array) that only newer hardware exposes.

### Cited Findings
- Minimum padding is the filter footprint at the coarsest mip used, doubling for each finer level. In practice: 1px fixes obvious seams, and 4px is needed for block compression (ETC2 4x4). — [Polycount edge-padding discussion](https://polycount.com/discussion/comment/2335280); [Citrus engine, texture bleeding](https://game-forest.github.io/Citrus/articles/assets/texture_bleeding.html)
- A shader offset helps only the first mip level. One example used 28px padding on a 1024 block atlas. — [Unity forum, mip map bleeding on tile atlas](https://discussions.unity.com/t/mip-map-bleeding-at-the-edges-on-tile-atlas/596493)
- Recommended mitigations: generate mips per tile instead of for the whole atlas, set `GL_TEXTURE_MAX_LEVEL` so tiles never shrink below a texel, or wrap by hand in the shader. Array textures are the most common recommendation ("solve all issues with linear filtering, mipmaps, offsets, rotation or wrapping"). — [Unity forum, bi/trilinear with tilable atlas images](https://discussions.unity.com/t/bi-trilinear-filtering-with-tilable-images-on-a-texture-atlas/495110); [Khronos forum, atlas bleeding](https://community.khronos.org/t/texture-atlas-bleeding-issue-on-3d-sprites-w-gl-nearest/105414)
- Repeating textures in an atlas: `fract()` remaps coordinates into the sub-texture, which works without mipmapping but breaks down at distance. Building mipmaps from the original textures before atlasing reduces bleeding. One poster: "Texture atlases can never work properly with mipmapping." — [Khronos forum, atlas and repeating textures](https://community.khronos.org/t/texture-atlas-and-repeating-textures/52706)
- EXT_texture_array is written against OpenGL 2.0 / GLSL 1.10. It adds `sampler2DArray` and `texture2DArray` and is enabled with `#extension GL_EXT_texture_array : enable`. Lookups "do not filter between layers", mip generation runs "to each layer of the array texture independently", every layer has the same size, and at least 64 layers are guaranteed (`MAX_ARRAY_TEXTURE_LAYERS_EXT`). — [Khronos EXT_texture_array spec](https://registry.khronos.org/OpenGL/extensions/EXT/EXT_texture_array.txt)
- GZDoom emulates non-power-of-two textures in the shader (`NPOT_EMULATION`, a `floor`/`mod` remap of texcoords), which is shader-side coordinate wrapping in a shipping port. — [GZDoom main.fp](https://github.com/ZDoom/gzdoom/blob/master/wadsrc/static/shaders/glsl/main.fp)

### Inferences
- **Generation (CPU).** For a wall cell that tiles, sample neighbours as `h[(i+W)%W, (j+H)%H]` *within the cell*. For a non-tiling sprite or decal cell, clamp (edge-extend) instead. Never read across into the adjacent atlas cell. Do the same for any pre-blur. After generation, fill gutters by copying the wrapped opposite edge (tiling cells) or extending the edge (non-tiling cells), for **both** colour and normal pages, so bilinear taps at cell borders read consistent data.
- **Mipmaps of normal maps.** Averaging unit normals shortens them. Renormalise in the shader after sampling. If generating mips on the CPU, build each cell's mips separately (per-tile), renormalise each texel, and re-pad. Neighbouring cells bleeding into a normal map make wrong tilt at the edge, which is visible as a lit/dark seam line. That is usually more noticeable than colour bleed.
- **Half-texel.** Texel centres are at (i + 0.5)/texW. Inset per-cell UV bounds by half a texel (more if mips are used) when clamping or `fract`-wrapping inside an atlas, so bilinear never straddles the cell edge.
- **fract() wrapping in GLSL 1.20.** `fract(uv)` makes `dFdx(uv)` jump at the wrap line, so the hardware picks the lowest mip for a 2x2 quad and leaves a 1-pixel seam. The fix needs explicit gradients or LOD (`texture2DGrad` / `texture2DLod` in fragment shaders), which GLSL 1.20 lacks without `GL_ARB_shader_texture_lod`. The same discontinuity breaks Schüler's frame if `fract`-wrapped UVs are fed to it. Feed it the **unwrapped** continuous UV.
- **Arrays vs atlas.** libGDX on desktop GL 2.x cannot rely on `sampler2DArray`, because it needs EXT_texture_array (believed to be DX10-class hardware) and all layers must be the same size. A same-size page or atlas with per-cell gutters and `GL_TEXTURE_MAX_LEVEL` capped is the portable option. Non-square cells in an array still need padding up to a common layer size.

### Gaps
- I did not open the NVIDIA "Improve Batching Using Texture Atlases" whitepaper linked in the Khronos thread, so it is not cited.
- No source verified which GPUs and drivers expose EXT_texture_array under a GL 2.1 context. The "DX10 class" claim is from general knowledge and is unverified.

## 4. How retro-engine ports handle non-square pixels/textures for materials and lighting

### Takeaway
Doom's art assumes pixels 1.2x taller than wide (320x200 shown at 4:3). GZDoom applies this as a render-time vertical stretch (`pixelratio` in MAPINFO, default 1.2), not as a change to texture data. Its material and normal-map path uses Schüler's derivative frame with scale-invariant normalisation, so any stretch or scaling of the mapping is absorbed at runtime without baked aspect. Minecraft PBR packs require normal maps at exactly the base texture's dimensions.

### Cited Findings
- GZDoom: the stretch factor is 1.2 and can be changed per map in MAPINFO with `pixelratio = 1`; changing the pixel ratio is exclusive to GZDoom. One poster argues aspect correction makes sense for walls and sprites but not for floors and ceilings. — [Doomworld, Doom rendering pixels taller than wide](https://test.doomworld.com/forum/topic/103453-doom-rendering-pixels-taller-than-wide)
- The ZDoom wiki describes aspect ratio correction as vertical stretching applied to geometry, HUD and sprites, and suggests artists preview at a custom 1:1.2 pixel aspect in Photoshop. — [ZDoom wiki, Aspect ratio correction](https://zdoom.org/wiki/Aspect_ratio_correction) (summarised from search results; my direct fetch failed)
- A GZDoom developer said the limited correction is by design for clean pixel scaling. A 1.2 stretch that does not look bad needs screen scale factors well above 4 or 5. — [ZDoom forum](https://forum.zdoom.org/viewtopic.php?p=475451)
- GZDoom's normal mapping: `ApplyNormalMap` reads an unsigned, green-up map (`map * 255./127. - 128./127.`), flips y, builds `cotangent_frame(interpolatedNormal, pixelpos.xyz, vTexCoord.st)`, and returns `normalize(tbn * map)`. There are no per-texture tangents and no aspect parameters. — [GZDoom main.fp](https://github.com/ZDoom/gzdoom/blob/master/wadsrc/static/shaders/glsl/main.fp)
- GZDoom material definitions (normal, specular, PBR) are declared in GLDEFS. Since 4.11 each material needs a GLDEFS entry along with its shader. — [ZDoom forum, Materials (PBR, Specular, Normal maps)](https://forum.zdoom.org/viewtopic.php?p=1071172); [ZDoom forum, Material Definition Changes Post 4.11](https://forum.zdoom.org/viewtopic.php?p=1260805)
- Minecraft: MaterialMaps skips maps whose size does not match the base texture. LabPBR stores height in normal alpha (used for POM) and AO in blue. — [MaterialMaps](https://modrinth.com/mod/materialmaps); [LabPBR](https://shaderlabs.org/wiki/LabPBR_Materials)

### Inferences
- In GZDoom, `pixelpos` is a world position and the 1.2 stretch is a view/projection effect. If so, dFdx(pixelpos) measures true world spacing, and the derivative frame applies whatever Doom's per-sidedef texture scaling does to u vs v. I did not verify in source whether pixelratio scales world Z or only the projection, so treat this as unconfirmed.
- For a Doom-to-Delver port: Doom textures were drawn for tall pixels. If the target engine shows them with square pixels (1 texel = 1 world unit on both axes), relief generated in texel space with sx = sy is "correct" for what is on screen. Baking 1.2 into the normal map only makes sense if the engine also stretches the texture 1.2x vertically on the surface, and then only if the runtime frame does not already account for it.
- I found no Build-engine-port (EDuke32/Raze) source on normal maps with non-square pixels. Raze shares GZDoom's renderer backend, so it presumably uses the same shader, but that is not verified.

### Gaps
- Quake ports (DarkPlaces, QuakeSpasm, FTE) and Build ports' normal-map handling of scaled textures were not researched within the tool budget.
- The interaction between GZDoom's pixelratio and materials is undocumented in what I found.

## 5. Cheap screen-space alternatives in GLSL 1.20 and their assumptions

### Takeaway
Schüler's cotangent frame needs only `dFdx`/`dFdy` (core in GLSL 1.10/1.20 fragment shaders), an interpolated normal, a position (any linear space: world or view), and the UV. It removes the need for tangent attributes and automatically handles UV stretch, rotation and mirroring. Its assumptions are a piecewise-linear (per-triangle) parametrisation, non-degenerate UV derivatives, and 2x2-quad derivative precision.

### Cited Findings
- Code (see Section 1) as used in GZDoom and in a Panda3D reproduction credited to Christian Schüler. `perturb_normal` decodes `map*2-1`, builds `cotangent_frame(N, -V, texcoord)` and returns `normalize(TBN * map)`. — [Panda3D discourse](https://discourse.panda3d.org/t/normal-mapping-without-tangent-binormal/15234); [GZDoom main.fp](https://github.com/ZDoom/gzdoom/blob/master/wadsrc/static/shaders/glsl/main.fp)
- Failure case: when adjacent vertices share a texture coordinate, the gradient is 0 and the result is NaN, so check for invalid gradients. Trade-off: "extra work for the fragment shader but less for the vertex shader". — [Panda3D discourse](https://discourse.panda3d.org/t/normal-mapping-without-tangent-binormal/15234)
- GPUs typically approximate dFdx/dFdy over a 2x2 pixel block (commenter). — [Geeks3D, Normal Mapping without Precomputed Tangent Space Vectors](https://geeks3d.com/?p=8462)
- Mikkelsen's surface-gradient formulation generalises derivative-based bump mapping. It works on unparametrised surfaces and with blending, triplanar mapping and rescaling, all linear in the gradient. It assumes an injective parametrisation and the small-displacement / moderate-curvature condition from Blinn. — [zero-radiance](https://zero-radiance.github.io/post/surface-gradient)
- Derivative frames match MikkTSpace bakes only approximately. Baked maps assume the baker's frame, and the MikkTSpace header requires the pixel shader to invert the baker exactly. — [MikkTSpace header](https://raw.githubusercontent.com/mmikk/MikkTSpace/master/mikktspace.h)
- One developer could not get this method working first and recommends easier starting points. — [Game Developer, three normal mapping techniques](https://gamedeveloper.com/programming/three-normal-mapping-techniques-explained-for-the-mathematically-uninclined)

### Inferences
- **Assumptions to check in Delver/libGDX.** (a) `uv` must be continuous across the quad. Do not pass `fract`-wrapped atlas UVs; pass the pre-wrap tiling UV, scaled to texels if the texture or cell is non-square (Section 1). (b) Position and normal must be in the same space. (c) Mirroring is handled implicitly, because the cross products flip sign with UV orientation. (d) The frame is constant per triangle and computed per 2x2 quad, so expect slight faceting at grazing angles and on very small or far triangles. Flat Doom/Delver walls are ideal. (e) Guard against degeneracy with `max(dot(t,t), dot(b,b))` > epsilon and fall back to N.
- **Why it suits non-square cells.** The frame is effectively (grad u, grad v) scaled by one shared factor, so a 2:1 stretched mapping attenuates the stretched axis' slopes correctly with no per-material data. Absolute strength is normalised away, so overall bump strength stays a single material scalar, applied to map.xy before `normalize`.
- **For per-pixel heightmaps without a normal map,** a cheap alternative is to sample the height at uv +/- one texel (texel offset = 1/texSize per axis) and build (dh/du, dh/dv) in texel units. Then apply them through the same cotangent frame with a surface-gradient style: `n' = normalize(n - k*(dh_du_texel * T + dh_dv_texel * B))` with texel-unit T and B. This costs 3–4 taps and inherits the same per-cell clamp/wrap issues at atlas borders.

### Gaps
- Schüler's own text, including his notes on the inverse-transpose and on precision, could not be retrieved. Real-Time Rendering and GPU Gems were not consulted directly within the tool budget.
