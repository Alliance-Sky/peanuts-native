### What's New
- **Smarter resolution-scaled texture fetches:** Tracks scaling per texture binding (`DM_VK_RS_PER_BIND`) instead of falling back an entire pass to `1x` when a shader mixes scaled and native textures, keeping scaled render passes intact and avoiding unnecessary scale-downs on games like Pokémon Legends: Arceus.
- **Faster non-push descriptor binding:** Added a per-submission descriptor set cache (`DM_VK_SET_CACHE`) and redundant-bind filtering for shaders and drivers that don't use push descriptors, reducing driver allocation and lock overhead.
- **Faster static texture-buffer checks:** Skips redundant tracking work on already-dynamic buffer ranges and caches dirty-span lookups (`O(1)`) on static buffers, cutting CPU replay overhead in buffer-heavy scenes.
- **Smoother elapsed-tick frame pacing:** Added 5-frame elapsed-time smoothing with pause/load spike protection for elapsed `step_ticks_u32` FPS profiles (such as Pokémon Scarlet/Violet and custom elapsed overrides), reducing frame-to-frame physics jitter during slowdowns.

### What's Fixed
- **Smarter CPU core placement & warm-device shader compilation:** Accurately classifies LITTLE cores across 4+4, 2+6, and 3-tier SoCs so thread placement, on-device shader translation, and startup shader prep don't get stuck on efficiency cores, and tunes background shader thermal thresholds (`0.90`/`0.85`) so warm devices keep optimizing pipelines normally.

### How to Update
- Install directly over your existing **Peanuts Dev** app. Do **not** uninstall first, or Android will erase your saves and built games.
