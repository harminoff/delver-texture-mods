# Screen-space ambient occlusion and low-sample denoising for a GLSL 1.20 post filter (HD Delver)

Context for the writer: HD Delver currently runs a full-res, per-pixel 20-sample screen-space spiral (SAO-like) that compares reconstructed view-space positions against a depth-derived normal, with a billboard-sprite skip. Target: GLSL ~1.20 fragment shaders, FBOs, readable depth, LWJGL2/libGDX. No compute, ideally no float render targets / MRT (flag where needed).

Source note: Primary sources fetched this session were the XeGTAO repo README and source headers, Atyuwen's normal-reconstruction post, Ben Golus's Unity gist, the NVIDIA HBAO+ product page, and NVIDIA's SAO/Alchemy publication pages. The GTAO paper PDF downloaded but its text could not be extracted (no PDF tools available), and the SAO PDF was too large to fetch (>10 MB). Claims from those two papers are limited to what abstracts and secondary pages state, or they are listed under Gaps.

## 1. SSAO variants (GTAO, XeGTAO, HBAO/HBAO+, Alchemy, SAO): mechanism, samples, cost, single-pass fragment feasibility

### Takeaway
Every one of these algorithms is pure screen-space math over a depth buffer, and the core estimator of each runs fine in a single GLSL 1.20 fragment pass. Compute shaders appear only as an implementation choice: XeGTAO's UAV outputs and groupshared depth prefilter, and HBAO+'s DX11/GL3.2 library. For HD Delver, the best quality per cost is a GTAO-style horizon estimator at about 2–3 slices × 4–6 steps (8–18 samples), or the existing SAO spiral at a reduced count, followed by a small depth-aware blur. Raising the sample count further buys little.

