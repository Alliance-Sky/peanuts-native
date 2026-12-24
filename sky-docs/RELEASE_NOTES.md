### What's New
- **Dedicated Vulkan present queue & smoother frame submission:** Uses a dedicated present queue whenever the GPU driver exposes 2+ queues so presenting a frame no longer blocks command submission. On single-queue drivers, automatically eases chunk contention when measured present stalls rise while keeping Mali/PanVK defaults and user overrides intact.
- **Faster bindless texture & hazard checks:** Separates texture-table premake from standard pool bindings with a per-submission memo, caches per-stage buffer/hazard masks during shader walks, and checks only active vertex streams — cutting CPU replay overhead and eliminating false render-pass splits on mobile GPUs.
- **Faster dirty-page tracking for large games:** Adds a zero-static-memory lazy chunk index in `nvn_dirty` (activated once a game exceeds 128 memory pools) so write faults, file reads, and texture uploads no longer scan thousands of memory pools linearly.
- **Faster texture cache eviction & streaming:** Batches texture cache pruning and dead render-target sweeps into a single descriptor-table pass, unmaps primary texture serials in O(1), and filters overwritten compressed-texture checks with a lazy 8 KiB chunk index — cutting frame-time spikes during heavy texture streaming and pruning.
- **Lower static memory & improved non-push descriptor caching:** Moves the non-push descriptor set cache to lazy allocation (**-284 KiB static memory**, 0 bytes on push-descriptor GPUs) while expanding it to 2,048 slots with dynamic growth up to 1 MiB, and skips null-descriptor fixup scans whenever a draw has no null descriptors staged.
- **Lower per-draw, per-texture & retirement CPU overhead:** Replaces linear `g_ft` texture-serial scans with an O(1) hash table, hoists `DM_VK_TEX_FOLLOW` and Wave 3 environment switches once per submission, adds a lockless 256-bit page-hash filter and scoped trailing copy barrier for buffer-texture refreshes, switches program-key lookups to a shared read-write lock for multi-threaded command recording, and recycles GPU-retirement callback nodes through a bounded 256-entry freelist.
- **Resolution-scale diagnostic breakdown:** Logs per-reason `kept 1x` rejection counts in resolution-scale stats so it's easier to see why a surface stayed at native resolution.

### What's Fixed
- **Live texture re-initialization tracking leak:** Releases the old texture serial from `g_ft` when a game re-initializes a live texture object without finalizing it first, preventing unbounded tracking-table growth in games that reuse texture objects every frame.
- **Dual-source blending without pre-built shader variants:** Synthesizes `MOD_DUAL` fragment shaders at runtime when missing from a game's shader library (including Qualcomm driver compatibility and hardware attachment-limit guards), fixing dual-source blend rendering across all games.
- **GPU floor telemetry during thermal release:** Keeps GPU frame-span `p90` stats and frame-cap tracking accurate while thermal release is active instead of reporting `0.0 ms`.
- **Texture prune OOM crash guard:** Prevents a potential null-pointer crash if the prune candidate buffer fails to grow under extreme memory pressure.

### How to Update
- Install directly over your existing **Peanuts Dev** app. Do **not** uninstall first, or Android will erase your saves and built games.
