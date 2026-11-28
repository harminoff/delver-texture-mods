# Making waterfalls and lavafalls read as falling (shader recipes for HD Delver falls)

Scope: vertical "fall" faces 0.5 to a few tiles tall, single-pass GLSL 1.20 fragment shader; inputs are world position, the fall's place (across, down), time, and scroll speed. The Java side knows where falls land.

Research notes: context-mode fetch was broken (missing 'turndown' module), so pages were read with WebFetch. Reddit could not be fetched, the Valve dev wiki returned 403, and both Portal 2 PDFs arrived as undecodable binary (no pypdf, no poppler). Claims about the Portal 2 paper therefore come from search-result excerpts of the slides and the GDC 2011 Grimes deck, not from a full read.

## Q1. Standard waterfall shader recipes (what makes a vertical flow read as falling)

### Takeaway
Every breakdown found uses the same core: a continuous one-way pan of noise or streak textures down the fall, with no flow-map phase reset. Two or more layers at different scales and speeds are added together. The pattern is stretched along the fall, and its scale or speed changes with height (UV squeeze, or a `pow` on V). A hard alpha or step threshold on the scrolling noise erodes the sheet into gaps, and a height mask (vertex color) adds foam and whiteness toward the bottom. The splash at the base is a separate element (disc, ripple mesh, particles), not part of the sheet shader.