### Cited Findings
**GTAO (Jimenez et al. 2016, Activision ATVI-TR-16-01)**
- GTAO produces AO matching ray-traced ground truth "in just 0.5 ms on a PS4 at 1080p". The same memo adds a near-field multi-bounce (GI) approximation and a specular occlusion term. — [Activision research page](https://research.activision.com/publications/archives/atvi-tr-16-01practical-realtime-strategies-for-accurate-indirect-occlusion); [paper PDF (iryoku)](https://www.iryoku.com/downloads/Practical-Realtime-Strategies-for-Accurate-Indirect-Occlusion.pdf)
- The original paper ran at half resolution, with 1 slice per pixel and 12 samples per slice, and relied on spatio-temporal sampling and denoising for quality. — [XeGTAO README](https://github.com/GameTechDev/XeGTAO)
- A revised memo, ATVI-TR-19-01, describes recovering the lost multiple-scattered diffuse light with "an efficient physically-based functional approximation". — search snippet of the [Activision research archive](https://research.activision.com/publications/archives/atvi-tr-16-01practical-realtime-strategies-for-accurate-indirect-occlusion)

**XeGTAO (Intel, open source, now archived and discontinued)**
- XeGTAO is a DirectX/HLSL implementation of GTAO with three compute passes: PrefilterDepths (viewspace depth plus a MIP chain), MainPass (GTAO, optionally computing screen-space normals), and Denoise. — [XeGTAO README](https://github.com/GameTechDev/XeGTAO)
- Presets:
  - High (the default) runs at full resolution with 3 slices × 6 samples per slice (3 per side), for 18 spp.
  - A lower preset uses 2 slices × 4 samples, for 8 spp.
  - Medium costs about 2/3 of High, and Low about 2/3 of Medium. — [XeGTAO README](https://github.com/GameTechDev/XeGTAO)
- Timings at High:
  - 0.56 ms at 1920×1080 on an RTX 2060
  - about 1.4 ms at 3840×2160 on an RTX 3070
  - 2.39 ms at 1080p on Intel i7-1195G7 integrated graphics
  - On a GTX 1050 at 1080p, Medium is 1.5 ms and High is 2.2 ms.
  - For comparison, ASSAO Medium takes about 0.72 ms on the RTX 2060 at 1080p. — [XeGTAO README](https://github.com/GameTechDev/XeGTAO)
- Defaults from XeGTAO.h:
  - Radius = 0.5 (world/view units, "size of the occlusion sphere")
  - RADIUS_MULTIPLIER = 1.457
  - FALLOFF_RANGE = 0.615
  - SAMPLE_DISTRIBUTION_POWER = 2.0
  - THIN_OCCLUDER_COMPENSATION = 0.0
  - FINAL_VALUE_POWER = 2.2
  - DEPTH_MIP_SAMPLING_OFFSET = 3.30
  - DenoisePasses = 1 (0 = off, 1 = sharp, 2 = medium, 3 = soft) — [XeGTAO.h](https://raw.githubusercontent.com/GameTechDev/XeGTAO/master/Source/Rendering/Shaders/XeGTAO.h)
- The README states the depth MIP offset default as 3.15, but the header has 3.30. The two disagree, so treat about 3.2–3.3 as the range. — [README](https://github.com/GameTechDev/XeGTAO) vs [XeGTAO.h](https://raw.githubusercontent.com/GameTechDev/XeGTAO/master/Source/Rendering/Shaders/XeGTAO.h)
- Sample spacing along a slice is pow(x, 2). The exponent was auto-tuned to about 2.1 and rounded to 2. — [XeGTAO README](https://github.com/GameTechDev/XeGTAO)
- XeGTAO drops the paper's conservative thickness heuristic. More slices with fewer steps gave similar results at equal sample count. "Thin occluder compensation" exists but is off by default for performance. — [XeGTAO README](https://github.com/GameTechDev/XeGTAO)
- The main pass uses no wave intrinsics. It writes to UAVs (`RWTexture2D`), and groupshared memory appears only in the 16×16 depth-prefilter kernel. — [XeGTAO.hlsli](https://raw.githubusercontent.com/GameTechDev/XeGTAO/master/Source/Rendering/Shaders/XeGTAO.hlsli)
- The depth MIP prefilter follows SAO (McGuire 2012). Distant samples read coarser MIPs at `mipLevel = max(0, log2(sampleOffsetLength) - DepthMIPSamplingOffset)`, and the downsample is a depth-difference-weighted average. — [XeGTAO README](https://github.com/GameTechDev/XeGTAO)

**HBAO / HBAO+ (NVIDIA)**
- HBAO+ is "based on HBAO" but uses a simpler approximation, similar to SAO, to avoid over-occlusion. — [HBAO+ product page](https://archive.docs.nvidia.com/gameworks/content/gameworkslibrary/visualfx/hbao/product.html)
- It always runs at full resolution from full-resolution depth to reduce flicker. It avoids a per-pixel randomization texture, which causes cache thrashing, and instead uses interleaved rendering: AO is generated "in multiple passes with a unique jitter value per pass". — [HBAO+ product page](https://archive.docs.nvidia.com/gameworks/content/gameworkslibrary/visualfx/hbao/product.html)
- Coarse AO takes 32 samples per pixel in a variable-radius disk, with at least 4 full-res pixels between the center and each sample. An optional "detail AO" adds 4 extra taps at the left, right, top and bottom neighbors. — [HBAO+ product page](https://archive.docs.nvidia.com/gameworks/content/gameworkslibrary/visualfx/hbao/product.html)
- The blur is an optional cross-bilateral filter with radius 2, 4 or 8, plus a sharpness parameter. A "sharpness profile" can raise edge preservation in a foreground depth range. — [HBAO+ product page](https://archive.docs.nvidia.com/gameworks/content/gameworkslibrary/visualfx/hbao/product.html)
- The library requires D3D feature level 11_0, with DX11 and GL3.2 entry points. No ms timings are published on that page. — [HBAO+ product page](https://archive.docs.nvidia.com/gameworks/content/gameworkslibrary/visualfx/hbao/product.html)

**Alchemy AO (McGuire, Osman, Bukowski, Hennessy, HPG 2011)**
- Alchemy AO estimates obscurance from sample points read from depth and normal buffers. The teaser uses 12 samples per pixel at 1280×720. It takes about 4.5 ms on Xbox 360 and 3 ms on a GeForce GTX 580 at 720p. — [NVIDIA publication page](https://research.nvidia.com/publication/2011-08_alchemy-screen-space-ambient-obscurance-algorithm); [paper PDF](https://research.nvidia.com/sites/default/files/pubs/2011-08_The-Alchemy-Screen-space/paper.pdf)

**SAO (McGuire, Mara, Luebke, HPG 2012)**
- SAO keeps the Alchemy estimator but restructures it around three ideas: pre-filtering depth into a MIP hierarchy for cache efficiency, reconstructing positions and normals from depth alone to save bandwidth, and low-level ALU tuning. It reports a "7x performance increase at 2560x1600" over Alchemy and a fixed cost independent of radius and scene. — [NVIDIA publication page](https://research.nvidia.com/publication/2012-06_scalable-ambient-obscurance)
- SAO needs only a standard depth buffer as input. — search snippet citing the [SAO paper](https://research.nvidia.com/sites/default/files/pubs/2012-06_Scalable-Ambient-Obscurance/McGuire12SAO.pdf)

### Inferences
- **What carries over to GLSL 1.20:**
  - Every main pass ports. Each is a loop of `texture2D` depth reads plus ALU, writing one 8-bit value (RGBA8 is fine).
  - In XeGTAO, the only compute-specific parts are the UAV writes (replace with a fragment output) and the groupshared prefilter (replace with N fragment passes, one per MIP level, rendering into successively smaller FBOs).
  - The HBAO+ interleaved/deinterleaved scheme also ports. Draw 16 quarter-res layers into a texture atlas, then reinterleave. It costs extra passes and FBO switches, though, and those overheads weigh more under LWJGL2/libGDX.
- **Depth MIP chain needs a non-8-bit depth target:**
  - SAO and XeGTAO prefilter linear (camera-space) depth into a MIP chain. GL 2.x cannot render into a depth texture's MIP levels portably, and an 8-bit RGBA target lacks the precision.
  - Packing linear depth into RGBA8, as 16- or 24-bit fixed point via `fract(z*vec3(1,255,65025))`, works on plain GL2. A float target such as `GL_R32F` or `GL_RGBA16F` needs `ARB_texture_float` or GL3.
  - The packed option rules out hardware filtering. That is fine, because SAO reads point-sampled MIPs.
  - **Flag:** a float target or `ARB_texture_float` is needed if packing is not used.
- **The MIP chain may be unnecessary:**
  - SAO's speedup comes from avoiding cache misses with large screen-space radii at high resolution.
  - Delver rooms are small and the AO radius in pixels is moderate. A 20-tap spiral is likely ALU/texture-latency bound rather than thrash bound at 1080p.
  - Profile before building one. The MIP chain matters most at 1440p and above, or with large radii.
- **What the horizon method changes:**
  - GTAO's horizon formulation integrates the cosine-weighted visible arc analytically per slice. It is therefore much less noisy per sample than point-sample obscurance (Alchemy/SAO).
  - That is why XeGTAO's 8–18 spp at full res plus one 5×5 denoise is production quality.
  - The current 20-sample SAO spiral is in the same cost class as XeGTAO High (18 taps). Switching to GTAO would mostly improve accuracy (less over-darkening, correct cosine weighting) rather than cost.
- **Estimated cost on a mid GPU:** XeGTAO High at 0.56 ms on an RTX 2060 at 1080p is compute and RGBA-packed. A fragment-shader port without a depth MIP chain might land at around 0.6–1.2 ms at 1080p and about 1.8× that at 1440p (pixel ratio 1.78). These are extrapolations, not measurements.

### Gaps
- Exact SAO timings (ms per resolution/GPU), sample count and blur tap count. The SAO PDF exceeded the fetch size limit.
- GTAO paper internals beyond the 0.5 ms PS4 figure: slice/step counts per frame, the 4×4 spatial filter, and the temporal rotation/offset counts. The PDF text could not be extracted. From memory, it uses 6 temporal rotations × 4 spatial offsets, but this is unverified.
- No first-party ms numbers for HBAO+ or for any of these methods implemented as GLSL 1.20 fragment shaders.

## 2. Half-resolution AO + bilateral / joint-bilateral upsampling; depth-aware separable blur; edge preservation for pixel art

### Takeaway
Production references use either a full-res computation with a small (about 5×5) depth-aware denoise, as XeGTAO and HBAO+ do, or a half-res computation with a bilateral upsample, as the GTAO paper does. For pixel-art Delver, the safer order is full res (or reduced samples), then a depth-weighted blur of about 2 passes × 4–5 taps. Half res suits a weak-GPU low preset only, because half-res AO plus upsampling blurs the one-texel-wide crevices that pixel-art geometry emphasizes.

### Cited Findings
- **XeGTAO's denoiser:**
  - It is a single 5×5 depth-aware spatial filter, whose edge weights are produced during the main pass.
  - Each edge (left, right, top, bottom) is computed as `saturate(1.25 - edgesLRTB / (centerZ * 0.011))`. The depth difference is relative to center depth and uses the minimum of the raw and slope-adjusted deltas.
  - Edges are packed at 2 bits each (`round(saturate(e)*2.9)`).
  - Other constants: `diagWeight = 0.85*0.5`, `leak_threshold = 2.5`, `leak_strength = 0.5`. Blur strength is `DenoiseBlurBeta` (divided by 5 on non-final passes). — [XeGTAO.hlsli](https://raw.githubusercontent.com/GameTechDev/XeGTAO/master/Source/Rendering/Shaders/XeGTAO.hlsli)
- XeGTAO leaves temporal accumulation to TAA when it is present, rather than using the paper's spatio-temporal scheme. — [XeGTAO README](https://github.com/GameTechDev/XeGTAO)
- The XeGTAO FAQ suggests half-by-half or checkerboard rendering with a bilateral upsample as the way to go faster. Half res is not its default. — [XeGTAO README](https://github.com/GameTechDev/XeGTAO)
- The original GTAO ran at half resolution. — [XeGTAO README](https://github.com/GameTechDev/XeGTAO)
- HBAO+ deliberately computes at full resolution "to reduce flicker" and uses a cross-bilateral blur with radius 2, 4 or 8 and a sharpness control. — [HBAO+ product page](https://archive.docs.nvidia.com/gameworks/content/gameworkslibrary/visualfx/hbao/product.html)

### Inferences
- **Recommended GLSL 1.20 blur:**
  - Use two separable passes (horizontal, then vertical) of about 4 taps each side, or a single 3×3/5×5 pass.
  - Weight each tap by `exp(-k * |z_i - z_c| / z_c)` with relative depth, XeGTAO-style, optionally multiplied by `max(0, dot(n_i, n_c))^p`.
  - The AO texture can be RGBA8: write AO to `.r`, plus packed linear depth in `.gba`, the same trick SAO uses, so the blur needs one fetch per tap.
- **Why a normal term helps in Delver:** tile edges are 90° creases where the depth difference is small across the crease. A depth-only weight leaks AO from the wall onto the floor plane. Normals from depth (section 3) make the crease a hard edge.
- **Joint-bilateral upsampling from half res:** for each full-res pixel, take the 4 nearest half-res AO texels. Weight each by bilinear weight × depth similarity, comparing the full-res depth with each half-res texel's stored depth. This needs the low-res depth stored alongside AO, for example in the same RGBA8 texture. Plain bilinear upsampling causes halos at silhouettes and on billboards.
- **Sprites:** make the blur and upsample reject billboard sprite pixels, or write a "sprite" flag into an AO-texture channel. Otherwise their AO gets smeared across them. This extends the current billboard-skip logic.
- **Pixel-art edge preservation:** keep the blur narrow (2–4 px at 1080p). A wider blur turns one-pixel-wide geometric gaps into soft grey bands, which clashes with crisp texel edges. A 4×4 noise tile pairs exactly with a 4×4 box blur that has depth weights (see section 5).

### Gaps
- No primary-source numbers on the cost split between half-res plus upsample and full res with a cheaper denoise in a GL2 fragment pipeline.
- No source evaluated AO blur specifically against pixel-art texturing.

## 3. Accurate normal reconstruction from depth (Turánszki, Atyuwen) and avoiding edge artifacts

### Takeaway
`cross(dFdx(P), dFdy(P))` is cheapest, but it produces wrong normals on every silhouette pixel and leaves 2×2-quad artifacts. Turánszki's "improved" method (5 taps) picks the neighbor with the smaller depth delta per axis. It fixes most silhouette cases but fails on convex edges and some configurations. Atyuwen's "accurate" method (9 taps, extrapolation test) removes essentially all depth-disparity and edge artifacts and fails only on triangles under about 3 px. For Delver's blocky geometry with many 90° convex corners, use the accurate method: 9 fetches is cheap next to an 18–20-tap AO loop, or it can be done once into a normal buffer.

### Cited Findings
- **Turánszki (Wicked Engine) improved method:** reconstruct world/view position from depth. For each axis, pick whichever neighbor has the smaller depth difference to the center, then cross the two chosen offsets. The goal was flat, unperturbed normals for SSAO, because normal-map detail caused unwanted darkening. — [Wicked Engine, 2019](https://wickedengine.net/2019/09/22/improved-normal-reconstruction-from-depth) (via search summary; the direct fetch returned 404 at the alternate URL)
- **Ben Golus's Unity gist compares four methods:**
  - 3-tap (center, right, up): accurate mid-triangle, but edges are offset diagonally, with artifacts on depth disparities.
  - 4-tap (left, right, up, down): softens sharp details, and disparity artifacts are worse than 3-tap.
  - "Improved" (5 taps): handles disparities better, but convex-edge artifacts are worse than 3- and 4-tap.
  - "Accurate" (9 taps): "no artifacts on depth disparities" and no edge artifacts. Artifacts occur only on triangles "<3 pixels across". — [bgolus gist](https://gist.github.com/bgolus/a07ed65602c009d5e2f753826e8078a0)
- **Atyuwen's accurate method:**
  - Per axis, sample 5 taps at offsets −2, −1, 0, +1, +2, for 9 depth fetches total.
  - For each side, linearly extrapolate the two samples on that side to the center (`d0 = x·z/(2z − x)`, linear in 1/depth).
  - Compare each side's error `|extrapolated − center|` and build the derivative from the side with the smaller error.
  - The normal is `normalize(cross(hDeriv, vDeriv))`. It assumes linearized depth (Golus's version takes non-linear depth).
  - The method can still fail on tiny triangles, which is rarely noticeable. — [Atyuwen post](https://atyuwen.github.io/posts/normal-reconstruction)
- Atyuwen shows that a 3-tap comparison (as in Turánszki's method) cannot distinguish all cases. Its "figure 2" configuration picks the wrong segment, which leaves artifacts in regions b and c of a decal test. Raw ddx/ddy has artifacts in regions a, b and c. — [Atyuwen post](https://atyuwen.github.io/posts/normal-reconstruction)
- XeGTAO optionally computes screen-space normals inside its MainPass. — [XeGTAO README](https://github.com/GameTechDev/XeGTAO)

### Inferences
- **GLSL 1.20 fit:**
  - All methods are plain `texture2D` reads plus arithmetic. `dFdx`/`dFdy` exist in GLSL 1.10/1.20.
  - The accurate method needs linear depth. Linearize the hardware depth with the near/far planes, or read from the packed linear-depth texture.
  - Use `texture2D` with explicit offsets (`uv + vec2(k*px, 0)`), not `texelFetch`, which is GL3.
- **Placement:**
  - Compute normals once into an RGBA8 buffer (octahedral or plain xyz*0.5+0.5) in a pre-pass that also writes packed linear depth. AO and blur then read 1–2 fetches instead of recomputing 9 taps per AO sample.
  - Alternatively, compute the normal for the center pixel only inside the AO pass. GTAO and SAO only need the center normal, so that adds just 9 fetches.
- **Delver specifics:** blocky walls create many convex 90° corners viewed edge-on. These are the exact case where the "improved" method is reported worst, so the accurate variant is the right choice. Billboard sprites are camera-facing quads, and depth-derived normals point at the camera, which is fine as long as sprites remain excluded.

### Gaps
- No primary-source ms cost for these reconstruction methods. Tap counts (3/4/5/9) are the only cost proxy found.

## 4. Bent normals and multi-bounce approximations (GTAO) in dark torch-lit dungeons

### Takeaway
GTAO's multi-bounce fit is a per-pixel cubic in AO with albedo-dependent coefficients. It costs a few ALU ops and keeps AO from over-darkening bright surfaces, which makes it worth adopting nearly for free. Bent normals add about 25% AO cost and a 3-channel output. They only pay off when ambient or indirect lighting is directional (probes, SH). Delver's ambient term is essentially flat, and its key light comes from point torches, so bent normals have low value here.

### Cited Findings
- XeGTAO added bent normals in v1.30 (based on Algorithm 2 of the GTAO paper). They are computed in the MainPass, denoised with AO, and stored as RGB in an R8G8B8A8 texture, with AO in alpha. They add about 25% to the cost. — [XeGTAO README](https://github.com/GameTechDev/XeGTAO)
- In XeGTAO's Bistro demo, AO attenuates light-probe diffuse and specular, using the paper's multi-bounce diffuse and GTSO specular occlusion. It also attenuates unshadowed direct lighting through a "micro-shadowing" approximation from Call of Duty: WWII (Chan 2018). The author calls this usage ad hoc and not ground-truth matched. — [XeGTAO README](https://github.com/GameTechDev/XeGTAO)
- XeGTAO's default `FINAL_VALUE_POWER` is 2.2, a power applied to the final AO. — [XeGTAO.h](https://raw.githubusercontent.com/GameTechDev/XeGTAO/master/Source/Rendering/Shaders/XeGTAO.h)
- GTAO extends AO with near-field GI to recover light lost to plain AO, and ATVI-TR-19-01 calls this a physically based functional approximation. — [Activision research](https://research.activision.com/publications/archives/atvi-tr-16-01practical-realtime-strategies-for-accurate-indirect-occlusion)

### Inferences
- **Multi-bounce cubic (recalled, not verified):**
  - The fit as usually quoted from the GTAO paper and Unreal/XeGTAO code is `a = 2.0404*ρ − 0.3324; b = −4.7951*ρ + 0.6417; c = 2.7552*ρ + 0.6903; AO' = max(AO, ((AO*a + b)*AO + c)*AO)`.
  - I could not verify these coefficients against the source this session, because the PDF text was unreadable. Confirm them before shipping.
  - ρ can be approximated from the albedo texel or luma at the pixel, or set as a constant (about 0.3–0.5).
- **How to apply AO in a dark torch-lit scene:** physically, AO should attenuate only ambient/indirect light. Multiplying the whole lit image by AO crushes already-dark dungeon areas toward black and also darkens torch-lit hot spots.
  - Without a separate ambient buffer (post-filter only), a common compromise is to scale AO by inverse luminance: `mix(1, AO, strength * (1 − smoothstep(lo, hi, luma)))`. Brightly torch-lit pixels then get less AO. This approximates direct-light dominance and the micro-shadowing idea.
  - Multi-bounce further lightens AO on bright albedo.
- **Bent normals:** these would need a second RGBA8 target or MRT (GL 2.0 has MRT via `gl_FragData[]` with `ARB_draw_buffers`, which is broadly supported). They would also need a lighting pass that consumes them, and a post filter does not have one. **Recommendation: skip.**
- **Micro-shadowing:** if Delver's torch lighting can be modulated per pixel (it is computed in the game's forward shaders), Chan-style micro-shadowing on direct light is the more meaningful extension. It needs the AO texture to be available before the lighting pass, which is outside a pure post filter.

### Gaps
- Verified multi-bounce coefficients, and GTSO specifics, from the primary paper.
- The Chan 2018 micro-shadowing formula, which was not fetched.

## 5. Noise patterns (IGN, blue noise, 4×4 rotation, R2/Hilbert) combined with blur; costs at 1080p/1440p

### Takeaway
At low sample counts, the per-pixel rotation pattern matters as much as the sample count. Without TAA, choose a pattern whose period matches the blur footprint: a 4×4 rotation tile with a 4×4 depth-aware box blur, or IGN (which is designed to be blurred or accumulated) with a 3×3–5×5 blur. XeGTAO's Hilbert-R2 pattern is best when temporal accumulation exists, and Delver has none. Avoid white noise. Static blue noise is the best single-frame option if a texture lookup is acceptable.

### Cited Findings
- **XeGTAO's noise:** screen coordinates map to a 6-level Hilbert curve index (a repeating 64×64 tile), which drives Martin Roberts' R2 quasi-random sequence. The temporal offset is `288*(frameIndex%64)`. Computing the Hilbert index in-shader costs about 7%, so a lookup texture is provided. 2D and 3D blue noise were tried and abandoned. — [XeGTAO README](https://github.com/GameTechDev/XeGTAO)
- **Interleaved gradient noise (Jimenez, CoD: Advanced Warfare, 2014):**
  - IGN is designed for TAA. It takes integer pixel coordinates and returns `fract(52.9829189 * fract(0.06711056*x + 0.00583715*y))`.
  - Its histogram is fairly uniform, and it costs about the same as white noise.
  - In demofox's comparison, white noise is worst, IGN is in the middle and blue noise is best for quality. — [demofox: IGN as a low-discrepancy sequence](https://blog.demofox.org/2022/01/01/interleaved-gradient-noise-a-different-kind-of-low-discrepancy-sequence/); [demofox: animating noise](https://blog.demofox.org/2017/10/31/animating-noise-for-integration-over-time/)
- HBAO+ avoids per-pixel random textures because they cause cache thrashing, and uses interleaved per-pass jitter instead. — [HBAO+ product page](https://archive.docs.nvidia.com/gameworks/content/gameworkslibrary/visualfx/hbao/product.html)
- **Measured costs (mid GPUs, compute, 1080p):**
  - XeGTAO High: 0.56 ms (RTX 2060), 2.2 ms (GTX 1050), 2.39 ms (Iris Xe iGPU)
  - Medium: 1.5 ms (GTX 1050)
  - 4K on RTX 3070: about 1.4 ms — [XeGTAO README](https://github.com/GameTechDev/XeGTAO)

### Inferences
- **IGN in GLSL 1.20:** IGN is 2 `fract`s and a dot product of `gl_FragCoord.xy`, so it ports trivially. Use it to rotate the spiral or slice angle (`angle = 2π*IGN`) and to jitter the step start (offset IGN by a constant for the second dimension).
- **Matching pattern period to the blur:**
  - With a 4×4 rotation tile (16 angles), a 4×4 box blur (or a 2-pass separable 4-tap) exactly integrates all 16 rotations. That makes 16 × (samples per pixel) effective directions, for example 16 × 8 = 128.
  - The SAO paper also uses a per-pixel hashed rotation of its spiral. Combined with the existing 20-tap spiral, the sample count could drop to about 8–12 with a 4×4 blur and look comparable.
- **Fragment-pass budget estimates (unmeasured):**
  - AO at about 8–12 taps, full res: about 0.5–1.0 ms at 1080p
  - 2 blur passes × 5 taps: about 0.15–0.3 ms
  - Total about 0.7–1.3 ms at 1080p and about 1.2–2.3 ms at 1440p on a GTX 1060/RX 580-class GPU
  - These ranges scale from XeGTAO's numbers by pixel count and tap count. They are extrapolations.
- **Temporal options:** there is no TAA, so animating noise over frames would shimmer. Keep the noise static per pixel. Temporal accumulation is possible with a reprojection pass (previous AO plus reprojected depth, needing the previous view matrix). That is feasible in GL2 but adds complexity and ghosting risk around sprites. Treat it as low priority.

### Gaps
- No primary-source ms costs for blur passes alone, or for IGN versus blue noise at fixed sample counts.
- No first-party numbers for 1440p on mid GPUs. Estimates above are scaled.

## 6. What fits low-res, blocky, voxel-ish scenes (Minecraft shader-pack practice)

### Takeaway
I found no primary documentation of how the major Minecraft packs implement AO internally. What is documented is that BSL ships "ambient occlusion" as a feature and Photon advertises GTAO specifically. For grid-aligned geometry, the analytic or geometric options (vanilla-style per-vertex AO, or a tiny-radius horizon AO) suit the look better than wide-radius SSAO.

### Cited Findings
- BSL's listed features include real-time shadows, volumetric light, ambient occlusion, bloom and built-in AA. — [BSL Shaders (CurseForge)](https://www.curseforge.com/minecraft/customization/bsl-shaders)
- Complementary began as an edit of BSL in 2018 and was later rewritten. Its "Reimagined" style keeps the Minecraft look, and its "Unbound" style aims for realism. — [Complementary Shaders (CurseForge)](https://www.curseforge.com/minecraft/customization/complementary-shaders)
- Photon (a gameplay-focused pack) lists "detailed ambient occlusion (GTAO)" and voxel-based colored lighting (which requires Iris). — [Photon on GitHub](https://github.com/rockett1/photon)

### Inferences
- **Why a small radius:** in tile/voxel worlds, the dominant AO cue is the inner corner where wall meets floor or ceiling. That is a geometric, grid-aligned term. Screen-space AO with a large radius produces view-dependent halos around pillars and sprites, which reads as "modern blur" against pixel art.
  - Recommendation: a small world-space radius, about 0.25–0.5 tiles (XeGTAO's default radius is 0.5 view units), with falloff, plus the multi-bounce lift.
- **Delver-specific opportunity:** Delver's levels are tile grids, so a non-screen-space corner AO is possible. It would be computed analytically in the world shader from a tile's neighbors, or baked per vertex like Minecraft's smooth lighting, and would be stable, noise-free and essentially free.
  - That requires changing the game's mesh or world shader, not the post filter.
  - The SSAO post pass would then be reserved for meshes, props and contact shadows. This is an inference, not a documented practice.
- **Precision:** pixel-art textures have no normal maps in Delver, so depth-derived normals equal geometric normals. That is the ideal input for horizon methods, with no normal-map over-darkening (Turánszki's motivation for flat normals).

### Gaps
- No source explains the internal AO implementation of BSL or Complementary (SSAO vs GTAO vs vanilla vertex AO), or their measured costs.

## Summary of recommendations (inferences, for the writer)

1. **Keep a single fragment AO pass**, but move from point-sample obscurance to a GTAO-style horizon estimator: 2 slices × 4 steps (8 taps) as Low, or 3 × 6 (18 taps) as High. Apply the pow(x, 2) step distribution, falloff, and `FINAL_VALUE_POWER` about 2.2. All of this is GLSL 1.20 safe.
2. **Normals:** use Atyuwen's 9-tap accurate reconstruction from linear depth for the center pixel only, or in a pre-pass into RGBA8.
3. **Noise:** use a static 4×4 rotation tile or IGN on `gl_FragCoord`. Skip temporal jitter (there is no TAA).
4. **Denoise:** use a 2-pass separable depth-plus-normal-weighted blur of about 4–5 taps, or a single 5×5 with XeGTAO-style relative-depth edges. Pack AO and linear depth into RGBA8 so each tap costs one fetch. Exclude sprites.
5. **Half res** only as a low preset, with a joint-bilateral upsample keyed on depth.
6. **Multi-bounce:** use the GTAO cubic (verify the coefficients) plus luminance-gated AO strength so torch-lit pixels are not crushed. Skip bent normals.
7. **Flags:**
   - A depth MIP chain needs a float render target (`ARB_texture_float`/GL3) or RGBA8 packing.
   - Bent normals or separate AO outputs need MRT (`ARB_draw_buffers`, widely available on GL2 hardware), or an extra pass.
   - XeGTAO's compute and UAV structure must be re-expressed as fragment passes.
   - `texelFetch` and integer ops are GL3. Use `texture2D` and float math.
