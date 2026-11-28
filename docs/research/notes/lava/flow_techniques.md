# Flow techniques for liquid surfaces, and lava continuity from pool to fall to pool

Scope: single-pass GLSL 1.20 fragment shaders (libGDX / LWJGL2), plus an optional small uploaded texture (for example a 64x64 per-tile flow and distance map). The current HD Delver lava uses domain-warped fBm advected with a Valve-style two-phase crossfade along a noise current. It pulses, it swirls, and on falls it churns instead of falling.

Labelling: anything marked "Inference" or "recipe" is engineering synthesis by the researcher. It is not a claim from a source.

## Q1. Comparing the flow techniques: when each one pulses, smears or looks stationary, and what it costs

### Takeaway
- **Two-phase flow-map distortion (Valve/Catlike)** is cheap: two samples of the pattern plus one of the flow map. It works only on isotropic patterns, and the reset pulses unless the phases are staggered.
- **Directional (tiled) flow** rotates the pattern per cell. It has no temporal pulse and no stretching, but costs about 8 to 16 samples.
- **Flow noise and curl noise** are procedural and need no reset at all. Flow noise swirls in place, and curl noise is divergence-free so features do not pile up in sinks.
- **Advected textures (Neyret 2003)** generalise the two-phase method: they use several layers and regenerate each one based on the deformation it has accumulated.
- **For a fall** (uniform, one-directional, fast flow), the best fit is a plain continuous scroll along the face, stretched along the flow. It never needs a reset because the flow is uniform.

### Cited findings

**Plain scroll and why it must reset under non-uniform flow**
- Displacing UVs by `uv - flow * time` with no reset lets distortion accumulate indefinitely and stretch the texture into a mess. Catlike uses `frac(time)` to bound it, which creates a sawtooth reset that has to be hidden. — [Catlike Coding, Texture Distortion](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)

