### What's New
- **Lighter GPU sync barriers across texture and compute work:** Replaces overly broad full-GPU stalls with targeted transfer and compute barriers during texture initialization, soft-texture upgrades, image swaps, buffer-to-texture mirrors, spill dispatches, and ordered compute dispatches—and skips a redundant barrier on fresh image-family textures—reducing frame-time stalls across Adreno, Mali, and Xclipse GPUs.
- **Faster multi-threaded 4K/8K texture decoding:** Aligns worker thread bands to 8-row texture blocks during large texture uploads so CPU threads hit the fast whole-block decode path without redundant cross-thread reads.
- **Lower per-draw CPU overhead:** Short-circuits mesh-emulation checks before reading live settings on every draw when mesh emulation is inactive or already active.

### What's Fixed
- **Missing sun, lighting, and shadow colors in compute-heavy games:** Keeps compute shader writes to unaligned storage texel buffers (such as the sky lighting in *Mario + Rabbids: Kingdom Battle* and *Sparks of Hope*) via a lazy aligned scratch copy instead of dropping them, with scoped barriers, conditional-rendering safety, and alias-upgrade protection.
- **Rare crash or stale textures when shaders upgrade an image for storage writes:** Prevents illegal mid-render-pass image copies and synchronizes prior GPU writes before copying upgraded textures.

### How to Update
- Install directly over your existing **Peanuts Dev** app. Do **not** uninstall first, or Android will erase your saves and built games.
