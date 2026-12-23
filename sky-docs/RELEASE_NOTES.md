### What's New
- **Smarter resolution-scaled texture fetches:** Tracks scaling per texture binding (`DM_VK_RS_PER_BIND`) instead of falling back an entire pass to `1x` when a shader mixes scaled and native textures, with a 4-way LRU support memo to keep scaled render passes intact and cut replay overhead on games like Pokémon Legends: Arceus.
- **Stage-scoped GPU barriers & compute barrier folding:** Narrows transfer barriers (`vka_draw`, `vka_tex`), shadow-copy trailing barriers (`bcrt_attach`, `zrt_attach`), and folds pending/owed compute barriers into `ALL_COMMANDS` host barriers (`vka_gbar`) instead of emitting back-to-back double barriers — reducing unnecessary full-GPU stalls while keeping live `DM_VK_BAR_SCOPED=0` / `DM_VK_BAR_NARROW=0` fallbacks.
- **Lower CPU replay overhead:** Added O(1) fast paths to `ub_trk_add` / `ub_trk_reset_local` and lock-free `vka_tex_id_img_rec()` lookups across `rs_fetch_fix`, `draw_img_alias_colors`, and NDSR (`DM_VK_TEX_MEMO=0` fallback), eliminating repeated mutex locks and linear scans per draw/dispatch.
- **Faster non-push descriptor binding:** Added a per-submission descriptor set cache (`DM_VK_SET_CACHE`) and redundant-bind filtering for shaders and drivers that don't use push descriptors, reducing driver allocation and lock overhead.
- **Faster static texture-buffer checks:** Skips redundant tracking work on already-dynamic buffer ranges and caches dirty-span lookups (`O(1)`) on static buffers, cutting CPU replay overhead in buffer-heavy scenes.
- **Smoother elapsed-tick frame pacing:** Added 5-frame elapsed-time smoothing with pause/load spike protection for elapsed `step_ticks_u32` FPS profiles (such as Pokémon Scarlet/Violet and custom elapsed overrides), reducing frame-to-frame physics jitter during slowdowns.

### What's Fixed
- **Safer compute storage-image handling under resolution scale:** Deferred `vka_dispatch` storage-image demotion and `rs_fetch_fix` to `ndsr_net:` and gated lookups on `vka_tex_id_storage_pending()` so upscaled/unflagged images aren't prematurely recreated or forced down to `1x`.
- **Smarter CPU core placement & warm-device shader compilation:** Accurately classifies LITTLE cores across 4+4, 2+6, and 3-tier SoCs so thread placement, on-device shader translation, and startup shader prep don't get stuck on efficiency cores, and tunes background shader thermal thresholds (`0.90`/`0.85`) so warm devices keep optimizing pipelines normally.

### How to Update
- Install directly over your existing **Peanuts Dev** app. Do **not** uninstall first, or Android will erase your saves and built games.
