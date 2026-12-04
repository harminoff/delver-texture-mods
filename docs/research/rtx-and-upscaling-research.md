# RTX, DLSS and other graphics upgrades for Delver HD

Researched 2026-12-04. **RTX Remix and DLSS won't work for Delver.** The OpenGL tools the mod already uses can
still get most of what they offer, and a couple of them would beat DLSS for this game.

**Reading convention.** A claim with a link is taken from that source. "Estimate" marks reasoning applied to
Delver HD that nobody has measured.

## What Delver runs on

- **Graphics:** libGDX on LWJGL 2 (its native libraries in `delver.jar` are dated 2014), running on Java 8
  (`jre-x64-windows`, 1.8.0_265). It uses OpenGL with shaders, not the old fixed pipeline. None of the mod's
  shaders declare a `#version`, so they are the oldest shader language (GLSL 1.10/1.20). It is a 64-bit program.
- **The mod's picture:** the world is drawn into an 8-bit RGBA picture (`DepthCanvas.java`, `RGBA8888`). Only
  the shade history uses half-float textures (`ShadeHistory.java`, `GL_RGBA16F`), so the drivers the mod runs
  on already support them.

## RTX and the NVIDIA features

| Feature | Verdict | Why |
|---|---|---|
| **RTX Remix** | Won't work | It only supports DirectX 8/9 games using the fixed pipeline; shader-based games are a poor fit and it doesn't support OpenGL directly ([compatibility](https://docs.omniverse.nvidia.com/kit/docs/rtx_remix/latest/docs/introduction/intro-compatibility.html), [FAQ](https://docs.omniverse.nvidia.com/kit/docs/rtx_remix/latest/docs/remix-faq.html)). Wrappers exist only for fixed-pipeline OpenGL games. Delver is shader-based, so no wrapper can give Remix the data it needs. |
| **DLSS / DLAA** | Technically possible, not worth it | NGX/Streamline support D3D11, D3D12 and Vulkan; no source mentions OpenGL ([NGX guide](https://docs.nvidia.com/rtx/ngx/programming-guide/), [Streamline](https://developer.nvidia.com/rtx/streamline)). It would need a Vulkan device beside the game, sharing textures through `GL_EXT_memory_object`/`GL_EXT_semaphore` ([EXT_external_objects](https://skia.googlesource.com/external/github.com/KhronosGroup/OpenGL-Registry/+/master/extensions/EXT/EXT_external_objects.txt); drivers have been [buggy here](https://community.amd.com:443/t5/opengl-vulkan/vulkan-opengl-interoperability-problems/td-p/153904)). It would also need camera jitter, motion vectors for every moving thing (monsters, solid models, particles) and masks for the flames and bolts the filter draws, which would smear or trail if one were missed. The saving is small: the world takes about 1.4 ms with `c_canvas` 1 at 2752×1152 on an RTX 3080. An upscaler trained on realistic games tends to invent detail in pixel art. |
| **RTX HDR** | Won't work | DX9–12 and Vulkan; OpenGL is excluded ([PC Gamer](https://www.pcgamer.com/nvidias-game-filter-for-rtx-gpus-lets-you-enable-hdr-in-games-that-never-supported-it/)). |
| **Smooth Motion** (driver frame generation) | Won't work | DX11/12 and Vulkan; no OpenGL ([Tom's Hardware](https://www.tomshardware.com/pc-components/gpus/nvidia-adds-vulkan-compatibility-to-smooth-motion-frame-generation-complete-with-a-boost-for-emulators)). |
| **Hardware ray tracing** | Won't work in OpenGL | OpenGL has no ray-tracing extension. It would need the same Vulkan side-device as DLSS, plus building the level geometry for it every frame. |

**Zink** (unverified). Mesa's OpenGL-on-Vulkan driver now runs on Windows
([Phoronix](https://mail.phoronix.com/news/Zink-Windows-Kopper-Progress),
[Mesa 24.1](https://Phoronix.com/news/Mesa-24.1-Zink-D3D12-Default)). In principle it turns Delver into a Vulkan
program, where RTX HDR and Smooth Motion might switch on. Nothing confirms it works with those features or with
LWJGL 2's old-style OpenGL context. At most players could experiment with it; it is not a feature of the mod.

**ReShade** supports OpenGL, and its RTGI shader works when it can find a depth buffer attached to the game's
picture ([forum](https://reshade.me/forum/shader-troubleshooting/6848-depth-buffer-offsets-wont-work-on-opengl),
[6.1.1 changelog](https://www.softpedia.com/progChangelog/ReShade-me-Changelog-263063.html)). The mod does attach
one. But RTGI overlaps what the mod already does (shade where surfaces meet, light passed between surfaces,
contact shadows) and is less accurate than the level-based shadows, so it would add little.

## What's realistic, ranked by gain for the effort

1. **Draw the world in half floats (HDR).** Today every lit pixel is cut off at 1.0 before the HD filter sees
   it. That is why `c_highlights` rolls highlights off inside `main.frag`, and why soot had to be taken off a
   capped brightness. With a 16-bit float picture, a torch flame, lava or a fireball could be 4–10× brighter
   than a wall, and the glow, the film-like curve (`c_exposure`, `c_film`) and dark adaptation would work on
   real brightness. Cost estimate: twice the memory traffic for the world picture, probably well under a
   millisecond on an RTX 3080.

2. **Light traced through the tile map: the mod's own "RTX".** The mod already has a world-space map of the
   tiles (`TileFields`, the level-shadow grid) and traces torch shadows through it. The same tracing can do
   what RTX games use ray tracing for:
   - **Coloured light that spreads round corners.** Flood-fill each torch's or lava's colour through the tiles
     on the CPU, as [Rethinking Voxels](https://github.com/gri573/rethinking-voxels) does for Minecraft, and hand
     it over as a small texture. Light then reaches round a doorway correctly, which screen-based bounce can't.
   - **Large-scale shade from the level.** Darken spots under low ceilings, in alcoves and in corridors from the
     map, whatever is on screen, and keep GTAO for small detail.
   - **Fallback reflections.** When water or a wet floor reflects something off screen, follow the ray through
     the map and draw the wall it hits from the map's colour or texture, so reflections don't vanish at the
     edge of the screen.

   All of it is ordinary GLSL 1.20 shader work, needs no RTX card, and runs on AMD and Intel too.

3. **Temporal anti-aliasing at native resolution (the mod's own DLAA).** `ShadeHistory` already reprojects from
   the frame before and turns its samples each frame. A full-colour version (jitter the camera, clamp the history
   to nearby colours) would steady the shimmer on solid models and plant blades that `c_smooth` and
   `c_texSmooth` can't reach. Keep it subtle and keep jitter off the textures' own pixels so the art stays crisp.
   SMAA is the cheaper option without a history.

4. **A better upscale for `c_canvas` below 1.** Port AMD's FSR 1 (an edge-aware upscale plus sharpening, already
   [ported to OpenGL](https://codeonwort.github.io/articles/fsr1-for-opengl.html)) or just its sharpening step.
   NVIDIA's [NIS](https://developer.nvidia.com/rtx/image-scaling) requires GLSL 4.50 compute shaders
   ([Phoronix](https://www.phoronix.com/news/NVIDIA-Image-Scaling-SDK-1.0)), which doesn't fit the mod's GLSL 1.20.
   FSR 2/3 ([OpenGL port write-up](https://juandiegomontoya.github.io/porting_fsr2.html)) need motion vectors and
   have the same problems as DLSS above. For pixel art, a pixel-aware upscale may look better than either.

5. **HDR output to the monitor.** Uncertain for OpenGL on Windows, and RTX HDR won't do it. Item 1 comes first;
   output is only worth looking at after it.

## Can each be a code mod with nothing to download?

Checked 2026-12-04 against the mod's code, the decompiled game (v1.08) and the libraries inside
`delver.jar.original`: libGDX 1.9.9 and LWJGL 2.

| Item | Code mod, nothing to download? | How it would hook in |
|---|---|---|
| 1. HDR world picture | **Yes** | `DepthCanvas` already replaces the game's `canvasFrameBuffer` (by reflection, in `giveFilterDepth`). libGDX 1.9.9's `FrameBuffer` has an overridable `protected Texture createTexture(FrameBufferTextureAttachmentSpec)`, and `GLOnlyTextureData(width, height, mip, internalFormat, format, type)` is public, so `DepthCanvas` can make its colour texture `GL_RGBA16F` (0x881A). `ShadeHistory` already does this, with the same fallback for old drivers. In an old-style OpenGL context, colour written to a float texture isn't clamped by default, so `main.frag` can write values above 1. The game's `endFrame` only hands the canvas's texture to the filter, so the HD filter can tone-map it. Its glow blur copies into 8-bit buffers, which is harmless. No new library: libGDX even ships a `FloatFrameBuffer`, but that one is 32-bit float and heavier than needed. |
| 2a. Coloured light spread through tiles | **Yes** | Plain Java over the level's tiles, as `TileFields` already does, uploaded as a small texture. **Texture unit 15 is the only one free** (0–3 the game, 4 depth, 5–6 scene copy, 7–10 maps and grid, 11–12 shade history, 13 lava, 14 tile fields). Many older cards read only 16 textures at once, so this takes the last unit, or it shares the tile-fields texture. |
| 2b. Large-scale shade from the map | **Yes** | Reads the level-shadow grid the filter already has (`u_gridMap`, unit 10). Shader work only. |
| 2c. Fallback reflections | **Yes, with a limit** | The hit is found in the map. To draw the wall it hits with its real texture, the filter also needs which texture each tile uses (in a map texture) and the wall sheet bound on a texture unit. Unit 15 is the only one left, so either this or 2a goes in with no texture of its own; failing that, it draws the wall in the tile's average colour. |
| 3. TAA | **Yes** | Jitter: `GlRenderer.camera` is a public `PerspectiveCamera`, made again only when the window changes size (as the canvas is). Swapping in a subclass whose `update()` adds a sub-pixel offset to `projection` before `combined` is worked out reaches every shader, including the game's own ones the mod doesn't replace (fire, grass, trees, VFX, sparks). Jittering in the mod's vertex shaders would miss those. Reprojection and history are already in `ShadeHistory`. |
| 4. FSR 1 upscale | **Yes** | MIT-licensed shader code, ported into the mod's own files with its notice, as `water.frag` does with the simplex noise. Its quicker path uses `textureGather` (GLSL 4.00) and bit tricks on floats (GLSL 3.30). Without them it takes 12 ordinary texture reads and a plain `1.0 / x`, which GLSL 1.20 has. The constants are worked out in Java. It runs as a pass before the filter, which already draws at the window's size. |
| 5. HDR output to the monitor | **No** | LWJGL 2's `PixelFormat.withFloatingPoint` exists, but the game creates its window before mods load. Changing the window's format means making a new window and OpenGL context, which the libGDX LWJGL 2 backend can't do under a running game. |
| DLSS, Remix | **No** | LWJGL 2 has no Vulkan bindings (`delver.jar` holds no `org/lwjgl/vulkan`), so the Vulkan side-device would need LWJGL 3 or a native bridge, plus NVIDIA's `nvngx_dlss.dll`. Remix can't hook this game at all. |
| Zink | **No** | Mesa's DLLs are a separate download, and it changes the player's OpenGL driver rather than the mod. |

Items 1 to 4 need no new jar, DLL or download: Java 8 classes in `java/` and shaders in `shaders/`, as the mod
ships today. Nothing here has been built or tested in the game yet.

## Recommendation

Do 1 (HDR world picture), then the coloured light and fallback reflections from 2. They give the "ray-traced"
look players associate with RTX, on any graphics card. Leave DLSS and Remix aside: the game is already cheap to
render, and both would cost a lot to wire in for little visible gain.
