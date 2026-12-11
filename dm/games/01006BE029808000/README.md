# ZENONIA 1

<!-- PEANUTS: Android profile and bring-up notes for ZENONIA 1. -->

## Status

Initial Android bring-up profile for base (`v0`, 1.0.0) and update (`v131072`, 1.1.1). Pending on-device validation via the in-app builder on OnePlus 13R.

## Builds

| Version | Main NSO build ID | Engine and SDK |
| --- | --- | --- |
| 1.0.0 (`v0`) | `757550d45596ee9a51e71b3cf0c33da4` | AArch64, Unity IL2CPP, FMOD, Nintendo SDK 22.2.5, NVN |
| 1.1.1 (`v131072`) | `762d8675772a20b77def64025dd0da25` | AArch64, Unity IL2CPP, FMOD, Nintendo SDK 22.2.5, NVN |

Both builds share `subsdk0` (`bd9af3397f38608dba3f01510fd206e8`, `NintendoSDK_movie`) and `sdk` (`b33804825108340e4cad9d080a636a3f`, `nnSdk-22_2_5`).

## Shaders

Shader tables cover both `v0` and `v131072` (`shader_versions v0 v131072`), including `shader_files.tsv` for targeted on-device Prepare.

## Memory

The NPDM declares 16 MiB of system resource and a 39-bit address space, with no fixed heap request in `main`. The profile uses a 5 GiB reservation (`0x140000000`) and a 4.375 GiB alias region (`0x118000000`), matching `0100C9302832C000` on SDK 22.2.5.

## Open

- On-device testing on system driver and Turnip (logs, pipeline keys, frame times, and `smoke.tsv`).