### Cited Findings
- **RiME-style waterfall (Unity / Amplify, after Simon Trümpler's talk)** — [The Rookies](https://www.therookies.co/blog/stylized-vfx-in-unity-a-rime-inspired-waterfall/), [80.lv part 3](https://80.lv/articles/creating-a-stylized-waterfall-in-unity-part-3)
  - **Panning:** one grayscale base texture is read by two panners at different speeds and directions, and the outputs are added "for a more random look". One panner uses negative U tiling to flip the pattern so the two layers do not correlate.
  - **Mask and color:** the added grayscale drives opacity, vertex displacement and the color lerp between blue and white foam.
  - **Erosion:** render type "transparent cutout". Values above 0.5 are visible and values below are cut, so breakup comes from the scrolling mask dipping under the threshold.
  - **Foam toward the bottom:** vertex color runs dark at the top to light at the bottom. It is added to the color (clamped) so the bottom turns whiter, and the white border around broken areas comes from this. Vertex color also scales displacement (more at the bottom and bend) and inverts into roughness (bottom rougher).
  - **Normal map:** only one scrolling layer, because it moves fast. R and G are scaled to about 0.23 (60/255) to calm it.
  - **Speed variation with UV density:** UVs are warped so the texture moves at different speeds. Tighter UVs move faster in 3D, and the bend is stretched to slow it. The author says he would exaggerate this more.
  - **Seam rule:** U tiling must be a whole number or a seam appears (2.2 is given as the failing example).
  - **Volume:** two extra copies of the mesh sit inside it, sharing UVs but offset or flipped.
- **RiME base ripple** — [80.lv part 1](https://80.lv/articles/creating-a-stylized-waterfall-in-unity-part-1)
  - Where the fall meets the pool, a custom ripple mesh is panned right to left in UV, which reads as inward-to-outward motion.
  - Its UVs are distorted so the texture moves faster at the center than at the edges, and the ripples seem to slow as they spread.
  - UV island edges are snapped to 0–1 in V to avoid a seam.
- **RiME origin** — [simonschreibt.de](https://simonschreibt.de/gat/stylized-vfx-in-rime/), [Unreal Fest Europe 2018 listing](https://www.unrealengine.com/events/unreal-fest-europe-2018/stylized-vfx-in-rime)
  - The edges use a linear vertex-color transition, which can be sharpened with nodes to control border hardness.
  - The talk covers RiME's water materials, including cascades and ripples.
- **Season: A Letter to the Future** — [RealtimeVFX](https://realtimevfx.com/t/how-we-made-waterfall-in-season-a-letter-to-the-future/23420)
  - **Structure:** separate foam, water body, highlight and splash elements, all opaque or masked (no transparency).
  - **Speed illusion:** a power below 1 on the V axis of the UVs stretches the foam and squeezes the top. This is acceleration done as non-linear V, not as a speed ramp.
  - **Water body:** a sharper (unblurred) version of the foam texture, stretched with a power, makes the downward pattern.
  - **Top masking:** a Z-axis mask from the vertex normal. Textures are world-aligned, so instances need no UV work.
  - **Highlight:** a mask times stretched noise, in a brighter color.
  - **Splash:** two cell noises at different sizes and speeds, added, times a radial gradient. Erosion is driven from Niagara.
  - **Per-instance variation:** object position, divided by a scalar, feeds a parameter so neighbouring falls differ.
- **Unity "nature shaders" (Shader Graph, 2022 LTS)** — [Unity blog](https://unity.com/blog/engine-platform/nature-shaders-with-shader-graph-in-2022-lts)
  - Falling water uses two Voronoi nodes "each with different tiling and offsets".
  - Layering: a larger-scale noise scrolls slowly and a smaller-scale noise scrolls faster.
  - Vertex color: blue marks thicker foam and splashes where water leaves the upper ledge and strikes the lower one. Red lerps between the vertical and horizontal parts for a smooth lip transition.
  - Ripples at the base are a separate disc plane with tiled noise as alpha.
- **Godot "2D waterfall"** — [godotshaders.com](https://godotshaders.com/shader/2d-waterfall/)
  - **Scroll:** the gap mask scrolls with `UV.y + -TIME * speed`. The refraction map scrolls at half that speed, which gives two-speed parallax.
  - **Gaps:** noise is multiplied by `scale * gap_stretch` to squeeze it into gap shapes. Pixels below a `flow_gaps` threshold get alpha 0, and a band of `highlight_width` above the threshold is tinted the highlight color, giving bright rims on the gaps.
  - **Wobbly edges:** a much slower, anisotropic noise (`TIME * 0.1`, scale `vec2(0.15, 0.6)`) shapes the left, right, top and bottom boundaries. The author notes that removing the top-edge term pins the top so it does not move.
- **Unreal streaklines** — [Tobias Boström, ArtStation](https://tobiasbostrom.artstation.com/projects/3EeyG2)
  - Two panning noise textures moving downward make the streaklines (from a search snippet; the page was not opened).
- **Minions Art Shader Graph waterfall** — [Patreon](https://www.patreon.com/posts/shader-part-2-24996282)
  - A Time node scrolls the textures, and foam detail comes from stepping a triplanar noise with Voronoi (from a search snippet).

### Inferences
**Why these recipes read as falling.** Every cue is strictly one-directional and continuous:
- A pattern that only ever moves down at a steady rate.
- Streaks that are long along the fall and thin across it.
- Layers moving at different speeds, which gives parallax depth.
- Breakup that travels with the flow.
- Whiter, rougher water at the base.

None of the sources use flow-map phase blending on the falling sheet itself.

**Recipe A, two-layer stretched streak noise (GLSL 1.20)**
- Let `u` be across the fall and `v` be distance down from the lip, both in world units.
- `p1 = vec2(u * 6.0, v * 0.8 - t * spd)`: anisotropic about 1:7.5, so features are tall and thin.
- `p2 = vec2(u * 11.0 + 3.1, v * 1.5 - t * spd * 1.6)`: a second, finer layer that moves faster.
- `n = 0.6 * vnoise(p1) + 0.4 * vnoise(p2)`.
- Cost: 2 value-noise taps (about 4 hash plus mix each), so roughly 30–40 ALU. Using 2 fBm octaves per layer doubles that.

**Recipe B, acceleration with height**
- Replace `v` with `vv = pow(v / H, k) * H`, k about 0.6–0.8, mirroring Season's "power below 1 on V".
- Alternatively, use a physics-motivated scroll phase. Distance fallen is `d = v0*t + 0.5*g*t^2` and speed is `sqrt(v0^2 + 2*g*v)`. A fragment shader cannot integrate per particle, but feeding `s(v) = (2/g) * (sqrt(v0^2 + 2*g*v) - v0)` as the "time to reach height v" makes `phase = time - s(v)` an exact steady-state solution. Sampling noise at `(u, phase * C)` gives streaks that stretch as they fall. This is my derivation (basic kinematics), not from a source. Cost: 1 sqrt.

**Recipe C, erosion and gaps**
- `a = smoothstep(th - w, th + w, n)` with `th` rising toward the edges in `u`, so the sides fray. This follows RiME's 0.5 cutoff and the Godot `flow_gaps` threshold.
- Add a highlight band, `smoothstep(th, th + hw, n) - smoothstep(th + hw, th + 2hw, n)`, for bright rims, as in the Godot shader.
- If the fall face must stay opaque in Delver (a solid wall face), use darkened or "deeper" color in place of alpha.

**Recipe D, lip and base masks from `v / H`**
- Lip: `lip = 1.0 - smoothstep(0.0, 0.15, v)`. It is brighter and smoother, so the top looks like a glassy roll-over.
- Base: `base = smoothstep(H - 0.35, H, v)`. Use it for whiter, rougher water and more erosion (lava: a hotter splash glow).
- The base glow can be tied to a Java-side flag for where the fall lands.

**Rough total:** 2 noise layers plus 1 edge-noise tap plus masks, about 60–90 ALU per pixel. That is cheaper than domain-warped fBm with two flow phases, which costs about 2x the fBm.

### Gaps
- I found no written breakdowns of Breath of the Wild, Sea of Thieves, Ori or Hollow Knight waterfalls. A Cyanilux waterfall tutorial was not found either, only a tweet referenced in a Godot repo README ([github](https://github.com/frepiso/godot-waterfall-shader)).
- No numeric scroll speeds or anisotropy ratios were published in any source read. The 1:4–1:10 ratio is a suggestion, not a cited value.
- The speed ~ sqrt(2gh) acceleration is not cited by any game source. Sources use UV squeeze (RiME) or a `pow` on V (Season) instead.

## Q2. Lavafalls specifically

### Takeaway
I found no dedicated real-time lavafall shader breakdown. What exists is general lava material practice (crust masks, emission from noise, flow banding) plus practitioner advice:
- Animate with a flow map on static geometry, bake a viscous sim to vertex animation textures, or move a mesh along a spline (the Trümpler method).

Lava-specific falling cues therefore have to be built from the waterfall recipes with lava shading.

### Cited Findings
- A SideFX forum reply on "best practices to create a lava fall" offers three options: a flow-map texture on a static mesh, a viscous fluid sim exported as vertex animation textures, or a mesh moving along a spline (credited to Simon Trümpler) — [SideFX forum](https://www.sidefx.com/forum/topic/72541/)
- Houdini's DownHillLavaFlow example animates entirely in the shader with static geometry — [SideFX docs](https://sidefx.com/docs/houdini/examples/nodes/shop/material/DownHillLavaFlow.html) (search snippet)
- An Unreal lavafall utility (hippowombat/UE4_DWF) is a "semi-dynamic waterfall function" with an example lava river material. Its forum page gives no shader details — [Unreal forums](https://forums.unrealengine.com/t/free-lavafall-utility-example-material/140737)
- A Fab asset pack ships "Dripping lava-falls meshes" with flow-map-controlled lava shaders — [Fab](https://www.fab.com/migrated-listing/aa264104d5d5446a816a8c9a3550e960) (search snippet)
- **Lava shading building blocks** (search snippets, not deep reads):
  - Masks separate cooled crust from glowing cracks, with animated emission and UV distortion — [Gooburr/CG-nov-20](https://github.com/Gooburr/CG-nov-20)
  - Lowering a temperature parameter cools the seams to dull red — [shadcn magma shader](https://www.shadcn.io/shaders/magma-shader)
  - Brighter noise regions get an emissive boost, and noise scrolls on independent X and Y — [Godot lava shader](https://godotshaders.com/shader/lava-shader-animated/)
  - Real lava shows strong flow banding, so the flow scale should show visible current lines — [aitextured guide](https://aitextured.com/articles/comprehensive-guide-lava-textures-pbr-workflows-3d-art.html)
- A Shader Sketchbook lava piece is "mostly flowmap-driven UVs" with detail layers at different offsets and heightmap blends. This is pool or river lava, not a fall — [ArtStation](https://awhitebocs.artstation.com/projects/NyWv8g) (search snippet)

### Inferences
**Recipe L, lavafall sheet (built from Q1 findings plus lava shading; my synthesis)**
1. **Coordinates:** `u` across, `v` down. Viscous lava is slower than water, so use about 0.3–0.5x the water scroll speed. Keep the acceleration from Recipe B mild (k about 0.85).
2. **Hot ropes:**
   - `r = vnoise(vec2(u * 5.0, vv * 0.5 - t * spd))`, about 1:10 anisotropy, gives long vertical ropes.
   - Sharpen with `heat = pow(r, 2.0)` or `smoothstep(0.45, 0.8, r)` so the ropes are bright cores with darker, cooled gaps between them.
3. **Slow across-only wobble:** offset `u` by `0.08 * (vnoise(vec2(u * 2.0, vv * 0.3 - t * spd * 0.5)) - 0.5)`. This is distortion across the fall but never along it, so ropes sway without the flow appearing to reverse. Do not warp `v`, because warping `v` is what makes it churn.
4. **Crust plates carried down:**
   - Compute cell noise or thresholded noise on `vec2(u * 3.0, vv * 1.2 - t * spd)` (same speed as the ropes, so the plates ride the flow).
   - `crust = step(0.7, c) * (1 - lip)`, darkened and with emission removed.
   - Plates stretch vertically as they accelerate, if `vv` comes from Recipe B.
5. **Heat versus height:** hottest at the lip, where it pours from the pool and breaks crust. Crust coverage may rise slightly with `v`. Add a bright glow band at the base, where it lands and churns, and add the base splash or glow only where Java says the fall lands.
6. **Color:** lerp the existing lava ramp by `heat * (1 - crust)`, so falls share the pool palette and the seam at the lip matches.
- **Cost:** 3–4 value-noise taps plus a pow, about 60–100 ALU. That is cheaper than the current domain-warped fBm with two flow phases (about 2x warped fBm, which is often 10+ noise taps).

### Gaps
- No primary-source lavafall breakdowns from Minecraft shader packs, Elden Ring, Diablo, Ratchet & Clank, Mario or Spyro were found in this pass.
- The reddit r/godot "how can I make this lavafall look better" thread could not be fetched.
- Claims about real viscous falling sheets (thick ropes, cooled darker strands) are my visual reasoning, not cited.

## Q3. Why two-phase flow-map crossfades swirl or pulse on fast uniform flows, and what to use instead

### Takeaway
The two-phase method exists only to hide the periodic reset of a spatially varying distortion. It distorts the pattern, so it must be isotropic, and it pulses or repeats on each cycle. Catlike Coding says texture distortion suits "very turbulent or very sluggish flows". A uniform-direction fall needs neither, so a plain continuous scroll (which never needs resetting) is the correct tool. Domain warp, if kept at all, should stay small and act across the fall only.

### Cited Findings
- **Why the two phases exist:** distortion uses a sawtooth time, so it must reset. Blending two offset phases hides the reset. Fading to the undistorted texture would reveal "a fixed texture fade in and out, which would destroy the illusion of flow". Fading to black makes a pulse that is "very obvious because it happens everywhere at once", fixed with a per-pixel noise time offset — [Catlike Coding, Texture Distortion](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)
- **Loop and repetition:** two half-period phases halve the loop, so the animation "loops twice per second". Offsetting phase B's UVs (a "jump" of about 0.2–0.25) reduces repetition — [Catlike Coding](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)
- **Uniform flow vector:** a single flow vector for the whole material "looks like a rigid sliding surface" — [Catlike Coding](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)
- **Flow offset:** offsetting progress by −0.5 means "there is no distortion at the peak of each phase" — [Catlike Coding](https://catlikecoding.com/unity/tutorials/flow/texture-distortion/)
- **Distortion versus alignment:** distortion stretches or squashes the pattern "in any direction", so the pattern must be isotropic. Its waves end up "elongated along the flow direction, instead of being perpendicular to it", so the direction is hard to read. Distortion "works best for either very turbulent or very sluggish flows". The directional-flow alternative aligns the pattern with the flow instead of distorting it — [Catlike Coding, Directional Flow](https://catlikecoding.com/unity/tutorials/flow/directional-flow/)
- **Pattern size follows speed:** "rapidly flowing streams have many small ripples, while slower regions have fewer larger ripples". Tiling is scaled by flow speed. Nearly uniform flow shows repeated pattern streaks, fixed with UV jitter — [Catlike Coding, Directional Flow](https://catlikecoding.com/unity/tutorials/flow/directional-flow/)
- **Valve's two problems:** Portal 2 names "Repetition – the same normals will flow through the same point on the mesh" and "Pulsing – the surface appears to pulse in a repeating pattern". Each layer is offset half a phase to hide its restart, and a noise texture offsets the phase per pixel against pulsing — [Vlachos, SIGGRAPH 2010 slides](https://www.advances.realtimerendering.com/s2010/Vlachos-Waterflow(SIGGRAPH%202010%20Advanced%20RealTime%20Rendering%20Course).pdf), [SlideShare copy](https://www.slideshare.net/slideshow/siggraph-2010-water-flow-in-portal-2/4899875). These quotes come from search excerpts; the PDF could not be text-extracted here.
- **Valve, GDC 2011 (Bronwen Grimes):** "We sample the color twice at opposite phases, and use the cycled noise values to blend the two phases together" — [GDC2011 Grimes deck](https://www.hlportal.de/files/GDC2011_BronwenGrimes_NonstandardTextures.pdf) (search excerpt)
- **Where pulsing comes from:** a UDK reimplementation notes visible pulsing is mostly driven by strong normals and specular — [SlideShare waterflowudk](https://www.slideshare.net/slideshow/waterflowudk/17841018) (secondary source)

### Inferences
**Diagnosis of the current HD Delver lava falls.** Three things combine to cause the swirling:
- Domain-warped fBm moves features in all directions locally, so the warp field reads as rotation.
- The two phases are each displaced by up to one flow length and then crossfaded, so features appear, slide and fade, which is the Valve "pulsing".
- The warp is isotropic noise with no along-fall stretch, so nothing reads as a vertical streak.

**Fix for a fall.** The flow direction is constant (down), so `p = base - dir * speed * t` never needs a reset. Precision is the only concern: `t` grows without limit. Wrap time with a period equal to the noise period, or use a large-period lattice hash, so that `fract`/`mod` is exact.

**Keeping some churn for lava.** Apply the warp only to `u` (across), at low amplitude and low frequency, and scroll the warp field at the same speed as the pattern so the warp rides with the flow. A static warp makes features "swim" in place.

### Gaps
- I could not read the Portal 2 paper text, so I could not confirm its exact phase period or any explicit statement that the method is unsuited to waterfalls.
- I found no source stating "use plain scroll for waterfalls" in those words. The conclusion is inferred from the fact that every waterfall breakdown uses panners (Q1) plus Catlike's statement that distortion suits only turbulent or sluggish flows.

## Q4. Top lip, bottom splash, and avoiding seams or tiling repeats

### Takeaway
- **Lip:** handled with masks, either a vertex color or normal Z gradient that lerps from horizontal-pool shading to the vertical sheet (Unity uses red vertex color, Season uses a normal-Z mask), or by pinning the edge noise at the top (Godot).
- **Base:** separate splash, ripple, foam elements, plus whiter and rougher color toward the bottom.
- **Seams:** integer tiling across wrapped UVs, world-aligned textures, several uncorrelated layers (a flipped or negatively tiled copy, different scales and speeds), and per-instance offsets from object position.

### Cited Findings
- **Lip transition:** red vertex color lerps between the vertical and horizontal parts. Blue marks foam where water drops from the upper ledge and strikes the lower one — [Unity blog](https://unity.com/blog/engine-platform/nature-shaders-with-shader-graph-in-2022-lts)
- **Top masking:** a Z-axis mask from the vertex normal. Textures are world-aligned, and instance offsets control variation — [RealtimeVFX, Season](https://realtimevfx.com/t/how-we-made-waterfall-in-season-a-letter-to-the-future/23420)
- **Pinned top:** removing the top-edge noise lines pins the top so it does not move — [godotshaders 2D waterfall](https://godotshaders.com/shader/2d-waterfall/)
- **Bottom whitening:** vertex color dark-top to light-bottom whitens foam at the base and scales displacement there — [The Rookies](https://www.therookies.co/blog/stylized-vfx-in-unity-a-rime-inspired-waterfall/)
- **Splash and base foam:** a tiled round hand-painted texture drives world-position offset for the bottom foam. Splashes are two cell noises times a radial gradient, and particles dissolve through the opacity mask — [RealtimeVFX, Season](https://realtimevfx.com/t/how-we-made-waterfall-in-season-a-letter-to-the-future/23420)
- **Base ripples:** a separate ripple disc panned outward, with UV-distorted speed falloff — [80.lv part 1](https://80.lv/articles/creating-a-stylized-waterfall-in-unity-part-1); [Unity blog](https://unity.com/blog/engine-platform/nature-shaders-with-shader-graph-in-2022-lts)
- **Seams and repetition:** U tiling must be whole numbers or a seam appears. Two panners at different speeds and directions, one with negative U tiling, are added to break repetition — [The Rookies](https://www.therookies.co/blog/stylized-vfx-in-unity-a-rime-inspired-waterfall/)
- **Repeated streaks on uniform flow:** nearly uniform flow shows repeated pattern streaks, and jittering UVs obscures them — [Catlike Coding, Directional Flow](https://catlikecoding.com/unity/tutorials/flow/directional-flow/)

### Inferences
**For Delver.** The fall's (across, down) coordinates replace vertex color. Hash the fall's world position into a per-fall seed (`u` offset, speed scale 0.9–1.1) so adjacent falls do not scroll in lockstep. Take `u` from world position along the face, not per-tile UV, so multi-tile falls do not repeat every tile.

**Seamless lip with the pool.** At `v = 0`, make the fall's color match the pool shader: same palette, plus the pool's heat value if it can be cheaply evaluated at the lip's world XZ. Blend over the first 0.1–0.2 units.

**Tiling period.** Procedural value noise on an unbounded lattice has no tiling period, so the only "repeat" is the one created by wrapping time. Choose the wrap period P (in seconds) so `spd * P` is a whole multiple of the lattice period in `v` (for example a hash with mod 289). Alternatively, wrap at several minutes so the repeat is never noticed. Two layers with incommensurate speeds (1.0 and 1.618) hide any residual repeat.

**Base on the Java side.** Pass a "lands-in-pool" flag or the pool type per fall face so the base band shows splash brightening (water) or a bright, churned glow (lava). Without the flag, keep the base band subtle.

### Gaps
- No source quantified how wide the lip blend or base foam band should be.
- No source discussed float-precision drift of an ever-growing time uniform in GLSL 1.20. The wrap advice is general practice, not cited.
