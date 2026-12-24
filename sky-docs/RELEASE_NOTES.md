### What's New
- **Faster draw & compute dispatch CPU path:** Skips unnecessary compute binding scans, image-retype checks, and inactive vertex/texture slot loops using bitmask fast-outs, avoids redundant GPU-write buffer copies when no writes retired, and short-circuits mesh-emulation checks on every draw.
- **Lock-free shader program lookup:** Replaces the `BindProgram` read-write lock with a per-thread cache, eliminating cross-core lock contention on multi-threaded game engines.
- **Lighter GPU sync barriers across texture and compute work:** Replaces overly broad full-GPU stalls with targeted transfer and compute barriers during texture initialization, soft-texture upgrades, image swaps, buffer-to-texture mirrors, spill dispatches, and ordered compute dispatches—and skips a redundant barrier on fresh image-family textures—reducing frame-time stalls across Adreno, Mali, and Xclipse GPUs.
- **Faster multi-threaded 4K/8K texture decoding:** Aligns worker thread bands to 8-row texture blocks during large texture uploads so CPU threads hit the fast whole-block decode path without redundant cross-thread reads.
- **Faster GPU clock recovery after loading pauses and heavy frames:** Wakes the GPU clock floor immediately after CPU idle gaps and single-frame GPU spikes across Adreno (Host-DCVS, GMU-DCVS, and Qualcomm system driver) and ADPF-managed GPUs (Mali, Immortalis, Xclipse, PowerVR), with thermal-headroom release protection (including `AUTO=2`) and guards against boosting during video cutscenes or light 2D scenes.

### What's Fixed
- **Fixed `0.2.2.11` frame-time regressions in descriptor caching, resolution scaling, and texture eviction:**
  - Tracks descriptor-set cache hit rates per pipeline layout instead of globally so one dynamic pass no longer disables caching for the rest of the frame.
  - Lowers the resolution-scale minimum target dimension from 16 px to 8 px so standard bloom and post-process mip chains stay scaled without extra blits or 1× fallback passes, while still keeping tiny 1D LUTs and exposure strips at 1×.
  - Refreshes descriptors only for textures that were actually evicted instead of over-dirtying live textures during gradual texture pruning.
- **Missing sun, lighting, and shadow colors in compute-heavy games:** Keeps compute shader writes to unaligned storage texel buffers (such as the sky lighting in *Mario + Rabbids: Kingdom Battle* and *Sparks of Hope*) via a lazy aligned scratch copy instead of dropping them, with scoped barriers, conditional-rendering safety, and alias-upgrade protection.
- **Stability and memory-safety fixes:** Prevents illegal mid-render-pass image copies and synchronizes prior GPU writes when shaders upgrade an image for storage writes, fixes latent shader-program key races and bounds checks, and guards texture-tracking allocations against out-of-memory crashes.

### How to Update
- Install directly over your existing **Peanuts Dev** app. Do **not** uninstall first, or Android will erase your saves and built games.
