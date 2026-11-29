# HD Delver: optimization pass

What was looked into, what was measured in the game, and what was changed. Measured in a copy of the game
(its own saves) at 2752x1152, through the dev tools, on the Wilderness save looking past a torch at the
green crystals, and in the test room's views.

## What the research says matters

- **Making the CPU wait for the GPU.** Reading anything back from the GPU in the middle of a frame
  (`glReadPixels`, and on some drivers even into a pixel buffer, for depth) makes the driver finish every
  command queued so far before it answers: the CPU sits idle and the two stop working side by side. Timer
  and pixel-buffer reads have to be picked up a frame or more later, and only once the GPU says they are
  ready ([ARB_timer_query](https://developer.download.nvidia.com/opengl/specs/GL_ARB_timer_query.txt),
  [OpenGL wiki: query objects](https://www.opengl.org/wiki/Timer_Query),
  [Chromium's GPU timing](https://chromium.googlesource.com/chromium/src.git/+/20e8909e694cab857da21d8fe9d5f1da170eaae2/ui/gl/gpu_timing.cc)).
- **Garbage made every frame.** Java collects what is no longer used; the more a game throws away each frame,
  the more often the collector runs and the game pauses for it. libGDX's advice is to make things once and
  reuse them (its pools and its own collections, which don't allocate as they are walked)
  ([libGDX: memory management](https://libgdx.com/wiki/articles/memory-management),
  [libGDX collections](https://github.com/sinistersnare/libgdx/wiki/Collections),
  [GameDev.net: pooling](https://gamedev.net/blogs/entry/2268913-optimization-time-part-one-pooling)).
  Two Java 8 traps: walking an `IdentityHashMap` makes a new entry object for every item, and asking a class
  its `getSimpleName()` makes a new string every time.
- **Many effects in one full-screen pass.** Looping over every light, spark or puff for every pixel costs
  in proportion to the screen; the usual cure is to cull per tile of the screen, but that pays off only with
  many lights each covering little of it ([clustered shading](https://github.com/DaveH355/clustered-shading),
  [GameDev.net: is clustered shading worth it](https://gamedev.net/forums/topic/637023-is-clustered-forward-shading-worth-implementing/5026688/)).
  Expensive screen-space effects (ambient occlusion) are best worked out at half size and kept from frame to
  frame, which HD Delver already does.

## What was measured

The dev tools now report, every frame (with `HDDELVER_DEV=1` only; nothing is timed otherwise): the GPU's
time drawing the world and the filter (timer queries, read without waiting), the mod's own CPU time split by
where it is spent and by step, what the mod allocates a frame, and the garbage collectors' runs.

Before:

| | per frame |
|---|---|
| GPU, world | 4.3 ms |
| GPU, HD filter | 3.0 ms |
| mod CPU | **9.6 to 18 ms**, nearly all of it waiting |
| mod allocations | **350 KB** (a collection every 5 seconds) |

The waiting was all in one place: the filter's soft focus read the depth in the middle of the screen back
from the GPU every fourth frame, which made the game wait for the GPU to finish the frame each time (about
8.5 ms a frame on average, as a hitch every fourth frame). Reading it into a pixel buffer to pick up later did
not help on this driver.

The allocations: finding the figures that cast shadows asked each thing's class its name every frame
(155 KB); walking the maps of solid models (grass, torches, items, pots, missiles) as `IdentityHashMap`s
made an object per model per walk (about 50 KB); the tile map for shadows copied every model's corners
each second; and a few small arrays and sets were made fresh every frame.

What each effect costs on the GPU (switched off one at a time; about ±0.2 ms is noise):

| effect | filter | world |
|---|---|---|
| shade where surfaces meet (`c_occlusion`, at half size) | 1.5 ms | |
| of it, the horizon-based shading (`c_horizonAO`) | 0.7 ms | |
| depth in textures (`c_depthMap`) | | 0.7 ms |
| relief (`c_relief`) | | 0.6 ms |
| keeping shade between frames (`c_temporal`) | saves 0.5 ms | |
| sparks and a burst going off (test room) | about 1.4 ms while they are on screen | |
| puffs of smoke, beams (test room, busy) | under 0.4 ms | |
| everything else | under 0.3 ms each | |

## What was changed

- The soft focus works out where you are looking in the filter itself, from the depth about the middle of the
  view; nothing is read back. Mod CPU: **18 ms to 1.2 ms a frame**, and no hitch every fourth frame.
- The maps of solid models are plain `HashMap`s (the game's things keep Java's own sameness, so nothing else
  changes); the kind of each class of thing is worked out once; a model's corners are copied once and kept;
  the arrays and sets made each frame are kept. Allocations: **350 KB to 17 KB a frame**; collections from
  six in 30 seconds to one in 40.
- The GPU side was left as it is: about 7 ms in all at this size, the ambient occlusion already at half size
  and kept between frames, and every effect but that under a millisecond. The settings to lower first on a
  weaker card are, in order: `c_occlusion` (or `c_horizonAO` alone), `c_depthMap`, `c_relief`.
