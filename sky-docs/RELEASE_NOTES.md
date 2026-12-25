### What's Fixed
- **Multi-threaded memory & texture tracking races:** Adds lock-free per-slot seqlock protection for dirty-page slot reuse and orders texture-registry epoch updates after version/type writes so bindless texture lookups never observe stale entries.
- **Descriptor, multi-layer draw, and dual-source shader edge cases:** Invalidates cached push descriptors when set-1 pipeline layouts change, ensures dynamic state is invalidated on multi-layer draw early returns, and fixes dual-source SPIR-V patching edge cases (`OpEntryPoint` string bounds and pre-existing `Index` decorations).
- **Resolution-scaling fetch safety:** Enforces unique slot-to-binding mapping, recognizes `OpConstantNull` zero indices, and guards high binding IDs during `OpImageFetch` scanning so mixed-scale draws fail safe instead of mis-scaling.
- **CPU core classification & heavy-stall frame pacing:** Scopes `cpu_capacity` fallback and fixes long-line `/proc/cpuinfo` parsing so non-LITTLE mid cores are not misclassified on big.LITTLE SoCs, and clamps `step_ticks_u32` during sustained heavy stalls instead of snapping back to nominal frame ticks.

### How to Update
- Install directly over your existing **Peanuts Dev** app. Do **not** uninstall first, or Android will erase your saves and built games.
