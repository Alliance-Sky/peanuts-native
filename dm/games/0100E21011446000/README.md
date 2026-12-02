# Monster Hunter Stories 2: Wings of Ruin (`0100E21011446000`)

<!-- PEANUTS: Peanuts-only profile; whole file Peanuts' own -->

Update 1.5.2 (v589824) over base v0, SDK 9.6.0, Capcom MT Framework (ARC archives + SPK shader package), NVN. Modules `main`, `subsdk0` (`NintendoSDK_movie`) and `sdk`.

## Status

Bring-up profile (draft / work in progress). Boots cleanly on Android with Turnip T30 through DLC mounting (31 add-on contents), title screen, and Rider creator at 60 fps (`interval 1` in menus/creator, `interval 3` during loads) with `mem_used 0x5000000` (modules take 68 MB, above the 64 MB default) and `depth_mode zero`.

`shader_split.py` extracted 36,366 shaders (18,183 vertex, 18,183 pixel; 36,366 variation pairs, all from `nativeNXx64/`). On-device packing produced 37,558 SPIR-V modules (157.7 MB compressed); Turnip T30 prepared all 36,366 profile shader parts in 5.7 s.

Memory layout values (`mem_reserve 0x100000000`, `mem_alias 0x10000000`, `mem_stack 0x10000000`, `app_pool 0xCD500000`, `sys_resource 0x0`) are the survey's guess.

## Tested on

OnePlus 13R (`CPH2691`, Snapdragon 8 Gen 3, Adreno 750, 12 GB / 11.0 GiB usable RAM, Android 16 / SDK 36), `peanuts-native-0.1.10-dev` (test APK with `InlineKeyboard` UTF-8 hooks), `sgsr1`, `DM_VK_PSO_ASYNC=2`:

- **Turnip Mr. Purple T30** (`PurpleVK 26.3.0-devel (git-62ac221a33)`, driver ID 18, `0x6802063`, Vulkan 1.4.359): boots through title screen, 31 DLC mounts, and Rider creation (~60 fps, GPU busy p50 2.0-7.1 ms, 0 crashes, 11 atomic saves). Extended gameplay run and `vk_pipelines.keys` collection pending.
- **Qualcomm system driver** (`512.762.41`, `0x802fa029`, Vulkan 1.3.128): crashes on frame 3,823 in `vulkan.adreno.so+0x1f3a48` during `E_vkCmdBindVertexBuffers2` (investigating `vka_enc.c` ring tail over-read).

## Builds

- `v589824` (1.5.2): `main=e0ccc6bb309ebb8d80976a2b5d419a00`, `subsdk0=3ab92c3444d4ece2f52417b5d8ee86eb`, `sdk=95832210b36121e88b4f9b7b66239dad`

## Open

- Rider naming requires `nn::swkbd::InlineKeyboard` UTF-8 callbacks (`SetUtf8Mode`, `SetChangedStringCallbackUtf8`, `SetDecidedEnterCallbackUtf8`, `SetMovedCursorCallbackUtf8`) and `UnsetUserWordInfo` / fade-in timing fixes in `dm/host/hle_swkbd.c` (tracked separately).
- Qualcomm system driver (`512.762.41`) crashes in `vulkan.adreno.so+0x1f3a48` (`E_vkCmdBindVertexBuffers2`); under investigation.
- Texture glitch observed on the name-entry overlay on Turnip T30; to be investigated.
- Extended gameplay runs, full per-driver logs, `vk_pipelines.keys`, and frame-rate cap testing pending before marking ready for review.
