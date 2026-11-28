# Temporal reprojection and accumulation for screen-space lighting terms (shadows, AO, reflections) in a GL2-era libGDX post filter

Scope: add a history buffer to the HD Delver full-screen post filter so the noisy per-frame lighting terms (screen-space torch shadows, 20-sample AO, floor reflections) are averaged over frames. This is not full-scene TAA: no projection jitter and no history of final color, so the pixel art stays crisp.

Local context, from the repo rather than the web: `mods/HDDelver/src/hddelver/DepthCanvas.java` renders the frame into an RGBA8888 FrameBuffer with a `GL_DEPTH24_STENCIL8` depth-stencil texture (NEAREST, clamp), bound on texture unit 4 as `u_depth`. Depth is therefore 24-bit integer, non-linear (hyperbolic), and sampled point-wise. The mod already calls LWJGL `org.lwjgl.opengl.GL11` directly (Main.java:1176), so calling LWJGL entry points beyond libGDX's `GL20` interface is an established pattern.

## 1. Reprojection from depth plus the previous camera matrix: math, depth precision, moving objects without motion vectors

### Takeaway
For a first-person camera over static level geometry, "camera-only" reprojection is exact apart from depth quantization. Reconstruct NDC from the depth texture, multiply by `prevViewProj * inverse(currViewProj)` (one CPU-built mat4), divide by w, and sample history at the result. This is what Frostbite 2/SOMA-style temporal SSAO did ("reverse reprojecting the view space position"). Moving objects (monsters, items, projectiles) get no velocity, so they must be caught by rejection tests and not by motion vectors.

