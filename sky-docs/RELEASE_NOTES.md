### What's New
- **Faster GPU wake-up after menus and loading screens:** When returning to gameplay after a pause, menu, or brief idle moment—or during sudden heavy scenes—the GPU now ramps back up faster to cut down on brief stutters, while still respecting device temperature limits so your phone stays cool.
- **Android 17 compatibility:** Added a Vulkan compatibility fix so games that use Vulkan directly launch and run reliably on Android 17 devices.
- **Lower memory usage:** Trimmed unused per-pool graphics memory overhead and improved how virtual texture memory is tracked.

### What's Fixed
- **Smoother frame pacing during heavy dips:** Games recover more cleanly from brief slowdowns instead of jumping frames, and Android CPU core detection now better separates performance and efficiency cores across a wider range of phones.
- **More reliable display timing:** Improved how frames wait to be shown on screen so the app stays responsive, avoids unnecessary background wakeups, and exits cleanly if the GPU ever hangs.
- **Resolution scaling accuracy:** Fixed edge cases where mixed-resolution shaders or certain OpenGL images could scale incorrectly and cause visual glitches.
- **Graphics and stability fixes:** Resolved rare multi-threaded memory and texture races, shader edge cases, and stale texture-pool references that could cause flickering, missing visuals, or crashes in demanding 3D games.

### How to Update
- Install directly over your existing **Peanuts Dev** app. Do **not** uninstall first, or Android will erase your saves and built games.
