### What's New
- **Faster graphics command replay:** Added a direct fast path for pure state-binding commands and expanded pipeline/layout front-caches to cut CPU overhead in draw-heavy scenes.
- **Faster buffer & stage lookups:** Added lightweight L1 front-caches for uniform and storage buffer lookups, hoisted per-frame stats checks out of the draw loop, and switched texture stage loops to active-stage bitmasks.
- **Smarter render-pass barriers & batched transform feedback:** Scoped end-of-pass barriers to only active attachments (eliminating unnecessary color stalls on depth-only passes) and batched consecutive transform-feedback captures inside a single render pass.
- **Lighter texture & sampler lookups:** Reduced redundant atomic barriers and repeated frame/fence writes on warm texture, sampler, and premake cache hits.
- **Faster non-push descriptor binding:** Added a per-submission descriptor set cache (`DM_VK_SET_CACHE`) and redundant-bind filtering for shaders and drivers that don't use push descriptors, reducing driver allocation and lock overhead.
- **Smoother elapsed-tick frame pacing:** Added 5-frame elapsed-time smoothing with pause/load spike protection for elapsed `step_ticks_u32` FPS profiles (such as Pokémon Scarlet/Violet and custom elapsed overrides), reducing frame-to-frame physics jitter during slowdowns.

### What's Fixed
- **Mesh-emulation texture lifetime tracking:** Fixed mesh-emulation dispatches leaving stale frame/fence timestamps on bound textures during descriptor writes.
- **Smarter CPU core placement & warm-device shader compilation:** Accurately classifies LITTLE cores across 4+4, 2+6, and 3-tier SoCs so thread placement, on-device shader translation, and startup shader prep don't get stuck on efficiency cores, and tunes background shader thermal thresholds (`0.90`/`0.85`) so warm devices keep optimizing pipelines normally.

### How to Update
- Install directly over your existing **Peanuts Dev** app. Do **not** uninstall first, or Android will erase your saves and built games.
