<!-- PEANUTS: Tactics Ogre: Reborn (0100E12013C1A000) Android bring-up profile -->
# Tactics Ogre: Reborn (`0100E12013C1A000`)

The [game profile](game.tsv) registers Switch update 1.0.7 (`v458752`) over the base cartridge. The game's engine uses the `bl` namespace and Nintendo SDK 13.3.0 with NVN 55.15. The host loads `main`, `subsdk1` (`NintendoSDK_movie`) and `sdk`.

## Status

Provisional Android bring-up profile; ready for on-device testing on OnePlus 13R.

## Profile

- **Build**: `v458752` (1.0.7) — `main=1ec4d1211fb1b975c444233c4553e694`, `subsdk1=7e9f31f59e001cf5d9b546ffb233f480`, `sdk=2bf3519216f5b9d3e8ce26863c2e98b6`.
- **Memory**: The NPDM declares zero system resource memory (`sys_resource 0x0`). The game requests a 3.14 GiB heap (`app_pool 0xCD500000`, `mem_reserve 0x100000000`, `mem_alias 0x10000000`, `mem_stack 0x10000000`).
- **Shaders**: 540 shaders total (`pixel 397`, `vertex 143`; `main 496`, `data 44` from `/Data/Shaders/Shader.dat#sh_tacos.pac` via `bl_shader_archive`; 286 variation pairs). `depth_mode zero`.

## Open

- On-device Android testing (system driver and Turnip) pending.
