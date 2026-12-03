# Monster Hunter Stories 2: Wings of Ruin (`0100E21011446000`)

<!-- PEANUTS: Peanuts-only profile; whole file Peanuts' own -->

Update 1.5.2 (v589824) over base v0, SDK 9.6.0, Capcom MT Framework (ARC archives + SPK shader package), NVN. Modules `main`, `subsdk0` (`NintendoSDK_movie`) and `sdk`.

## Status

Bring-up profile (draft / work in progress — extensive gameplay testing in progress). Boots cleanly on Android with both Turnip T30 and Qualcomm system driver `512.762.49` (with #1454 and #1586) through DLC mounting (31 add-on contents), title screen, Rider creation, character naming, and early gameplay at 60 fps (`interval 1` in menus/creator, `interval 3` during loads) with `mem_used 0x5000000` (modules take 68 MB, above the 64 MB default) and `depth_mode zero`.

`shader_split.py` extracted 36,366 shaders (18,183 vertex, 18,183 pixel; 36,366 variation pairs, all from `nativeNXx64/`). On-device packing produced 37,558 SPIR-V modules (157.7 MB compressed); Turnip T30 prepared all 36,366 profile shader parts in 5.7 s.

Memory layout values (`mem_reserve 0x100000000`, `mem_alias 0x10000000`, `mem_stack 0x10000000`, `app_pool 0xCD500000`, `sys_resource 0x0`) are the survey's guess.

## Tested on

OnePlus 13R (`CPH2691`, Snapdragon 8 Gen 3, Adreno 750, 12 GB / 11.0 GiB usable RAM, Android 17 / SDK 37), `peanuts-native-0.1.10-dev` (`c952ba51ded8`, test APK with #1454 + #1586):

- **Turnip Mr. Purple T30** (`PurpleVK 26.3.0-devel`, driver ID 18, Vulkan 1.4.359): boots through title screen, 31 DLC mounts, Rider creation, character naming, and early gameplay (`23,725+` frames, ~60 fps, 9 atomic saves, 0 crashes).
- **Qualcomm system driver** (`512.762.49`, driver ID 8, `0x802fa031`): with `vk_enc_qcom_old off` (#1454), runs `23,022` frames with 0 crashes (without #1454, crashed in `vulkan.adreno.so` during `E_vkCmdBindVertexBuffers2` on the `vk-enc` thread).

## Builds

- `v589824` (1.5.2): `main=e0ccc6bb309ebb8d80976a2b5d419a00`, `subsdk0=3ab92c3444d4ece2f52417b5d8ee86eb`, `sdk=95832210b36121e88b4f9b7b66239dad`

## Open

- Depends on #1454 (`vk_enc_qcom_old`) and #1586 (`InlineKeyboard` UTF-8 callbacks + `ikb_appear_delay`): add `vk_enc_qcom_old off` and `ikb_appear_delay 25` to `game.tsv` once both land on `dev`.
- Extended gameplay testing across open areas/battles, `vk_pipelines.keys` collection, and memory measurement at heavy spots.
- Evaluate 30/40/45 fps cap options and investigate opening cutscene audio desync reported on handheld hardware.
- Turnip `27.0.0-R2` verification and texture glitch check on the name-entry overlay.
