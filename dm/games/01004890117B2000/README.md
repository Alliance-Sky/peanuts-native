# A Short Hike (`01004890117B2000`)

<!-- PEANUTS: Peanuts-only profile; whole file Peanuts' own -->

Update 1.9.211 (v524288) over base v0, SDK 12.3.9, Unity 2019.4.29f1 IL2CPP with FMOD, NVN. Modules `main`, `subsdk0` (`NintendoSDK_movie`) and `sdk`.

## Status

Bring-up profile generated from the survey (`mem_reserve 0x140000000`, `mem_alias 0x118000000`, `mem_stack 0x10000000`, `app_pool 0xCD500000`, `sys_resource 0x1000000` are the survey's guess). `shader_split.py` extracted 3,905 shaders (20 compute, 1 geometry, 1,743 pixel, 2,141 vertex; 3,894 from `/Data/`, 11 from `main`). On-device Android testing pending.

## Tested on

Pending on-device test runs.

## Builds

- `v524288` (1.9.211): `main=a09a7fe78f579b4ca7f97b8a8b9c27cf`, `subsdk0=be1ee79a9968a35a6b63fc8f1036a6d4`, `sdk=e8cdceb1e77a8465fe20f21928e8d296`

## Open

- On-device Android testing on Qualcomm and Turnip drivers not yet run.
- Frame rate pacing and cap testing not yet run.
