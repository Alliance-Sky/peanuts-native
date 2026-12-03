<!-- PEANUTS: new profile (not in Banana Native), added 2026-12-02 -->
# Cricket 24 (`010026501B4C6000`)

Update v131072 (NACP display version 1.2.0), SDK 16.2.3. Big Ant Studios' own engine on **NVN**, with Wwise audio. The ExeFS holds `main`, `sdk`, and `subsdk0` (`NintendoSDK_movie`, not loaded). `main` imports `nn::ro`: the RomFS contains one NRO (PartyChat) and its NRR.

## Status

Not yet tested on hardware. Started from the NSP script's provisional profile (survey on Linux, so the heap check did not run and the memory keys are the survey's guess). Both the full shader split and the targeted split (`DM_SPLIT_TARGETED=1`) completed cleanly with 8,483 shaders.

## Tested on

Not tested on a device yet.

## Builds

- `v131072` (1.2.0): `main=9a603b805467b0d1f1a3d5f4788cb0c9`, `sdk=835c229763ce5c1816a70f875bd70ccd`

## Open

- Device testing on Android (system Qualcomm driver and Turnip).
- Check whether match rendering needs `dual_want.tsv` (Big Ant's Tiebreak needed it for `SRC1` dual-source blending).
- Frame-rate pacing measurement and a 10-minute stability run.

## Files and shaders

- **Chunk chains.** The RomFS is 105,135 files (15.69 GB) under `data/<2 hex>/<14 hex>` with no extensions (including 48,842 RIFF files and 266 Wwise banks), read by `shader_split.py` `chained`. One non-shader file (`data/9f/2786ce74485019`) prints a benign size-prefixed red line.
- **One shader blob.** `data/e4/5e4095ee55f1e2` holds every shader, paired by `shader_split.py` `bigant_shaders`. 8,483 of 8,484 control sections pair cleanly (one control section at `@0x1376c90` has two conflicting code areas and is left out in `shader_map.tsv.conflicts.tsv`).
- Split result: `shaders: 8483 (compute 126, geometry 2, pixel 8125, vertex 230)`, `compute shader answers 126 rows`, `variation pairs 0` (`shader_pairs.tsv` is header-only).
- Targeted split (`DM_SPLIT_TARGETED=1`, `shader_files.tsv` listing only `data/e4/5e4095ee55f1e2`): 10s; all four tables (`shader_map.tsv`, `shader_facts.tsv`, `shader_pairs.tsv`, `pso_pairs.tsv`) match the full split byte-for-byte.
