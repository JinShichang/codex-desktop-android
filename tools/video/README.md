# Codex video driver inputs

The production path combines the existing Mesa 26.2.2-codex5 EGL/Zink/Turnip
prefix with the Mesa 27 VA/GBM bundle. Do not replace the Mesa 26 prefix or the
whole Mesa 27 bundle when applying the KGSL KMS fix.

Pinned upstream inputs remain `prepare.py`'s Termux:VA commit
`8b3bb8dc87c6f018817da731d5642c644a13d39d`, Mesa commit
`406c855703729224ee9eb2cbe9334f687167f99d` (27.0.0-devel), the original Debian
trixie Mesa release archive and Debian ARM64 libegl1 1.7.0-1+b2. Their hashes are
checked before repacking. `--va-gallium` additionally requires the tested SHA-256
`1684889d6f195ffafa37d0201f06b692a8d4953c5535556bcccb1dced67cd5c7`; an ELF
header or embedded patch marker alone cannot admit another binary.

`mesa-kgsl-kms.patch` only treats a Turnip screen whose FD matches the KGSL
character device as having no KMS handles. It retains the real FD and VA/FD
export behavior. This is the exact patch used by the verified demo.

To rebuild independently, provide a full Git object checkout of the pinned Mesa
repository, the ARM64 Debian-compatible sysroot and the aarch64 GNU toolchain,
Meson, Ninja and pkg-config. Run:

```sh
bash tools/video/build-gallium.sh /path/to/mesa-git /path/to/arm64-sysroot \
  /path/to/new-empty-work /path/to/libgallium-27.0.0-devel.so
```

The script extracts only pinned Git objects into a new source directory, applies
the production patch and builds only Gallium with the VA bridge. Its cross file
prioritizes the sysroot libraries at link time. Check the resulting versioned
symbol requirements against the target image. The sysroot and compiler affect
the output digest: a different rebuild must pass device qualification and have
the reviewed pin updated before packaging. The tested build used GCC 13 and
the sysroot in `/home/cdx/codex-va-preview/prime/sysroot`.

Pass the admitted library to either `prepare.py --va-gallium PATH` or
`acquire.py --va-gallium PATH`. Only the single Gallium member changes; the VA
symlink, GBM, EGL and Turnip files remain from the pinned original archive.
The asset contains the patch, Gallium and patch digests and source revisions.
`driver.json` binds the final archive digest and carries `zinkEglKgsl=true`.
Omitting the option produces the original VA bundle without this capability.

Android admits the combined EGL profile only for SM8750 on API 31+ and this
marked driver. The content digest selects a new private driver directory on
upgrade. No new Mesa 26 directory, filesystem-wide library replacement or user
data reset is required. Other devices keep the original VA profile. Software
selection and automatic software fallback do not receive VA overrides. A bounded
EGL pixel probe in the actual Electron library environment must pass; failure
retains the already selected desktop graphics without VA. Probe outcomes append
to `codex-gpu-probe.log`.

Run `python3 -B tools/video/test_prepare.py` and
`python3 -B tests/test_graphics_selection.py` on Linux. These tests validate
policy and repacking, and do not establish hardware or playback performance.
Actual qualification must check library mappings, the renderer, decoded picture
output, VaapiVideoDecoder, platform decoder status, playback timing and drops.
The X11 GPU copy and skip-prewarm experiments are not enabled.
