### What's New
- **Smoother frame times during heavy texture streaming:** Speeds up how the emulator decodes large 4K/8K textures across CPU threads, clears out old textures, initializes new textures with lighter GPU sync barriers, and checks for updated compressed textures, reducing frame-time spikes when moving through large worlds.
- **Lower CPU overhead while rendering:** Cuts down per-frame CPU work across texture tracking, settings lookups, draw-loop mesh-emulation checks, shader binding, buffer updates, and GPU cleanup so games run smoother and cooler in draw-heavy scenes.
- **Smarter caching on non-push GPUs:** Automatically pauses descriptor caching when a game isn't benefiting from it and skips unnecessary safety checks when a draw doesn't need them, avoiding wasted CPU work.

### What's Fixed
- **Rare crash or stale textures when shaders upgrade an image for storage writes:** Prevents illegal mid-render-pass image copies and synchronizes prior GPU writes before copying upgraded textures.
- **Missing sun, lighting, and shadow colors in compute-heavy games:** Keeps compute shader writes to unaligned storage texel buffers (such as the sky lighting in *Mario + Rabbids: Kingdom Battle* and *Sparks of Hope*) via an aligned scratch copy instead of dropping them.
- **White-flash and blackout flicker at 0.5x / 0.75x resolution scale:** Keeps tiny internal lighting and post-processing targets (such as Unreal Engine's exposure and eye-adaptation strips in games like *Stray*) at native resolution so they no longer collapse and cause severe brightness flicker.
- **Memory spikes and low-memory texture glitches:** Removes large temporary memory allocations when checking updated textures, preventing out-of-memory crashes and stale textures on devices with tighter RAM.
- **Gradual tracking buildup in games that reuse textures:** Properly clears old tracking entries when a game re-initializes an active texture every frame.
- **Rare low-memory crash during texture cleanup:** Adds a safeguard so the emulator no longer crashes if memory runs out while trimming the texture cache.
- **Rare shader cleanup glitch:** Clears shader handles in a safer order during shader preparation and multi-threaded loading to prevent rare stability issues.

### How to Update
- Install directly over your existing **Peanuts Dev** app. Do **not** uninstall first, or Android will erase your saves and built games.