### Cited findings
- SOMA (Frictional Games, Peter Wester, 16 Jan 2014) reprojects SSAO by "reverse reprojecting the view space position of a pixel to the view space position it had the previous frame". It does not mention a motion-vector buffer. It weights history by the world-space distance between the reprojected points, and also by the difference in SSAO value between frames, "which removes trailing". The same post says Frostbite 2 used reverse reprojection. — [Game Developer / Frictional](https://gamedeveloper.com/programming/generating-smooth-and-cheap-ssao-using-temporal-blur)
- Karis (UE4, SIGGRAPH 2014) reprojects with the motion-blur velocity buffer ("Remember to remove jitter"). Velocity needs to be accurate: "Minor imprecision will streak a static image", which is why UE4 uses a 16:16 RG velocity buffer. "Motion without correct velocity will smear." — [Karis 2014 slides](https://de45xmedrsdbp.cloudfront.net/Resources/files/TemporalAA_small-59732822.pdf)
- Karis 2014: a depth compare alone is a weak ghosting test, because "All samples don't share same depth". Velocity weighting fails under "Shading changes" and "Translucency". This is why neighborhood clamping took over for color TAA. — [Karis 2014](https://de45xmedrsdbp.cloudfront.net/Resources/files/TemporalAA_small-59732822.pdf)
- Karis 2014 and Salvi 2016 both dilate velocity at silhouettes: Karis takes the "front most velocity", Salvi picks "the longest motion vector" in the 3x3. Playdead's INSIDE TAA does `find_closest_fragment_3x3(uv)` (the nearest-depth texel's velocity) under `USE_DILATION`. — [Karis 2014](https://de45xmedrsdbp.cloudfront.net/Resources/files/TemporalAA_small-59732822.pdf); [Salvi 2016 notes](https://developer.download.nvidia.com/gameworks/events/GDC2016/msalvi_temporal_supersampling.pdf); [Playdead TemporalReprojection.shader](https://github.com/playdeadgames/temporal/blob/master/Assets/Shaders/TemporalReprojection.shader)
- Bitsquid/Stingray (10 Sep 2015) temporal SAO uses a relative depth test, credited to Huw Bowles' "Iterative Image Warping": `depth_similarity = saturate(pow(prev_depth/current_depth, 4) + DEPTH_MIN_SIMILARITY)`. It lowers trust for fast pixels (`velocity_similarity = saturate(velocity * VELOCITY_SCALAR)`). It handles moving objects with a per-pixel "moving bit" in the depth buffer: AO samples that touch moving pixels raise a "dangerous samples" term, smoothed over time with `lerp(..., prev, 0.9)`. This removed "most" ghosting from moving objects. — [Bitsquid blog](https://bitsquid.blogspot.com/2015/09/temporal-reprojection-and-sao.html)
- Depth precision: a standard depth buffer stores a value proportional to 1/z, so precision piles up near the near plane, and "Moving the near plane closer" makes the distribution more lopsided. In Reed's simulation (near 0.1, far 10K, int24), a precomposed view-projection matrix left 45% of the depths indistinguishable and 18% swapped. Separate matrices gave 77% indistinguishable and 0% swapped, so float arithmetic error, not only quantization, matters (3 Jul 2015). — [Reed, Depth Precision Visualized](https://www.reedbeta.com/blog/depth-precision-visualized/)
- Wronski (AC4-era temporal SSAO, 27 Apr 2014) packed "16bit depth ... in 2 8-bit channels" next to AO in the history, and his motion vectors were 8-bit. This shows that rejection can run on modest depth precision. — [Wronski 2014](https://bartwronski.com/2014/04/27/temporal-supersampling-pt-2-ssao-demonstration/)

### Inferences
- **Math (GLSL 1.20, no extensions):**
  ```glsl
  uniform mat4 u_reproj;      // = prevViewProj * inverse(currViewProj), built on CPU in double precision, then cast
  float d = texture2D(u_depth, uv).r;                 // [0,1] window depth
  vec4 ndc = vec4(uv*2.0-1.0, d*2.0-1.0, 1.0);        // GL convention, depth range [-1,1]
  vec4 p = u_reproj * ndc;  vec2 prevUV = (p.xy / p.w)*0.5 + 0.5;
  float prevD = (p.z / p.w)*0.5 + 0.5;               // expected depth of this point last frame
  ```
  Build `u_reproj` on the CPU with libGDX `Matrix4` (float) or, better, in doubles. Reed's numbers show that one composed matrix in float loses noticeably more precision than separate matrices. For the rejection test, compare **linearized** depths, such as `prevLin(prevD)` against the linearized depth stored in the history's own channel, with a relative threshold: `abs(a-b)/max(a,b) < ~1-3%`, or Bitsquid's `pow(ratio,4)` form. Don't compare raw hyperbolic depth values, whose spacing changes with distance.
- **Precision for Delver:** with D24 and a typical libGDX near plane (0.01-0.1) over corridors a few tens of units long, the relative depth error stays well under 1% at mid range. Pure rotation, the most common first-person motion, does not depend on depth at all: `u_reproj` then reduces to a homography, so depth error only matters when the player translates. The real Delver camera near/far values were not checked (see Gaps).
- **Moving objects without motion vectors:** camera-only reprojection treats a moving monster as static geometry, so its AO/shadow history is fetched from where its pixels would be if it hadn't moved. Mitigations, cheapest first:
  1. depth-disocclusion test (catches the background that a moving sprite uncovers, but not the trail it leaves across same-depth surfaces);
  2. value-difference or neighborhood clamp on the lighting term (SOMA's "difference in SSAO value"; see section 3);
  3. a "moving" mask. The game knows which entities move. Drawing them with a stencil bit (the DepthCanvas texture already carries stencil, but a filter can't sample stencil in GL2; it would need a separate mask render, or the alpha channel of the color FBO) and forcing low history weight there copies UE4's "Responsive AA" stencil flag and Bitsquid's moving bit.
- Delver's billboard sprites (monsters, items) face the camera. Their depth changes as the camera orbits, even when they're stationary, so expect extra disocclusion rejections around sprites. That's harmless; it only costs convergence there.

### Gaps
- Delver's actual camera near/far planes and FOV were not looked up, so the depth-precision numbers are generic.
- No primary source was found that quantifies reprojection error for 16-bit depth specifically. Wronski shows that 16-bit depth worked for AO rejection, but gives no thresholds.

## 2. History buffers in GL2: ping-pong FBOs, RGBA8 vs float, storing only the lighting term, bilinear vs nearest

### Takeaway
Use two RGBA8 FBOs and ping-pong them (read last frame's, write this frame's). Store the **lighting factors only**: shadow visibility, AO, reflection, and linear depth packed into the remaining channels. Then multiply them into the crisp, un-accumulated albedo/color in a final composite. That needs either two passes (accumulate, then composite) or MRT (`glDrawBuffers` is core in GL 2.0). 8-bit is enough for AO/shadow factors when stored in gamma-like space and dithered. Float (RGBA16F) needs ARB_texture_float and is optional. Sample history bilinearly for smooth factors, but never resample the color itself.

### Cited findings
- Playdead INSIDE TAA (2016, MIT license) keeps **two `ARGB32` (8-bit) history RenderTextures with bilinear filtering** and ping-pongs them: `indexWrite = (reprojectionIndex + 1) % 2`. `Clear()` sets the index to -1, and the next resolve "bootstraps" by blitting the current frame into history. It runs again whenever a history buffer is recreated. — [Playdead TemporalReprojection.cs](https://github.com/playdeadgames/temporal/blob/master/Assets/Scripts/TemporalReprojection.cs)
- Wronski 2014: "temporal AO surfaces are 8-bit", with AO plus depth packed into one RGBA8 texture. This made depth rejection "effectively free" and sped up the bilateral blur ("one sample per tap"). — [Wronski 2014](https://bartwronski.com/2014/04/27/temporal-supersampling-pt-2-ssao-demonstration/)
- SVGF (Schied et al., HPG 2017) resamples history "using a 2x2 tap bilinear filter. Each tap individually tests backprojected depths, normals and mesh IDs". Inconsistent taps are dropped and their weight "uniformly redistributed over consistent taps". If no tap passes, it tries 3x3, and otherwise discards history. It notes that backprojection blur "can over-blur sharp features under motion". — [SVGF preprint, KIT](https://cg.ivd.kit.edu/publications/2017/svgf/svgf_preprint.pdf)
- Karis 2014: reprojection is "diffusion" blur. Fixes he lists are storing history at higher resolution ("Really expensive") or reducing filter size and feedback when reprojecting outside the pixel. — [Karis 2014](https://de45xmedrsdbp.cloudfront.net/Resources/files/TemporalAA_small-59732822.pdf)
- `glDrawBuffers` and `gl_FragData[]` are "available only if the GL version is 2.0 or greater". The count is limited by `GL_MAX_DRAW_BUFFERS` (implementation-dependent). Writing `gl_FragColor` instead sends one value to all listed buffers. — [Khronos GL2.1 refpage](https://registry.khronos.org/OpenGL-Refpages/gl2.1/xhtml/glDrawBuffers.xml)
- libGDX `FrameBuffer.end()` "always binding the back buffer", so default FBOs can't be nested; override `end()` if the history pass runs inside another FBO. — [libGDX wiki: Frame buffer objects](https://libgdx.com/wiki/graphics/opengl-utils/frame-buffer-objects)
- Float render targets are not guaranteed on GL2/ES2-class hardware. Reports exist of `GL_FRAMEBUFFER_INCOMPLETE_ATTACHMENT` with RGBA16F that went away with RGBA8 (Mali, ES). On desktop the formats come from ARB_texture_float (`RGBA16F_ARB` etc.). — [Arm community thread](https://community.arm.com/support-forums/f/graphics-gaming-and-vr-forum/6060/mali-t760-incomplete_attachment-when-attach-a-texture-with-floating-point-format-to-framebuffer/27350); [ARB_texture_float spec](https://skia.googlesource.com/external/github.com/KhronosGroup/OpenGL-Registry/+/2b7016ada75b7fdbe76c0a9c1b934b403944c607/extensions/ARB/ARB_texture_float.txt)

### Inferences
- **Recommended layout (RGBA8, no extensions):** R = AO, G = torch-shadow visibility (or a combined "light visibility"), B and A = 16-bit linear depth split hi/lo (Wronski's trick), used for the disocclusion test next frame. Reflections are colored, so they need their own RGB history. Store a separate RGBA8 reflection history, or give it a reflection-luma-only weight. Floor reflections may be better served by fewer, stabler samples than by accumulation (see section 3).
- **Pipeline without MRT (most portable):** pass A reads depth, color and historyPrev, then writes historyNext (the accumulated factors). Pass B (the existing filter) reads color and historyNext and writes to the screen. Pass B samples color with NEAREST at 1:1, so the pixel art is never resampled; only the low-frequency lighting factors went through bilinear reprojection. With MRT, pass A and pass B can be fused (`gl_FragData[0]` = screen color, `gl_FragData[1]` = history). That needs a single FBO with two color attachments. The default framebuffer can't be one of them, so the final color must go to an FBO and then be blitted, and libGDX's `GL20` interface lacks `glDrawBuffers` (call `org.lwjgl.opengl.GL20.glDrawBuffers`).
- **8-bit quantization:** with blend alpha around 0.1, an 8-bit EMA stalls once the per-frame delta is under half an LSB (about 0.002/0.1, so a residual error near 0.02 = 5/255). That shows up as faint stuck banding or "never quite converging" in dark AO. Mitigations: store sqrt(AO) (more codes in the darks); add +/-0.5 LSB of IGN/blue-noise dither before writing; or keep alpha at 0.1 or above. RGBA16F removes the issue where the GPU supports it. That needs ARB_texture_float (an extension in GL2, core in GL3.0); ARB_color_buffer_float only matters for unclamped values, which AO and shadow factors in [0,1] don't need.
- **Bilinear vs nearest history:** bilinear for the lighting factors. They are smooth and low-frequency, and nearest-reprojection on a moving camera produces visible "crawling" quantization at sub-pixel offsets. Do the depth test per tap (SVGF style), or at least against the nearest tap, so bilinear doesn't blend history across a depth edge. The packed depth channels must not be bilinearly filtered as a hi/lo pair; fetch them with a nearest sample (texel-center snapped UV) of the same texture.
- **Resolution:** history must match the render resolution 1:1. Delver/the mod may render at a scaled resolution; tie the history FBO's size to `DepthCanvas`'s size.

### Gaps
- No primary source measured how far 8-bit AO history visibly stalls. The 5/255 figure above is my own arithmetic.
- The libGDX version that Delver ships was not checked for `GLFrameBuffer.FrameBufferBuilder` / `addFloatAttachment`. Only a libGDX-derived fork (Mindustry Arc) was seen with a `FloatFrameBufferBuilder`. Raw GL calls (as DepthCanvas does) avoid the question.

## 3. Rejection and ghosting mitigation: disocclusion tests, neighborhood clamping/variance clipping, blend factors, responsiveness to flickering torches

### Takeaway
For scalar lighting terms, combine three tools:
1. a geometric disocclusion test (relative linear depth, plus off-screen `prevUV`);
2. a neighborhood clamp of the reprojected history to the current frame's local AO/shadow range, using Salvi's variance box (mu +/- gamma*sigma, gamma about 1) computed from the current noisy samples (needs a wider window because the input is noise);
3. an EMA with alpha about 0.1-0.2, raised toward 1 on rejection or large change.

Torch flicker must never be accumulated: accumulate **visibility** (shadow 0..1, AO), not lit radiance, and apply the per-frame torch intensity after accumulation.

### Cited findings
- **EMA:** Salvi: "Typically we blend 10% of the current frame ... with 90% of the past frame". For small alpha the EMA behaves like an arithmetic average, and it "acts as a smoothening filter and tends to damp down rapid changes". — [Salvi 2016 (GDC, Mar 2016)](https://developer.download.nvidia.com/gameworks/events/GDC2016/msalvi_temporal_supersampling.pdf). Karis 2014 describes the same EMA, "Nearly infinite number of samples with fixed storage". — [Karis 2014](https://de45xmedrsdbp.cloudfront.net/Resources/files/TemporalAA_small-59732822.pdf)
- SVGF uses alpha = 0.2 ("We found alpha = 0.2 worked best"). It estimates variance from temporally accumulated first and second luminance moments, and falls back to a 7x7 spatial bilateral estimate when history is under 4 frames after a disocclusion. Temporal methods "converge over 10-20 frames". — [SVGF preprint](https://cg.ivd.kit.edu/publications/2017/svgf/svgf_preprint.pdf)
- Wronski's temporal SSAO: history weight 0.9 on acceptance, 0 on rejection, smooth (not binary) acceptance. — [Wronski 2014](https://bartwronski.com/2014/04/27/temporal-supersampling-pt-2-ssao-demonstration/)
- Playdead INSIDE: default `feedbackMin = 0.88`, `feedbackMax = 0.97` (history weight). Feedback is interpolated by a squared, inverted, normalized luminance difference between current and history: `k_feedback = lerp(_FeedbackMin, _FeedbackMax, unbiased_weight_sqr)`. — [TemporalReprojection.cs](https://github.com/playdeadgames/temporal/blob/master/Assets/Scripts/TemporalReprojection.cs); [TemporalReprojection.shader](https://github.com/playdeadgames/temporal/blob/master/Assets/Shaders/TemporalReprojection.shader)
- **Neighborhood clamping (Karis 2014, credited to Lottes 2011 and Malan 2012):** "Restrict history to the range of current frame's local neighborhood ... Clamp with min/max of 3x3 neighborhood". "Clip instead of clamp", toward the neighborhood average, so colors don't collect in box corners. Average the 3x3 and the 5-tap-cross min/max to avoid box-shaped artifacts. — [Karis 2014](https://de45xmedrsdbp.cloudfront.net/Resources/files/TemporalAA_small-59732822.pdf). INSIDE implements the rounded 3x3 + cross (`MINMAX_3X3_ROUNDED`) and a fast clip "only clips towards aabb center". — [Playdead shader](https://github.com/playdeadgames/temporal/blob/master/Assets/Shaders/TemporalReprojection.shader)
- **Variance clipping (Salvi 2016):** compute the first two raw moments of the neighborhood, then mu and sigma, and build the box mu +/- gamma*sigma. "Larger gammas produced more temporally stable results at the cost of increased ghosting"; "We typically use gamma = 1". The box can also be clamped against the min/max AABB. — [Salvi 2016](https://developer.download.nvidia.com/gameworks/events/GDC2016/msalvi_temporal_supersampling.pdf)
- **Salvi on noisy (stochastic) input, the case for AO/shadow jitter:** a 3x3 window was "quite unsatisfactory" because each frame holds too little information. A 7x7 window reconstructs the distribution better but "increases the amount of ghosting". VC "can apply over large windows in an efficient manner by pre-filtering the first two color moments with a blur pass". He also notes that when thin features drop out of the current frame, the variance collapses, history gets clipped, and repeated events cause flicker. — [Salvi 2016](https://developer.download.nvidia.com/gameworks/events/GDC2016/msalvi_temporal_supersampling.pdf)
- Karis's flicker fix: "Reduce blend factor when history is near clamping", without extra storage. He calls flicker "Not completely solved". — [Karis 2014](https://de45xmedrsdbp.cloudfront.net/Resources/files/TemporalAA_small-59732822.pdf)
- **Responsiveness for special content:** UE4's "Responsive AA" sets stencil on flagged translucency, and TAA "uses minimal feedback" there. "Unfortunately need >0 feedback to prevent visible jittering." — [Karis 2014](https://de45xmedrsdbp.cloudfront.net/Resources/files/TemporalAA_small-59732822.pdf)
- **Trailing from depth-only rejection:** a disappearing occluder "isn't known to the occluded pixel", so its AO lingers (Wronski). SOMA fixes this by also using the AO value difference. Frostbite 2 / BF3 instead disabled the temporal filter on "stable" pixels. — [Wronski 2014](https://bartwronski.com/2014/04/27/temporal-supersampling-pt-2-ssao-demonstration/); [Frictional/Game Developer](https://gamedeveloper.com/programming/generating-smooth-and-cheap-ssao-using-temporal-blur); [BF3 SSAO slides (Bavoil & Andersson)](https://fr.slideshare.net/agebreak/battle-field3-ssao)

### Inferences
- **Suggested per-pixel logic for the AO/shadow factor `f`** (all GLSL 1.20 ALU):
  ```glsl
  vec4 h = texture2D(u_hist, prevUV);                    // bilinear: h.r = AO, h.g = shadow
  float hLin = unpack16(texture2D(u_hist, snap(prevUV)).ba);
  bool valid = all(greaterThanEqual(prevUV, vec2(0.0))) && all(lessThanEqual(prevUV, vec2(1.0)))
            && abs(hLin - linPrev)/max(hLin, linPrev) < u_depthTol && u_historyValid > 0.5;
  // neighborhood stats on THIS frame's raw f: 5-tap cross or 3x3 (or pre-blurred moments, Salvi)
  float mu = m1, sigma = sqrt(max(m2 - m1*m1, 0.0));
  float hc = clamp(h.r, mu - u_gamma*sigma, mu + u_gamma*sigma);
  float a  = valid ? u_alpha : 1.0;                      // 0.1-0.2 accepted, 1.0 = reset
  a = max(a, u_alpha + k*abs(h.r - hc));                 // speed up when clamped (anti-ghost)
  float outF = mix(hc, fNow, a);
  ```
  The neighborhood stats can come from the AO taps already computed if the AO kernel produces several sub-estimates, or from a cheap 4-5 tap cross of the raw AO output. That needs the raw AO in a texture first, which is another reason for the two-pass layout.
- **Torch flicker:** Delver's torches flicker in intensity. If the history stores visibility toward the torch (shadow factor) and the torch's current-frame brightness and color multiply in afterward, flicker stays instant and accumulation causes zero lag. Only geometric changes (a torch moving, a door opening, a monster walking between torch and wall) cause lag, and the clamp handles those. Do **not** accumulate final lit color.
- **Per-light shadow history:** if several torches are each traced per pixel, one history channel per light isn't feasible. Accumulate a combined term (for example a visibility-weighted light sum normalized by the unshadowed sum), or accumulate only the nearest/strongest torch's visibility. A flickering-brightness light then changes the weighting of the combined term, so a normalized ratio is preferable to raw radiance.
- **Reflections:** the floor reflection's history should be reprojected using the *reflected* point's motion (Frostbite SSSR, 2015, used a temporal filter in its SSR pipeline). Surface-depth reprojection makes reflections "swim" when the camera translates. Simplest viable option: accumulate reflections with a weaker history weight (alpha about 0.3-0.5) plus a strict color clamp. Or skip temporal on reflections and stabilize them with a fixed, non-jittered sample pattern instead. — Frostbite talk listed below; the details of its reflection reprojection were not retrieved (see Gaps).

### Gaps
- Stachowiak's SIGGRAPH 2015 "Stochastic Screen-Space Reflections" covers temporal reprojection of reflections (hit-point-based parallax), but the slide text wasn't retrieved, so only its existence and its pipeline stage list ("temporal filter") are confirmed. — [EA Frostbite page](https://ea.com/frostbite/news/stochastic-screen-space-reflections)
- No source was found that tunes variance-clip gamma specifically for scalar AO. Salvi's gamma = 1 is for color.

## 4. Examples of temporal accumulation for AO/shadows specifically, and spatio-temporal noise (IGN, blue noise)

### Takeaway
Temporal SSAO has been standard since about 2012-2014: BF3/Frostbite 2, AC4 (Wronski), SOMA, Stingray, and UE4, where Karis says temporal filtering of SSAO/SSR predated his TAA. All use a per-pixel rotated kernel that changes every frame plus reprojected EMA history. For noise, use Jimenez's Interleaved Gradient Noise with a per-frame offset, or spatiotemporal blue noise textures (NVIDIA 2021/22). Both are designed so that per-frame noise averages out quickly under EMA/TAA.

### Cited findings
- Karis 2014: "Temporal filtering ... I've had great success with this in the past: SSAO, SSR ... Replaced spatial filter: Higher quality, Cheaper". TAA as a "Noise filter ... Used for SSR and SSAO ... Almost perfect mirror reflections with only 16 ray march steps". He also lists "Soft shadows" and "Reduced steps for ray casting" as applications. — [Karis 2014](https://de45xmedrsdbp.cloudfront.net/Resources/files/TemporalAA_small-59732822.pdf)
- Wronski 2014 (AC4): the SSAO pattern rotation alternates every frame and repeats every 3 frames, with a unique per-pixel pattern. That gives roughly 3x effective samples when static, and "hundreds of times higher" under motion. Baseline AO plus 2 bilateral blur passes cost about 1.6 ms on consoles at full resolution, and the temporal part was "negligible". — [Wronski 2014](https://bartwronski.com/2014/04/27/temporal-supersampling-pt-2-ssao-demonstration/)
- SOMA 2014: 16 AO samples, 1.5 m radius, half-resolution, 5x5 bilateral before and after the temporal filter. Total 1.1 ms at 1920x1080 on an AMD HD 5870, "more than twice as fast as a normal SSAO", whereas a non-temporal blur needs more than 17x17 full-res samples for comparable smoothness. — [Frictional/Game Developer](https://gamedeveloper.com/programming/generating-smooth-and-cheap-ssao-using-temporal-blur)
- Stingray 2015: 8 AO samples at base-3 Halton angles {1/3, 2/3, 1/9, 4/9, 7/9, 2/9, 5/9, 8/9} x 2pi, target about 1-1.5 ms on Xbox One, and a 4x4 Bayer dithered radius offset against banding. — [Bitsquid](https://bitsquid.blogspot.com/2015/09/temporal-reprojection-and-sao.html)
- BF3 (Bavoil & Andersson) temporal SSAO classifies pixels as stable or unstable, and disables the temporal filter on stable ones to avoid trailing. — [slides mirror](https://fr.slideshare.net/agebreak/battle-field3-ssao) (secondary mirror; the original NVIDIA/DICE PDF wasn't fetched)
- **IGN (Jimenez, CoD: Advanced Warfare, SIGGRAPH 2014 Advances course; slides posted 28 Aug 2014):** used for an 8-tap shadow filter with a spiral pattern. It gives temporal stability similar to dithering while producing many penumbra steps. — [iryoku.com](https://www.iryoku.com/next-generation-post-processing-in-call-of-duty-advanced-warfare/). The formula is `fract(52.9829189 * fract(dot(pixel, vec2(0.06711056, 0.00583715))))`. — [demofox 2017](https://blog.demofox.org/2017/10/31/animating-noise-for-integration-over-time/); [demofox 2022](https://blog.demofox.org/2022/01/01/interleaved-gradient-noise-a-different-kind-of-low-discrepancy-sequence/)
- Animating noise for temporal integration (Wolfe/demofox, Oct 2017): adding a per-frame pixel offset animates IGN. In those tests, white noise converged worst, blue noise best, and IGN was in between. — [demofox 2017](https://blog.demofox.org/2017/10/31/animating-noise-for-integration-over-time/)
- **Spatiotemporal blue noise (Wolfe, Morrical, Akenine-Moller, Ramamoorthi; arXiv 17 Dec 2021; NVIDIA 2022):** a different independent blue-noise mask per frame is temporally *white*, which "results in slower integration convergence over time and unstable results when filtered temporally". STBN masks are blue in both space and time and "more stable under TAA". Textures and code are in NVIDIAGameWorks/SpatiotemporalBlueNoiseSDK. — [arXiv 2112.09629](https://arxiv.org/abs/2112.09629); [NVIDIA blog part 1](https://developer.nvidia.com/blog/rendering-in-real-time-with-spatiotemporal-blue-noise-textures-part-1)
- **SVGF (Schied et al., HPG, 28 Jul 2017):** EMA alpha 0.2 with geometric consistency tests (depth, normals, mesh ID); temporally accumulated moments give a variance estimate that drives an edge-aware a-trous wavelet filter. 4.4 ms at 720p and 10.2 ms at 1080p (on 2017 hardware), and "about 10x more temporally stable" than prior filters. — [NVIDIA Research page](https://research.nvidia.com/publication/2017-07_spatiotemporal-variance-guided-filtering-real-time-reconstruction-path-traced); [preprint](https://cg.ivd.kit.edu/publications/2017/svgf/svgf_preprint.pdf)
- Survey: Yang, Liu & Salvi, "A Survey of Temporal Antialiasing Techniques", CGF 39(2) 607-621, 2020 (CC-BY). It splits TAA into sample accumulation and history validation. — [Eurographics DL](https://diglib.eg.org/handle/10.1111/cgf14018); [NVIDIA Research](https://research.nvidia.com/labs/rtr/publication/yang2020survey)

### Inferences
- For HD Delver, the "SOMA/AC4 recipe" is the right weight class: per-pixel kernel rotation from IGN with `pixel + frameIndex*5.588238` (or an STBN 64x64x64 slice sampled with `GL_REPEAT` and NEAREST, where the slice index is `frame % 64`), reprojected EMA, and an optional small bilateral blur. SVGF's a-trous machinery is overkill, but its "per-tap bilinear consistency" and "spatial fallback for the first frames after disocclusion" are worth copying cheaply. For example, apply a 5-tap bilateral blur only where history is younger than N frames. That needs a frame-count in a channel; the 8-bit alpha could hold it if depth is moved elsewhere.
- Keep the per-frame noise **zero-mean and bounded within one EMA window**: IGN/STBN rather than `rand(uv + time)` white noise. White noise needs roughly 2-4x more history frames for the same stability (demofox's qualitative ordering; the factor is my estimate).
- In GL2 the STBN texture is just an RGBA8 2D atlas, for example 64 slices tiled as 512x512. No 3D textures are needed. GL 2 does have `texture3D`, but a 2D atlas avoids driver quirks.

### Gaps
- UE4's own SSAO temporal code path (e.g. `PostProcessAmbientOcclusion.usf`) was not inspected; only Karis's statement that SSAO was temporally filtered is cited.
- Activision's later denoisers (e.g. GTAO, Jimenez et al. 2016, which uses spatial plus temporal denoising) were not fetched in this pass.

## 5. Costs at 1080p/1440p, memory, and how far sample counts can drop

### Takeaway
Memory and bandwidth are trivial for RGBA8 history: about 8.3 MB per buffer at 1080p and 14.7 MB at 1440p, with 2 buffers for ping-pong. ALU per pixel is roughly 1 depth fetch, 1-2 bilinear history fetches, and 4-9 neighborhood taps. Production titles report the temporal step as "negligible" and use it to cut AO from about 16-32 to 8 (or fewer) samples per frame, or to run AO at half resolution, for net savings of 2x or more.

### Cited findings
- AC4: temporal supersampling cost was negligible against a 1.6 ms console AO budget, for about 3x effective samples. — [Wronski 2014](https://bartwronski.com/2014/04/27/temporal-supersampling-pt-2-ssao-demonstration/)
- SOMA: 1.1 ms total at 1080p on an HD 5870 for 16-sample half-res AO plus temporal plus 2x 5x5 bilateral, "more than twice as fast as a normal SSAO". — [Frictional/Game Developer](https://gamedeveloper.com/programming/generating-smooth-and-cheap-ssao-using-temporal-blur)
- Stingray targeted 8 samples (with 6 tested) under temporal reprojection. — [Bitsquid](https://bitsquid.blogspot.com/2015/09/temporal-reprojection-and-sao.html)
- Karis: "Almost perfect mirror reflections with only 16 ray march steps" once temporally filtered. — [Karis 2014](https://de45xmedrsdbp.cloudfront.net/Resources/files/TemporalAA_small-59732822.pdf)
- SVGF scales linearly, at about 200 MPixels/s (2017 GPU). This is an upper bound for a heavy denoiser, not for a simple EMA. — [SVGF preprint](https://cg.ivd.kit.edu/publications/2017/svgf/svgf_preprint.pdf)

### Inferences
- **Memory (my arithmetic):** 1920x1080 = 2.07 MPix; x 4 B = 8.3 MB per RGBA8 buffer, so 16.6 MB for the ping-pong pair. 2560x1440 = 3.69 MPix gives 14.7 MB per buffer and 29.5 MB per pair. A separate reflection history doubles that. RGBA16F doubles every figure. An optional raw-AO intermediate for neighborhood stats adds one more buffer.
- **Bandwidth:** about 1 read and 1 write of a 4 B/px buffer per frame, around 30 MB/frame at 1440p, or about 1.8 GB/s at 60 fps. That's small even for a GTX 600-class GPU (my estimate, not measured).
- **Sample reduction for HD Delver:** with alpha about 0.1 (an effective window of about 10-19 frames when static), the current 20-sample AO could plausibly drop to 6-8 rotated samples per frame. The torch-shadow march could use fewer steps with a per-pixel IGN start offset. Under fast motion, rejected pixels show the raw low-sample result, so it should still be acceptable alone (or get a small spatial blur fallback). That's the SVGF/"young history" idea.
- The ALU added per pixel (about 10 texture fetches and some math) is well below a 20-sample AO pass, so expect a net gain once samples are reduced.

### Gaps
- No measured numbers for this mod or Delver's GPU targets; all HD Delver cost figures above are estimates to verify with a GPU timer query (`GL_TIME_ELAPSED` needs ARB_timer_query or GL 3.3; otherwise use frame-time A/B).

## 6. Risks for a mod injected into an existing renderer, and how to reset history

### Takeaway
History is only valid while the same camera keeps looking at the same level at the same resolution, frame after frame. Keep a `historyValid` flag uniform and a "last frame index rendered" counter. Reset (treat as alpha = 1, or blit current into history like INSIDE's bootstrap) on: FBO recreate or resize, level load or teleport, menu/inventory/pause overlays that skip the 3D pass, any frame where the post filter didn't run, camera cuts (a large delta in position or rotation in one frame), FOV changes, and the first frame after enabling the effect.

### Cited findings
- INSIDE TAA's `Clear()` sets the history index to -1 and runs on `Awake()` and whenever `EnsureRenderTarget` recreates a history texture. The resolve then bootstraps by copying the current frame into history. — [Playdead TemporalReprojection.cs](https://github.com/playdeadgames/temporal/blob/master/Assets/Scripts/TemporalReprojection.cs)
- SVGF notes that worst-case frames occur "at application startup or at discontinuities in camera paths when disocclusions cover the entire frame", which cost about 50% more because of the spatial fallback. — [SVGF preprint](https://cg.ivd.kit.edu/publications/2017/svgf/svgf_preprint.pdf)
- libGDX FBO `end()` rebinds the back buffer; nesting FBOs breaks binding state. — [libGDX wiki](https://libgdx.com/wiki/graphics/opengl-utils/frame-buffer-objects)
- Karis: "Temporal AA is a firewall", so post effects should sit after it, otherwise stochastic inputs leak through. — [Karis 2014](https://de45xmedrsdbp.cloudfront.net/Resources/files/TemporalAA_small-59732822.pdf)

### Inferences
- **Reset triggers specific to Delver/HD Delver:**
  1. `DepthCanvas` recreated (window resize, fullscreen toggle, render-scale setting): dispose and recreate both history FBOs at the same size.
  2. Level change, stairs, death/respawn, save load: the game state changes discontinuously. Hook the same place the mod already detects level loads (the dev-tools `continue_game`/save paths suggest there are hooks).
  3. Menus or pause screens drawn over a frozen 3D frame: if the 3D scene isn't re-rendered, keep the history untouched (don't run the accumulate pass) rather than resetting. If the filter runs on a frame with the UI composited into color, history would absorb the UI, so only accumulate when the world pass rendered.
  4. Camera teleport or cut: compare the previous and current camera position and direction on the CPU, and reset above a threshold (for example more than 2 units or more than 30 degrees in one frame).
  5. Frame-time spikes: EMA is per frame, not per second. A 15 fps hitch doesn't break correctness, but alpha could be made frame-rate aware (`alpha = 1 - pow(1 - alpha60, dt*60)`) for consistent lag.
  6. Matrix bookkeeping: store `prevViewProj` *after* the frame finishes, from the exact matrix the game used to draw the world. If Delver changes projection between world and view-model/hand passes, use the world one. The first-person weapon/hand sprite should get history weight 0 (mask it), or it will ghost against the world history behind it.
- **GL state hygiene:** the accumulate pass must restore everything the game expects: bound FBO, viewport, active texture unit (DepthCanvas already restores unit 0), blend state, and depth test off during full-screen quads. Flip ping-pong indices only after a successful write.
- **Sub-pixel jitter is unnecessary:** don't jitter the projection (that's color TAA and would blur the pixel art). Only the AO/shadow *sample patterns* change per frame. With nothing jittered, reprojection of static geometry is clean.
- **Driver risk:** a float history or MRT can fail on old Intel/GL2 drivers. Default to RGBA8 with two passes, check `glCheckFramebufferStatus` like DepthCanvas does, and fall back to "temporal off" (current behavior) on failure.

### Gaps
- How Delver signals level loads, menus and camera teleports internally wasn't inspected in this pass (outside the research scope). The hook points need confirming in the decompiled game code (see the Delver reference location in memory).