**Two-phase crossfade (Vlachos/Valve, Catlike)**
- Valve's water uses an artist-authored flow map, a texture holding a 2D flow vector per point. A pixel shader uses it to distort the normal map along the flow. — [Vlachos, "Water Flow in Portal 2", SIGGRAPH 2010 course](https://www.advances.realtimerendering.com/s2010/Vlachos-Waterflow(SIGGRAPH%202010%20Advanced%20RealTime%20Rendering%20Course).pdf) (via search summary; the PDF text could not be extracted)
- The flow map is low-resolution, roughly 4 texels per metre. — same Vlachos PDF, via search summary. This was not verified first-hand.
- Portal 2 also flowed a colour map (dirty water with debris), with less distortion than the normal flow. — [Vlachos slides](https://www.slideshare.net/slideshow/siggraph-2010-water-flow-in-portal-2/4899875) (via search summary)
- Valve's GDC 2011 talk says Portal 2 water extends the Left 4 Dead 2 shader and uses a noise map to offset the animation phase per pixel, so the reset is less jarring. — [Grimes, GDC 2011 "Nonstandard Textures"](https://www.hlportal.de/files/GDC2011_BronwenGrimes_NonstandardTextures.pdf) (via search summary)
- Two layers run half a cycle apart. The blend weight is `abs(HalfCycle - offset0)/HalfCycle`, and `cycleOffset*0.5` (from a noise map) is added to each phase. The author said the pulsing "was still noticeable" even after the noise offset. — [Graphics Runner, "Water using flow maps"](https://graphicsrunner.blogspot.com/2010/08/water-using-flow-maps.html)
- **Catlike's recipe for the crossfade:**
  - `progress = frac(time + phaseOffset)`, with phase B offset by 0.5.
  - Weight is a triangle wave, `w = 1 - abs(1 - 2*progress)`, so `wA + wB = 1`. It was chosen over sine or smoothstep as simpler with almost the same result.
  - Adding a low-frequency noise value (stored in the flow map's A channel) to time spreads the pulse across the surface as an organic wave instead of one uniform pulse.
  - Source: [Catlike Coding, Texture Distortion](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)
- **Catlike's UV jump:** `uv += (time - progress) * jump` adds an offset that is constant within a phase and changes only at the boundaries.
  - Jump should be at most ±0.25 per phase, or the progression appears to double back.
  - The loop length is the LCM of the jump denominators (in phases). For example, 6/25 and 5/24 give a very long loop.
  - Zero jump makes normals alternate between two states. A non-symmetric jump such as 0.2 makes the direction clearer.
  - Source: [Catlike Coding, Texture Distortion](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)
- **Catlike's flow offset:** a flow offset of −0.5 means the pattern is undistorted at the peak of each phase's weight, which reduces visible stretching. Apply tiling after flowing and before the phase offset, so that speed does not change with tiling. — [Catlike Coding, Texture Distortion](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)
- Catlike lists these artifacts and causes:
  - Black pulsing, when the weights hit zero everywhere at once.
  - Stretching and squashing, from accumulated deformation.
  - Blocky patterns, from a DXT-compressed flow map. The flow map must be stored uncompressed and non-sRGB.
  - Source: [Catlike Coding, Texture Distortion](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)
- Catlike blends derivative maps (height derivatives) instead of normals, because derivatives add correctly. Height scale is `length(flow)*modulated + constant`, so faster flow gives stronger relief. — [Catlike Coding, Texture Distortion](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)

**Directional / tiled flow (Catlike; van Hoesel "Tiled Directional Flow")**
- Rotate each cell's UVs to align with the local flow, instead of distorting an isotropic pattern. Ripples then stay perpendicular to the flow, and the pattern is not deformed.
  - Rotation for UVs: `M = [[d.y, -d.x],[d.x, d.y]]`, with `d = normalize(flow)`.
  - The derivatives must be rotated back with the transpose, or the lighting will be wrong.
  - Source: [Catlike Coding, Directional Flow](https://catlikecoding.com/unity/tutorials/flow/directional-flow/)
- Flow is sampled once per grid cell, at the cell centre, from `floor(uv*G)/G`. Four overlapping cells are blended with bilinear triangle weights, `t = abs(2*frac(uv*G) - 1)`. Overlap is needed because hard cell edges would select the wrong mip at the UV jump. — [Catlike Coding, Directional Flow](https://catlikecoding.com/unity/tutorials/flow/directional-flow/)
- Pattern tiling and height scale can be modulated by speed: faster flow gives smaller, more pronounced ripples. — [Catlike Coding, Directional Flow](https://catlikecoding.com/unity/tutorials/flow/directional-flow/)
- **Cost and limits:**
  - Four cells at about two samples each (flow plus pattern) is about 8 samples.
  - An optional second grid offset by a quarter tile, averaged with the first, doubles that to about 16. It hides the residual grid that shows in flatter blend regions.
  - Uniform flow reveals repetition, so some noise is needed in the flow.
  - Source: [Catlike Coding, Directional Flow](https://catlikecoding.com/unity/tutorials/flow/directional-flow/)
- The original reference is "Tiled directional flow" by Frans van Hoesel. — [SIGGRAPH history archive](https://history.siggraph.org/?p=129661)

**Flow noise (Perlin & Neyret 2001)**
- Neyret's project page gives two principles: rotating the random gradient vectors on grid nodes over time, and advecting small scales by large scales. Varying the rotation rate with distance from a centre creates vortices. — [Neyret, "experiments on Flow Noise"](https://evasion.inrialpes.fr/~Fabrice.Neyret/flownoise/index.gb.html) (via search snippet; the page refused a direct fetch)
- It was a SIGGRAPH 2001 technical sketch. — [SIGGRAPH history archive, "Flow Noise"](https://history.siggraph.org/learning/flow-noise-by-perlin-and-neyret)
- Gustavson et al. (JCGT 2022, "psrdnoise") describe flow noise as rotating the noise's generating gradients, plus a domain warp along the gradient of the noise field. The paper supplies GLSL for tiling 2D and 3D simplex noise with this feature. — [JCGT 11(1):2, paper PDF](https://jcgt.org/published/0011/01/02/paper-lowres.pdf) (via search summary)
- A GLSL port of 2D flow noise by Stefan Gustavson exists under the MIT licence. — [gist (search result)](https://gist.github.com/drawcode/4c33290aa57acf4ad384f2c43f40473b) (identification via search summary; contents not fetched)

**Curl noise (Bridson, Hourihan, Nordenstam 2007)**
- The curl of a smooth potential is divergence-free, so the velocity field is incompressible. Plain noise flow fields contain sinks ("gutters") where particles collect. — [Bridson et al., "Curl-Noise for Procedural Fluid Flow", ACM TOG 26(3) art. 46](https://history.siggraph.org/?p=115355)
- The method handles boundaries: flow does not cross specified surfaces, and amplitude can be modulated in space. Kniss and Hart (2004) used the curl of Perlin noise earlier. — [Bridson et al. (via search summary)](https://history.siggraph.org/?p=115355)
- Schechter and Bridson (SCA 2008) later used simulated vorticity to rotate flow-noise gradients. — [Schechter & Bridson 2008](https://www.cs.ubc.ca/~rbridson/docs/schechter-sca08-turbulence.pdf)

**Advected textures (Neyret 2003)**
- The method combines layers of advected, periodically regenerated parameterizations according to a criterion based on local accumulated deformation. It also covers blending procedural textures without interpolation artifacts, and adding small-scale animation to low-resolution simulations. — [Neyret, "Advected Textures", SCA 2003, Eurographics DL](https://diglib.eg.org/items/c4bf80cc-23f0-4107-958d-e03c0b9c8ac4/full)
- It builds on Stam's approach of advecting three separately reset layers of texture coordinates. — [Peng et al. 2004 (cites Stam and Neyret)](https://cims.nyu.edu/~dzorin/papers/peng2004imt.pdf) (via search summary)
- The exact number of layers, the latency values and the deformation metric could not be read, because the INRIA HAL copy was bot-blocked.

**Neyret on Shadertoy**
- No specific Neyret Shadertoy flow shader was confirmed in the searches. — [search: shadertoy Neyret advection](https://godotshaders.com/shader/lava-shader/)
- A common lava shader is credited to "nimitz" on Shadertoy. — [Godot Shaders, Lava shader (port credits nimitz)](https://godotshaders.com/shader/lava-shader/)

### Inferences (behaviour of each technique)

**Pulses**
- The two-phase crossfade pulses, because contrast dips at every crossover where `wA = wB = 0.5`. Averaging two uncorrelated fBm samples lowers variance by about a factor of √2. This is the lava "breathing" the current shader shows.
- Fixes, from cheap to expensive:
  - Per-pixel phase noise.
  - A third phase, at 1/3 offsets.
  - Variance-preserving blending: `(a*wA + b*wB - 0.5) / sqrt(wA² + wB²) + 0.5`.
  - Lengthening the period relative to feature size and speed.
- Flow noise, curl-noise advection and plain scroll do not pulse, because nothing resets.

**Smears or stretches**
- Distortion without a reset smears.
- Distortion with a long period at high speed shows stretching just before each reset. Bound the maximum displacement per phase to about 0.5 to 1 feature size.

**Looks stationary or "swims"**
- Flow noise alone (rotating gradients without translation) swirls in place, and there is no net transport.
- Domain-warped fBm whose warp evolves over time but has no global translation also swirls in place. This is the "churning" read on falls.
- **Transport must come from a translation term.** Use `uv - flow*t` (with or without a reset), or a scroll along the fall.

**Costs, per fragment at GLSL 1.20 (inference; assumes about 4 to 5 fBm octaves of value or simplex noise is the pattern)**

| Technique | Cost |
|---|---|
| Plain scroll | 1× pattern |
| Two-phase | 2× pattern + 1 flow-map fetch |
| Three-phase | 3× pattern + 1 flow-map fetch |
| Directional flow, 4 cells | 4× pattern + 4 flow-map fetches (8× + 8 with the dual grid) |
| Flow noise | about 1.2 to 1.5× simplex per octave (gradient rotation is a sin/cos per lattice point) |
| Curl noise | needs derivatives: analytic about 1.5×, or finite differences 3× the potential |

- Replace procedural fBm with a pre-baked tileable noise texture to turn every "pattern" above into a single `texture2D`. This is the biggest saving available on GL2-era hardware.

### Gaps
- The Vlachos PDF body text could not be extracted, so the exact Valve cycle lengths, scale values and Houdini painting workflow were not verified first-hand.
- The Neyret 2003 layer count and regeneration criterion details were not readable (HAL was blocked).
- No benchmark numbers exist in the sources for any of these techniques. The cost table above is the researcher's estimate.

## Q2. Reducing the pulsing of the two-phase crossfade

### Takeaway
Stack these measures:
- Per-pixel noise phase offset (Valve, Catlike).
- Non-symmetric UV jump per phase (Catlike, ±0.25 max, for example 0.2).
- Flow offset of −0.5, so the pattern is undistorted at peak weight.
- A short displacement per phase (period × speed less than about 1 feature size).
- Optionally, a third phase or variance-preserving normalisation.

### Cited findings
- A noise phase offset spreads the reset into a wave. The source warns this only partly hides the pulse. — [Graphics Runner](https://graphicsrunner.blogspot.com/2010/08/water-using-flow-maps.html); [Catlike, Texture Distortion](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)
- UV jump: `uv += (time - progress)*jump`, with |jump| ≤ 0.25 per phase. A zero jump makes the pattern alternate between two states, and an odd phase count halves the loop. — [Catlike, Texture Distortion](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)
- The triangle weight `1 - abs(1 - 2*progress)` keeps `wA + wB = 1`. — [Catlike, Texture Distortion](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)
- Speed scales time, which changes loop duration. Flow strength scales the vector, which changes distortion without changing timing. — [Catlike, Texture Distortion](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)
- Directional flow replaces temporal blending with spatial blending, so it has no temporal reset pulse. — [Catlike, Directional Flow](https://catlikecoding.com/unity/tutorials/flow/directional-flow/)

### Inferences (recipe, GLSL 1.20)

```glsl
// flow: vec2 in world units/sec; ph: low-freq noise 0..1 (from flow-tex alpha or a cheap hash)
float T = 1.6;                                         // period (s)
float t = u_time / T + ph;
float pA = fract(t), pB = fract(t + 0.5);
float wA = 1.0 - abs(1.0 - 2.0 * pA);                  // triangle weight
vec2  jump = vec2(0.20, 0.25);
vec2  uvA = p - flow * T * (pA - 0.5) + (t - pA) * jump;           // flow offset -0.5
vec2  uvB = p - flow * T * (pB - 0.5) + (t + 0.5 - pB) * jump + 0.5;
float a = pattern(uvA), b = pattern(uvB);
float wB = 1.0 - wA;
float v = (a * wA + b * wB - 0.5) / sqrt(wA * wA + wB * wB) + 0.5; // variance-preserving
```

- **Choosing the period:** keep `|flow| * T` at or below 0.5 of the dominant feature wavelength, so per-phase stretch is small. Make T longer for slow pools (2 to 4 s) and shorter for fast channels.
- **Three phases** (offsets 0, 1/3, 2/3, each with weight `max(0, 1 - abs(3*p - 1.5)/1.5 …)`, normalised) make the contrast dip smaller. The cost is one more pattern evaluation.
- **Variance-preserving blend:** this keeps contrast constant across the crossover, which is the main visible "breath". Clamp the result afterwards. Inference; not found in the sources reviewed, but it is standard for blending noise.
- **For lava specifically**, apply the phase crossfade only to the high-frequency "detail/crack" layer. Move the low-frequency crust plates with a continuous, never-reset scroll along the local flow. Large features then carry the visible motion, and any residual pulse sits in small features where it reads as shimmer.

### Gaps
- There is no published quantitative guidance relating period to speed to feature size. The ratio above is a heuristic.

## Q3. Getting a flow field cheaply from the tile grid; what games do

### Takeaway
Industry practice is low-resolution flow maps, either painted or baked from geometry or simulation (Valve at about 4 texels/m; Houdini Labs Flowmap tools; Uncharted's vector-field advection).
For Delver, a 64x64 RGBA8 texture works at one texel per tile:
- RG: direction to the downhill neighbour or nearest fall.
- B: normalised distance from the source (or temperature).
- A: a phase-noise or "is lip" flag.

It would be generated in Java by a BFS over lava tiles and sampled with GL_LINEAR at `(tileXY + 0.5)/64`. That costs one extra fetch per fragment.

### Cited findings
- Valve authored flow maps in a painting tool, at about 4 texels per metre. — [Vlachos SIGGRAPH 2010 slides (via search summary)](https://www.advances.realtimerendering.com/s2010/Vlachos-Waterflow(SIGGRAPH%202010%20Advanced%20RealTime%20Rendering%20Course).pdf)
- **SideFX Labs flowmap tools:**
  - The tools generate flowmaps procedurally, allow manual combing with a brush, preview in Houdini, and bake from vertex colours via the Labs Games Baker.
  - Velocity is converted from world space to UV space.
  - Colour-space errors are a common pitfall.
  - Sources: [SideFX Labs Flowmap Tools](https://sidefxlabs.artstation.com/projects/oANqmW); [SideFX tutorial "Flowmaps: Houdini for games"](https://sidefx.com/tutorials/flowmaps-houdini-for-games); [Unreal forum](https://forums.unrealengine.com/t/how-to-export-flowmap-texture-from-houdini-to-unreal/714990)
- Andreas Glad's tutorial drives flowmap velocity from terrain geometry and curves before baking. — [SideFX tutorial](https://sidefx.com/tutorials/flowmaps-houdini-for-games) (via search summary)
- Naughty Dog's "Water Technology of Uncharted" (GDC 2012) describes a flow shader that uses a vector field to advect properties such as UV scrolling and displacement. — [GDC Vault](https://gdcvault.com/play/1015517/Water-Technology-of); [slides](https://de.slideshare.net/agebreak/water-technologyofunchartedgdc2012) (via search summary)
- Sea of Thieves water uses Tessendorf FFT ocean simulation. No source found says it uses flow maps for rivers. — [Ang, "The Technical Art of Sea of Thieves", SIGGRAPH 2018 Talks](https://history.siggraph.org/wp-content/uploads/2022/09/2018-Talks-Ang_The-Technical-Art-of-Sea-of-Thieves.pdf)
- Flow maps must be uncompressed and linear (non-sRGB). Compression blockiness shows under strong distortion. — [Catlike, Texture Distortion](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)
- Low flow-map resolution matters only under extreme deformation. — [Catlike, Texture Distortion](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)

### Inferences (Delver design)

**Java bake** (at level load, or when lava tiles change):
1. Seeds are the lava tiles adjacent to a lower lava tile (a lip, where a fall begins), plus any "source" tiles if Delver marks them.
2. Run a BFS outward over connected lava tiles to get `distToLip` per tile.
3. Flow direction is `-gradient(distToLip)`, computed as a central difference over the 4 neighbours and then normalised. Use a zero vector at isolated pools.
4. Blend in the game's channel scroll direction where the level defines one.
5. Optionally smooth with one 3x3 box pass. That gives bilinear-friendly, curl-poor flow, which is fine for lava.
6. Store a second BFS from the "source" (the top of a chain, or the tile farthest from any lip) as `distFromSource`, used for cooling.

**Encoding (RGBA8, GL_LINEAR, CLAMP_TO_EDGE, no mipmaps)**
- R, G: `dir*0.5 + 0.5`.
- B: `distFromSource / maxDist`.
- A: speed factor (0 for a still pool, rising to 1 near a lip). Speed can be derived as `1/(1 + distToLip)`.
- A 64x64 texture is 16 KB, and sampling costs one extra `texture2D`.
- Store the per-pixel phase noise in a separate small tileable noise texture, or compute it from a hash of world position.

**Shader sampling**
- `vec4 F = texture2D(u_flowTex, (worldXZ + 0.5) / 64.0);` (or the grid offset).
- Bilinear filtering gives smooth direction changes across tiles. Flow directions that oppose each other between neighbour tiles average to zero, so the bake must avoid that. The box smoothing and the BFS-gradient construction mostly do.
- Bilinear interpolation of encoded vectors shortens them at bends. Renormalise direction, and take speed from A.
- Fragments on a fall face sample the texel of the lip tile they belong to (pass the tile coordinate via the vertex position, or derive it with `floor`). This gives the fall the same speed and temperature as its lip.

**Fallback without uploading a texture**
- Compute the flow per vertex in Java and pass it as a vertex attribute or colour. Lava meshes are generated per tile, so this is cheap.
- However, per-vertex flow at tile corners interpolates the same way as GL_LINEAR, and a texture is easier to update.

### Gaps
- Uncharted and Sea of Thieves specifics (resolution, whether river flow maps were baked from slope) were not confirmed first-hand.

## Q4. Continuity pool → lip → fall → landing; lava-specific appearance

### Takeaway
Treat the whole chain as one 1D "flow coordinate" `s`, the arclength along the flow, measured in world units from the source. Every surface evaluates the same crust and crack pattern at `(s - speed*t, lateral)`.

Each zone changes three parameters:
- Speed: slow in pools, accelerating toward the lip, fastest on the fall, decelerating and spreading at the landing.
- Stretch: features elongate along the flow in proportion to local speed, because the pattern stretches as the liquid stretches.
- Temperature: cooling with distance and age, giving more crust; break-up at shear zones (the lip and the landing) exposes incandescent lava.

The volcanology supports this:
- Crust is an insulator and darkens fast.
- Glowing cracks appear where crust is torn or lifted.
- Faster shear and flow push lava toward the rubbly 'a'ā texture, and slow flow gives smooth or ropy pāhoehoe.
- The change is one-way downstream: pāhoehoe can become 'a'ā, never the reverse.

### Cited findings (volcanology)
- Pāhoehoe is smooth, billowy or ropy when solid. 'A'ā has a rough, clinkery surface over a dense interior. Pāhoehoe fronts advance as small lobes or toes that break out from the cooled crust. — [USGS Volcano Watch, "Pāhoehoe and 'a'ā lava flows"](https://usgs.gov/news/volcano-watch-pahoehoe-and-aa-lava-flows); [NPS, Lava flow forms](https://www.nps.gov/articles/000/lava-flow-forms.htm)
- A high effusion rate tends to form 'a'ā, and a low rate tends to form pāhoehoe. Viscosity is the key control. — [USGS Volcano Watch](https://usgs.gov/news/volcano-watch-pahoehoe-and-aa-lava-flows); [NPS](https://www.nps.gov/articles/000/lava-flow-forms.htm)
- Pāhoehoe upstream commonly turns into 'a'ā downstream, but not the reverse. This is controlled by gas content, viscosity change, and the rate of shear strain during flow and cooling. — [USGS publication, "Transition of basaltic lava from pahoehoe to aa…"](https://www.usgs.gov/publications/transition-basaltic-lava-pahoehoe-aa-kilauea-volcano-hawaii-field-observations-and-key)
- The two types often share the same chemistry within one eruption. Physical conditions decide the form. — [USGS Volcano Watch](https://usgs.gov/news/volcano-watch-pahoehoe-and-aa-lava-flows)
- Crust is a strong insulator. A crack in a recently crusted flow still glows even though the lava under the crust has stopped moving. — [USGS image "pahoehoe crack"](https://www.usgs.gov/media/images/pahoehoe-crack)
- Horizontal incandescent cracks along a pāhoehoe margin indicate inflation: supply beneath the crust lifts it. — [USGS image, pāhoehoe flow margin](https://www.usgs.gov/media/images/a-typical-portion-pahoehoe-flow-margin-near-flow-front-just)
- The hardened crust is pushed upward, exposing glowing lava beneath. — [USGS image](https://www.usgs.gov/media/images/hardened-crust-pahoehoe-lava-pushed-upward-fl)
- At a tube skylight, a stationary crust forms on the margins of the flowing lava because heat is lost through the opening. Edges crust over while the centre keeps flowing. — [USGS image, West Kamokuna skylight](https://www.usgs.gov/media/images/west-kamokuna-skylight)
- Lava flowing into cracks cools quickly against cold rock. — [USGS image](https://www.usgs.gov/media/images/lava-flowing-preexisting-cracks-and-cavities)
- **Rendering cue:** the flow-map height (relief) scale should rise with flow speed, and directional ripple tiling should shrink with speed. — [Catlike, Texture Distortion](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/); [Catlike, Directional Flow](https://catlikecoding.com/unity/tutorials/flow/directional-flow/)

### Inferences (continuity design)

**Shared coordinates**
- **Pools and channels:** `q = worldXZ` (1 unit = 1 tile). Pattern coordinates come from the two-phase flow along F.rg, plus a continuous scroll for the low-frequency plates.
- **Fall faces:** use `q = (along-edge world coordinate, worldY)`. The along-edge coordinate is worldX or worldZ, whichever runs parallel to the lip edge.
  - **Key to seam-free continuity:** at the lip, the pool's world coordinate perpendicular to the edge must map onto the fall's vertical coordinate with the same sign and speed.
  - For a lip at x = x0 with flow +x, the pool's pattern coordinate is `u = x - v*t`. On the fall use `u = x0 + (yTop - y) - v_fall*t`.
  - Then the pattern at the lip line is identical on both faces, at any time, as long as `v_fall == v_pool` exactly at the lip.

**Acceleration without tearing**
- A different speed on the fall than at the lip causes a seam only if the scroll speed changes abruptly.
- Instead, use a speed profile `v(y)` that equals `v_lip` at the top and grows downward (for example `v_lip + g*(yTop - y)`).
- Integrate it analytically into the pattern coordinate. In the lava's frame, a feature at depth d below the lip after time τ satisfies d = v_lip·τ + ½gτ². Invert that so each pixel looks up the pattern at the time-shifted coordinate:
  `τ(d) = (sqrt(v_lip² + 2*g*d) - v_lip)/g`, and `u = (x0 - v_lip*(t - τ(d)))` equivalent.
  - Simpler is `u_fall = x0 + τ(d)*v_lip - v_lip*t`, a pattern coordinate that equals the pool's at d = 0 and compresses time downward. Features therefore stretch vertically by a factor of `v(d)/v_lip`.
  - This gives the falling read: stretched streaks, continuous with the pool, and no reset needed (the flow is 1D and uniform across the width).
- The anisotropic stretch is automatic: the pattern coordinate along the flow changes more slowly per world unit as speed rises, so features elongate along the flow.
- Choose `g` so the stretch reaches about 3 to 6× at the bottom of a 1-tile fall.

**Crust breaking at the lip**
- Crust coverage is `crust = smoothstep(c0, c1, coolness + plateNoise)`.
- Coolness falls (it gets hotter) in shear zones:
  - Near the lip, use `F.a` (speed) and a band 0.3 to 0.5 tiles before the edge.
  - On the fall, use a constant "hot" bias.
  - Large crust plates, being low-frequency and continuously scrolled, split along the stretch direction: the cracks widen as the plates stretch. Implement this by thresholding the crack noise lower as the stretch factor rises.
- **Brighter on the fall:** raise emissive and lower crust coverage as `v(d)/v_lip` rises. This is consistent with crust tearing under shear (USGS, above), and with 'a'ā-like break-up at high strain rates.

**Landing**
- The receiving pool has a "splash zone" within about 0.5 to 1 tile of the fall's foot, taken from a BFS distance-to-landing channel. It can be packed into the bake, for example B as signed distance or a second texture.
- In that zone:
  - Add radial outflow from the impact line to F.
  - Add a churn term: high-frequency flow noise or a fast domain warp, applied only here, where churning is physically right.
  - Raise heat (fresh lava exposed).
  - Fade all of this out with distance.
- The pool's two-phase flow then carries the pattern away. Hot spots come from the landing, and crust re-forms downstream.

**Cooling with distance and age**
- Temperature is `T = 1 - k*distFromSource`, sampled from F.b. Optionally add `- k2 * stillness` (low speed means more crust, which matches the margins crusting at low flow).
- Map it through a blackbody-like ramp: bright yellow, then orange, then dull red, then a black crust whose cracks still glow. Crack glow should persist even where the surface is "stopped", because crust insulates (USGS "pahoehoe crack").
- **Pāhoehoe vs 'a'ā:** use smooth, ropy, low-frequency crust (ridges perpendicular to the flow, from directional-flow ripples) in slow pools. Use clinkery, high-frequency, broken crust downstream of falls and in fast channels. Never let it revert to smooth downstream, matching the one-way pāhoehoe→'a'ā transition.

**Sharing the scroll speed with the game**
- Delver supplies a scroll speed for falls and channels. Use that value as `v_lip` and as the channel `|F|` scale, so the pool, the fall and the original game scroll agree.

### Gaps
- No source was found that documents a game's lava pool-to-fall continuity technique specifically. The design above is synthesis.
- No quantitative crust-formation timescales were gathered, so the cooling constant k is an art parameter.

## Q5. Avoiding seams where pool and fall textures meet

### Takeaway
Seams come from three things:
- Different coordinate frames on the two faces.
- Different scroll speeds or phases at the shared edge.
- Different per-phase resets on each side.

Evaluate both faces in a shared world-space frame, with identical pattern frequency, phase noise and speed at the edge line. Use a reset-free 1D scroll on the fall that matches the pool exactly at the lip.

### Cited findings
- Apply tiling after flowing and before the phase offset, so that speed does not depend on tiling. This matters when two surfaces use different tiling. — [Catlike, Texture Distortion](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)
- Hard per-cell UV jumps create mip seams. Use overlapping cells with triangle weights. — [Catlike, Directional Flow](https://catlikecoding.com/unity/tutorials/flow/directional-flow/)
- Flow vectors in Houdini-baked flowmaps are converted between world space and UV space. A mismatch in the conversion or colour space produces wrong flow. — [SideFX forum / Unreal forum threads](https://forums.unrealengine.com/t/how-to-export-flowmap-texture-from-houdini-to-unreal/714990)

### Inferences
- **Phase noise and pulsing must also match at the lip.** If the pool uses two-phase flow and the fall uses a continuous scroll, the pool's crossfade still pulses right next to a fall that does not.
  - **Fix:** near the lip (F.a, the speed term), fade the pool from the two-phase flow to a continuous scroll along F, `u = s - v*t`. The flow there is nearly uniform anyway, so no reset is needed.
  - The last 0.5 tile of the pool and the fall then share one continuous pattern exactly.
- **Use world-space `t` and shared uniforms** for speed and time on both shaders, or one shader with a "face kind" branch. Never use per-mesh time offsets.
- **Matching octaves and frequency:** the fall's horizontal axis must use the same frequency as the pool's lateral axis. Only the along-flow axis stretches.
- **Normals and lighting differ** between the horizontal pool and the vertical fall. Lava is mostly emissive, so make emissive dominate near the lip, which hides the shading discontinuity. A 1 to 2 px brighter "lip glow" line is physically plausible (shear exposes hot lava) and masks any residual seam.
- **Landing seam:** the fall's bottom edge meets the receiving pool where the splash and churn zone is strongest, so a mismatch there is naturally hidden. Continuity at the bottom is less critical than at the lip.
- **Precision:** with GLSL 1.20 `float` and `u_time` growing large, `v*t` loses precision after hours.
  - Wrap time per pattern period in Java (`t mod (period*LCM)`). Alternatively, upload `fract(v*t / patternPeriod)*patternPeriod` per speed class. This keeps the pattern continuous if the noise tiles at that period.
  - Avoid wrapping a non-tiling noise, which pops.

### Gaps
- There is no external source on fall/pool seam handling in shipped games. All of the above is engineering inference from the cited primitives.
