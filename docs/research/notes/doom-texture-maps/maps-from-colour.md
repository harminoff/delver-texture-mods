# Normal, height and smoothness maps from colour-only retro textures (LabPBR output)

Scope: deriving height, normal and smoothness/specular maps from a single albedo image, for 64–256 px pixel-art-era game textures like Doom's, and writing them as LabPBR `_n` / `_s` files. Target: a Java 8 desktop tool with no GPU and no ML runtime. Research date: 2026-12-01. Lines marked "Inference" are my reasoning or general graphics knowledge, not taken from a cited source.

## 1. Classic height-from-luminance + gradient pipelines (Sobel/Scharr/Prewitt, multi-scale, de-lighting) and their failure modes

### Takeaway
Every classic tool does the same thing: greyscale the image, treat it as height, take x/y derivatives with a small kernel (Sobel by default), scale by a strength factor, normalise, and optionally blur first. That is a few hundred lines of plain Java with no dependencies. The main limit is that baked-in shading becomes false geometry. Sobel on raw albedo gives inverted grooves and detail that clusters at edges, so pre-processing (high-pass, blur, colour-region masks) matters more than which kernel is used.

### Cited Findings
- NormalMap-Online (cpetry, JS/WebGL) defaults to a Sobel filter, with a second filter selectable. One `dz` uniform controls strength and level: `dz = 1/strength * (1 + 2^level)`, defaults strength 2.5 and level 7. Two Gaussian passes give blur/sharpen. There are separate invert toggles for R, G and height, plus a "height offset" option. The shader itself (kernels, wrap handling) was not visible in the file I fetched. — [NormalMap-Online normalMap.js](https://github.com/cpetry/NormalMap-Online/blob/gh-pages/javascripts/normalMap.js)
- Sobel 3×3 kernels are Gx = [-1 0 1; -2 0 2; -1 0 1] and Gy = its transpose. Sobel–Feldman has about 1° of rotational-symmetry error. Scharr [3 10 3] has about 0.2° and was optimised to minimise angular error in the Fourier domain. An 8-bit-optimised Scharr variant is [47 162 47]. — [Wikipedia: Sobel operator](https://en.wikipedia.org/wiki/Sobel_operator)
- AwesomeBump 5.1 (2019, Qt; "the image processing is done in 99% on GPU"; needs OpenGL 4.0 or a 3.3 fallback) supports height→normal, normal→height, "bump extraction from an arbitrary image", AO and specularity calculation, and roughness/metallic "using several surface-analysis types". It makes textures seamless with simple linear, random or mirror filters. The licence is inconsistent: the sidebar says GPL-3.0 but LICENSE.LESSER says LGPL-3. — [AwesomeBump README](https://github.com/kmkolasinski/AwesomeBump)
- Materialize (Bounding Box Software) is GPL-3.0 and is a Unity project, judging by the repository layout. The README says only that it converts images to game materials and gives no algorithm detail. — [Materialize repo](https://github.com/BoundingBoxSoftware/Materialize)
- Moreira, Coutinho & Chaimowicz (SBGames 2022) tested Sobel on a greyscaled colour sprite. Baked shading produced incorrect geometry, including inverted "grooves" on the knight's inner arm. It gave little control over fine detail and responded mostly near edges. They suggest it may suit texture-like sprites (grass, water, wood), where noise reads as intentional. — [arXiv 2212.09692 (HTML)](https://arxiv.org/html/2212.09692v1)
- The same paper found that Sobel on a clean height map with no baked shading works well for pixel art. — [arXiv 2212.09692](https://arxiv.org/html/2212.09692v1)
- Adobe Substance Sampler's height-to-normal filter has a "Height Depth" setting for the real-world distance the height range covers. A small distance gives gentle normals for large value changes, and a large distance gives steep ones. Sampler also lists an AI "Delight" tool, but I found no details of how it works. — [Adobe Sampler: Height to Normal](https://helpx.adobe.com/substance-3d-sampler/filters/tools/height-to-normal.html)
- Common practice: put low-to-mid frequency shape in height/displacement and micro-detail in the normal map only, and keep abrupt height changes beveled to avoid stretching. — [Adobe community thread](https://community.adobe.com/t5/substance-3d-designer-discussions/height-v-normal-map-in-displacement-workflow/m-p/12634448)
- A normal map can be integrated back to height with a Poisson solve, but the result often does not match the original slopes. — [Liam Tyler: normal to height](https://liamtyler.github.io/posts/normal-to-height)

### Inferences
- A recommended CPU pipeline per texture:
  1. Luminance, ideally Rec.709 on linearised sRGB.
  2. Optional high-pass that subtracts a large Gaussian or box blur (radius about 1/4 of the tile), which removes painted gradients and baked "lit from above" ramps. This is the "remove low frequencies" step that AwesomeBump and Materialize-style tools expose.
  3. A multi-scale height built as a weighted sum of the image blurred at radius 0, 1, 2 and 4 px, like Materialize's frequency sliders.
  4. Scharr gradient with wrap-around sampling.
  5. Normal = normalize(-dx·s, -dy·s, 1).
- Every step is O(N) per pixel on 64–256 px images, so it is effectively instant in Java 8.
- On 1-pixel-scale albedo, use Scharr or the central difference [-1 0 1] rather than 5×5 kernels. Larger kernels smear single-pixel features into mush.
- The "dark = deep" assumption is right for mortar gaps, rivets in shadow and cracks. It is wrong for dark paint, blood, dark metal and black screens. The fix is to mask flat regions by colour class (see sections 2 and 4) or clamp their height contribution.
- Painted-in highlights (Doom's bevel strokes along panel edges) give paired light/dark lines. Sobel turns these into a ridge next to a groove, which is often acceptable because it matches the artist's intent. If both stripes are kept, cap the contribution of extreme luminance with a soft clamp or tanh.
- Noise amplification: apply a 0.5–1 px Gaussian before the gradient, or a median filter, which keeps edges better on pixel art.
- Upscale before gradients. Generating normals at 2–4× the source resolution with nearest-neighbour or edge-aware scaling, then filtering, makes steps crisper. This is an inference, untested here.

### Gaps
- I could not fetch the source-level algorithms of Materialize (height from diffuse with frequency weights, smoothness from sampled colours), CrazyBump (closed source), NVIDIA Texture Tools' normal-map filters, or the GIMP normalmap plugin (the Google Code archive page was empty). Their kernel options (4-sample, Sobel/Prewitt 3×3 and 5×5, 3×3–9×9 du/dv) come from memory and are not cited.
- I found no published single-image de-lighting algorithm suitable for a CPU-only tool. Adobe's Delight is AI and undocumented.

## 2. Pixel-art-specific approaches (Laigter, SpriteIlluminator, Sprite DLight, region bevels, crisp edges)

### Takeaway
Pixel-art tools combine two height sources. "Emboss/enhance" works from per-pixel brightness differences. "Bevel/bump" works from a distance transform of a mask (the alpha edge, or internal colour-region edges), shaped by a width and a soft or linear profile. For opaque Doom wall textures there is no alpha, so the useful variant is a bevel from colour-region masks (segmenting by palette or colour similarity), combined with a small luminance term.

### Cited Findings
- Laigter (GPL-3.0, 2019+) generates normal, specular, occlusion and parallax maps from a diffuse sprite, and has a CLI mode: `--no-gui`, `-d` diffuse, `-n/-c/-o/-p` map types, `-r` preset. — [Laigter GitHub](https://github.com/azagaya/laigter)
- Laigter has two stages:
  - **Enhance** uses height differences between neighbouring pixels. Height sets the strength, and Soft blurs afterwards.
  - **Bump** uses a distance transform of the alpha mask as a heightmap. Distance sets how far inward the slope reaches before it flattens. The Soft profile approximates a spherical bump, and Abrupt rises linearly.
  - Invert X/Y flips the axes (Godot needs Y inverted). — [Laigter docs: normal map generation](https://laigter.readthedocs.io/en/latest/HowTo/normal-map-generation.html)
- For pixel art, Laigter users advise very low distance, height and soft values. The developer added a pixel-art preview checkbox because OpenGL linear filtering softened the preview. The Pixelated/Toon options affect the preview only and are not exported. — [Laigter docs](https://laigter.readthedocs.io/en/latest/HowTo/normal-map-generation.html), [Laigter devlog](https://azagaya.itch.io/laigter/devlog/82940/pixel-art-and-more-bugs-found-but-fixed-now)
- SpriteIlluminator (CodeAndWeb) has three effects:
  - **Bevel** works from transparency or a selection, with width, height (relative to width), smoothness, direction (raised or recessed), and a Tile mode in which border pixels continue across the edge for tileable sprites.
  - **Emboss** works from brightness, with height, smoothness and direction.
  - **Generate** is a local AI model (GPU on Windows, CPU on Linux and Apple Silicon).
  - The page gives no pixel-art-specific guidance. — [SpriteIlluminator effects](https://www.codeandweb.com/spriteilluminator/documentation/effects)
- Moreira et al. (2022) built their own bevel: distance transforms of the silhouette mask plus an internal-edge mask, combined, Gaussian-smoothed, then Sobel.
  - It handles internal contours better than plain Sobel and avoids inverted volumes.
  - It loses small details and merges small shapes when inner edges are missing.
  - It confused similarly coloured adjacent parts, invented parts that do not exist, and cannot represent recessed volumes.
  - The authors recommend it for non-planar objects.
  - Sprite Lamp's four-direction-lit merge (Ryan Clark's method) gave smooth, correct normals, but it needs hand-drawn lighting.
  - No automated method matched hand painting. — [arXiv 2212.09692](https://arxiv.org/html/2212.09692v1)
- Sprite DLight (2014, Kickstarter era) advertised "instant normal maps" from existing sprites in one click. Its algorithm is undocumented. — [gamedev.net thread](https://gamedev.net/forums/topic/663046-sprite-dlight-instant-normal-maps-for-2d-graphics/5194560/)
- PixelNormalGen (itch.io) is built for pixel art and offers outer and inner edge lighting. — [PixelNormalGen](https://nullabydev.itch.io/pixelnormalgen)
- The frugbug Substance nodes for LabPBR include a "rounded/cylindrical normal generator", meaning shape-primitive normals rather than luminance normals, plus F0 and metal presets. — [labpbr-substance-tools](https://www.github.com/frugbug/labpbr-substance-tools)

### Inferences
- A region-bevel recipe for opaque Doom-style textures:
  1. Segment into regions by colour distance, using flood fill with a ΔE or RGB threshold, or palette-index clustering. Doom textures use a 256-colour palette, so quantising to the palette's colour ramps (for example "brown ramp" vs "grey ramp") is a natural region key.
  2. Compute an exact Euclidean or chamfer distance transform to region borders, with wrap-around.
  3. Map distance d through a profile: linear `min(d/w,1)` for crisp 1–2 px bevels, or `sqrt(1-(1-d/w)^2)` for rounded ones.
  4. Assign each region a base height from its mean luminance or class (mortar low, bricks high, panel seams low).
  5. Add a small luminance detail term.
  6. Take gradients.
- To keep crisp pixel edges, compute normals at native resolution with a 2-tap or 3-tap difference and no pre-blur. Store them at native or integer-upscaled resolution and let the game sample with nearest filtering. Never generate at native size and then bilinearly upscale.
- 1-px features (rivets, LED dots): treat single-pixel outliers that differ strongly from their neighbours as small bumps of fixed height. Do not run them through the blur stack.

### Gaps
- I found no published "palette-region bevel" algorithm specifically for opaque tiled textures. The recipe above is a synthesis.
- SpriteIlluminator's and Sprite DLight's internal maths is undocumented.

## 3. ML approaches (DeepBump, CHORD, Material Palette, StableMaterials, etc.): quality, licences, runtimes

### Takeaway
All credible single-image SVBRDF and normal estimators are neural networks. They need ONNX Runtime or PyTorch, and most need a GPU. They were trained on high-resolution photographic materials and are known to do poorly on pixel art. None fits a Java 8 tool without bundling a native runtime. The practical role is offline pre-baking by the developer: run DeepBump once and ship the resulting PNGs, not the model.

### Cited Findings
- **DeepBump** (Hugo Tini) is GPL-3.0. Training code is not released.
  - Models: `deepbump256.onnx` (colour → normals) and `upscale256.onnx`. It also does normals → height and normals → curvature.
  - It is a Blender add-on plus a Python CLI with tile overlap (SMALL/MEDIUM/LARGE) and a seamless option for normals→height.
  - It needs Python, numpy, `onnxruntime==1.15.1` and imageio. — [DeepBump README](https://github.com/HugoTini/DeepBump), [DeepBump cli.md](https://github.com/HugoTini/DeepBump/blob/master/cli.md)
- **Ubisoft La Forge CHORD** (SIGGRAPH Asia 2025, arXiv 2509.09952) is "Chain of Rendering Decomposition". From a single RGB texture it predicts SVBRDF channels one after another. The weights are on Hugging Face under the "Ubisoft Machine Learning License (Research-Only – Copyleft)", and ComfyUI nodes are provided, so it is not usable in a shipped or commercial mod. — [arXiv 2509.09952](https://arxiv.org/pdf/2509.09952), [HF model card](https://huggingface.co/Ubisoft/ubisoft-laforge-chord/blob/main/README.md), [Comfy blog](https://blog.comfy.org/p/ubisoft-open-sources-the-chord-model)
- **Material Palette** (CVPR 2024, astra-vision) extracts albedo, normal and roughness from a photo.
  - It uses SD 1.5 LoRA concepts plus a decomposition network.
  - It needs PyTorch 1.13, diffusers and a GPU.
  - The code is MIT, but the SD checkpoint is CreativeML Open RAIL-M, and `runwayml/stable-diffusion-v1-5` is no longer on Hugging Face. — [MaterialPalette GitHub](https://github.com/astra-vision/MaterialPalette)
- **StableMaterials** (Vecchio, arXiv 2406.09293, 2024) is a latent-diffusion PBR material generator driven by text or image prompts, using semi-supervised learning. I could not confirm the licence or weights. — [arXiv 2406.09293](https://arxiv.org/html/2406.09293v3)
- **DeepNormals** on pixel art: weak creases, blurry or imprecise edges, very subtle internal detail and no intensity control. The authors attribute this to training on high-resolution non-pixel-art images. — [arXiv 2212.09692](https://arxiv.org/html/2212.09692v1)
- **ComfyUI "Minecraft PBR" nodes** (jasonjgardner) repack basecolor, normal, roughness and metal maps from a material estimator into LabPBR 1.3 `_s`/`_n`. They warn that the stock SaveImage node drops alpha. This comes from a search summary. — [comfy.icu node page](https://comfy.icu/node/MinecraftLabPBRPack)

### Inferences
- For 64 px Doom textures, ML models expect roughly 256 px or larger photographic input, so you would upscale first. Even then the outputs will probably be soft and may hallucinate photographic microstructure. Given the paper's DeepNormals result, they are unlikely to beat a tuned region-bevel plus luminance pipeline on pixel art. This is untested.
- Java options exist, such as the ONNX Runtime Java API and DJL, but they need Java 8+ native libraries per OS (about 30 MB or more), and GPL-3.0 (DeepBump) would contaminate a closed tool. Recommendation: keep ML out of the runtime tool. At most, use DeepBump offline as a reference to compare against.

### Gaps
- I found no benchmark of any ML estimator on 64–128 px palette textures.
- I did not verify StableMaterials' licence or the exact obligations of CHORD's licence.

## 4. Deriving smoothness, F0/metal and emission from colour

### Takeaway
No source documents a validated colour-to-roughness model for retro textures. Tools such as Materialize ("smoothness from sample colours") and AwesomeBump ("surface-analysis types") use user-picked colour samples plus local variance. The practical approach is a per-texture material class chosen by the user or by a name heuristic, with per-pixel refinement from local variance, hue/saturation and luminance. Emission is detected by very high luminance with saturation, in small compact regions, on known light or computer textures.

### Cited Findings
- LabPBR smoothness is perceptual: roughness = (1 − smoothness)². F0 0–229 is linear reflectance, up to about 90%. — [LabPBR standard](https://shaderlabs.org/wiki/LabPBR_Material_Standard)
- Hardcoded metals: 230 iron, 231 gold, 232 aluminium, 233 chrome, 234 copper, 235 lead, 236 platinum, 237 silver. 255 means "albedo used directly as F0". Some packs treat all of 230–255 as 255. — [LabPBR standard](https://shaderlabs.org/wiki/LabPBR_Material_Standard)
- The frugbug LabPBR Substance tools ship presets for common dielectric F0 values and the hardcoded metals. — [labpbr-substance-tools](https://www.github.com/frugbug/labpbr-substance-tools)
- AwesomeBump computes roughness and metallic maps "using several surface-analysis types", with no further detail on the page. — [AwesomeBump](https://github.com/kmkolasinski/AwesomeBump)

### Inferences
- Default classes for a Doom/Delver set, with values on 0–255 LabPBR scales. All of these are my suggestions, not sourced:
  - Stone, brick, concrete: smoothness 20–60. F0 about 10 (4% dielectric: 0.04×255 ≈ 10, linear since 1.3). Porosity 30–64 so rain darkens it.
  - Wood: smoothness 40–80, F0 10, porosity about 40.
  - Painted panels: dielectric, F0 about 10–20, smoothness 120–160.
  - Bare grey steel or iron: F0 230, smoothness 120–180.
  - Brass, gold or copper trim (yellow or orange hue with high saturation): 231 or 234, smoothness 150–200.
  - Tech, computers: casing smoothness about 140, dielectric. Screens are glossy (about 200–230) with F0 about 10–15, plus emission.
  - Blood, slime, water: smoothness 200–240, F0 about 5 (water is about 2%). Slime or nukage gets emission.
  - Flesh and gore walls: smoothness 90–140. Blue channel in the SSS range (about 125–185).
- Per-pixel refinement: smoothness = base − k·localStdDev(luminance, 3×3 or 5×5). Rough, noisy texels get rougher. Dark crevices, where height is low, get extra roughness and lower F0.
- Emission mask: a pixel counts when luminance is above roughly 0.85 and either saturation is above 0.4 or it is in a texture classed as a light, screen or nukage. Keep only connected components smaller than about 30% of the tile, then grow by 0–1 px. The emission value scales with luminance, capped at 254. For Doom specifically, texture name families such as LITE*, TLITE*, COMP*, NUKAGE* and SFALL* are a more reliable signal than colour.
- Metal from colour alone is unreliable, because grey stone and grey steel look alike. Prefer a per-texture class flag over a per-pixel metal guess.

### Gaps
- No primary source gives a validated colour→roughness/F0 mapping for low-res textures. Materialize's "sample colours" smoothness algorithm was not documented on the pages I could reach.

## 5. LabPBR 1.3 exact channel layout and gotchas

### Takeaway
`_n` holds normal X in R and normal Y in G (DirectX convention, Y down), AO in B, and height in A, with Z reconstructed by the shader. `_s` holds perceptual smoothness in R, F0 or metal ID in G, porosity (0–64) or SSS (65–255) in B, and emission in A (0–254, where 255 means none). All values are linear.

### Cited Findings
- **`_n` red**: normal X, 0 = left, 255 = right. **Green**: normal Y, 0 = up, 255 = down. The page calls this DirectX (Y−) format. — [LabPBR standard](https://shaderlabs.org/wiki/LabPBR_Material_Standard)
- **`_n` blue**: AO, linear. 0 = 100% occluded, 255 = none. Z is not stored. Shaders rebuild it as `sqrt(1 − dot(xy, xy))`. — [LabPBR standard](https://shaderlabs.org/wiki/LabPBR_Material_Standard)
- **`_n` alpha**: height, linear. 0 = 25% depth, 255 = 0% depth (surface). A minimum of 1 is recommended because 0 causes POM problems in some packs. — [LabPBR standard](https://shaderlabs.org/wiki/LabPBR_Material_Standard)
- **`_s` red**: perceptual smoothness, 0–255 linear. **Green**: F0 0–229, linear since 1.3 (earlier versions stored the square root). 230–237 are predefined metals, 255 is albedo-as-F0. **Blue**: 0–64 porosity, 65–255 SSS. **Alpha**: emission 0–254. 255 is ignored and means no emission. — [LabPBR standard](https://shaderlabs.org/wiki/LabPBR_Material_Standard)
- Only `_s` red and green are required for a pack to be "LabPBR-ready". The rest are optional. — [LabPBR standard](https://shaderlabs.org/wiki/LabPBR_Material_Standard)

### Inferences
- Gotchas for a Java writer:
  - **Alpha.** Write the PNG with `BufferedImage.TYPE_INT_ARGB`, not ARGB_PRE. With premultiplied alpha, or in editors that drop alpha, low height values destroy the RGB channels. That is another reason to clamp height to at least 1.
  - **Flat surface.** That is height 255, normal (128,128), AO 255.
  - **No emission.** In `_s` this is alpha 0 or 255, since both read as none. 255 keeps the PNG "opaque", which avoids editors discarding RGB data under zero alpha.
  - **Orientation.** Gradients computed with image-space y increasing downward map directly to the DirectX G channel: G = 128 + 127·ny with ny positive down. Check the sign against a known-lit sample. Invert ny when importing maps from OpenGL-convention generators.
  - **Normalisation.** Normalise XY so that x² + y² ≤ 1 before encoding, or Z reconstruction produces NaN.
  - **AO.** Compute it from the height map (cavity or horizon) and bake it into B. Do not also multiply it into the albedo.

### Gaps
- I did not check the LabPBR GitHub (rre36/lab-pbr) for version history beyond the 1.3 F0 change.

## 6. Tiling: seamless generated maps

### Takeaway
Because the source textures already tile, seamlessness comes for free if every neighbourhood operation (blur, gradient, distance transform, variance, AO) samples with wrap-around (modulo) addressing inside each tile or cell. "Make seamless" filters such as AwesomeBump's mirror, linear and random modes are for non-tiling photos and should not be used here.

### Cited Findings
- AwesomeBump offers seamless modes (simple linear, random, mirror) for non-tiling input. — [AwesomeBump](https://github.com/kmkolasinski/AwesomeBump)
- SpriteIlluminator's bevel "Tile mode" treats border pixels as continuing rather than ending, so tileable sprites do not get a bevel at the frame edge. — [SpriteIlluminator effects](https://www.codeandweb.com/spriteilluminator/documentation/effects)
- DeepBump exposes a seamless flag for normals→height, and tile overlap for colour→normals. — [DeepBump cli.md](https://github.com/HugoTini/DeepBump/blob/master/cli.md)
- PixelGraph (a .NET LabPBR publishing tool, commercial licence above $30/month income) lets you configure wrapping per material for normal-from-height and AO-from-height generation. — [PixelGraph](https://github.com/Null-MC/PixelGraph)

### Inferences
- Implement one sampler, `get(x,y) = img[((y % h) + h) % h][((x % w) + w) % w]`, and use it everywhere. For atlases, apply wrap per cell, not per atlas, and never sample across cell boundaries.
- Only wrap axes that actually tile. Wall textures tile horizontally and usually vertically. Sprites, decals and textures with transparent holes should use clamp or alpha-edge semantics instead.
- Distance transforms with wrap: run the chamfer or EDT on a 3×3 tiled copy and crop the centre, which is simple and correct at these sizes.
- Compute global statistics (mean, std, min/max for height normalisation) over the whole tile, not per window. That keeps the levels of neighbouring tiles consistent.

### Gaps
- I found no source on Doom composite textures (patches assembled into walls) or on textures that tile on only one axis. These need per-texture tiling flags.
