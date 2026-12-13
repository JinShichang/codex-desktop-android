#!/bin/bash
# Sourced by codex-session. Hardware is admitted by an actual bounded GLX test,
# not by phone branding or an msm DRM sysfs name (this build uses KGSL).
codex_select_graphics() {
    local requested=${CODEX_GRAPHICS_MODE:-auto}
    local prefix=${CODEX_GPU_PREFIX:-/opt/codex-gpu/mesa-26.2.2-codex5}
    local state="$HOME/.local/state" reason="software requested" selected=software
    mkdir -p "$state"
    : > "$state/codex-gpu-probe.log"
    case "$requested" in auto|software|hardware|classic) ;; *) echo "Unknown graphics mode: $requested" >&2; return 1 ;; esac
    # Keep unrelated loader paths (native execution/keyring), remove only our GPU prefix.
    local library_path="" part
    IFS=: read -ra codex_library_parts <<< "${LD_LIBRARY_PATH:-}"
    for part in "${codex_library_parts[@]}"; do
        [[ -z "$part" || "$part" == "$prefix/lib" ]] && continue
        library_path="${library_path:+$library_path:}$part"
    done
    unset VK_DRIVER_FILES VK_ICD_FILENAMES MESA_LOADER_DRIVER_OVERRIDE GALLIUM_DRIVER LIBGL_ALWAYS_SOFTWARE
    export LD_LIBRARY_PATH="$library_path"
    if [[ "$requested" != software ]]; then
        reason="KGSL device or required acceleration libraries unavailable"
        local device=${CODEX_KGSL_DEVICE:-/dev/kgsl-3d0}
        if [[ -r "$device" && -w "$device" && -x "$prefix/bin/glx-clear-probe" \
                && -r "$prefix/lib/libGL.so.1" && -r "$prefix/lib/libEGL.so.1" \
                && -r "$prefix/lib/libvulkan_freedreno.so" && -r "$prefix/share/vulkan/icd.d/freedreno_icd.aarch64.json" ]]; then
            reason="hardware probe failed or timed out; see codex-gpu-probe.log"
            if timeout --kill-after=2s 8s env \
                    LD_LIBRARY_PATH="$prefix/lib${library_path:+:$library_path}" \
                    VK_DRIVER_FILES="$prefix/share/vulkan/icd.d/freedreno_icd.aarch64.json" \
                    MESA_LOADER_DRIVER_OVERRIDE=zink GALLIUM_DRIVER=zink \
                    "$prefix/bin/glx-clear-probe" > "$state/codex-gpu-probe.log" 2>&1; then
                selected=hardware
                reason="bounded Zink/Adreno GLX clear and shader readback passed"
                export LD_LIBRARY_PATH="$prefix/lib${library_path:+:$library_path}"
                export VK_DRIVER_FILES="$prefix/share/vulkan/icd.d/freedreno_icd.aarch64.json"
                export MESA_LOADER_DRIVER_OVERRIDE=zink GALLIUM_DRIVER=zink
            fi
        else
            printf '%s\n' "$reason" > "$state/codex-gpu-probe.log"
        fi
        if [[ "$selected" != hardware && "$requested" != auto ]]; then
            printf '{"requested":"%s","selected":"unavailable","reason":"%s"}\n' "$requested" "$reason" > "$state/codex-graphics.json"
            echo "Codex acceleration unavailable: $reason. Select compatibility mode in Android tools." >&2
            return 1
        fi
    fi
    if [[ "$selected" == software ]]; then
        export LIBGL_ALWAYS_SOFTWARE=true GALLIUM_DRIVER=llvmpipe
        # Actual rendering is verified on the selected X server before launching
        # the desktop. The path override also permits isolated host policy tests.
        local software_probe=${CODEX_SOFTWARE_PROBE:-/usr/local/lib/codex/codex-software-probe.py}
        if ! timeout --kill-after=2s 12s python3 -B "$software_probe" >> "$state/codex-gpu-probe.log" 2>&1; then
            printf '{"requested":"%s","selected":"unavailable","reason":"Debian llvmpipe GLX probe failed"}\n' "$requested" > "$state/codex-graphics.json"
            echo "Codex software graphics unavailable; see codex-gpu-probe.log. A complete Debian Mesa installation is required." >&2
            return 1
        fi
        # Do not let Electron/ANGLE reselect a proprietary Vulkan path in compatibility mode.
        CODEX_GRAPHICS_CLIENT_ARGS=(--use-gl=angle --use-angle=gl)
        echo "Codex graphics: Debian Mesa llvmpipe ($reason)"
    else
        CODEX_GRAPHICS_CLIENT_ARGS=()
        echo "Codex graphics: Mesa Zink/Turnip ($reason)"
    fi
    CODEX_GRAPHICS_SELECTED=$selected
    printf '{"requested":"%s","selected":"%s","reason":"%s"}\n' "$requested" "$selected" "$reason" > "$state/codex-graphics.json"
}

# Only the Electron process receives the VA libraries and preload. The window
# manager, dialogs and native execution retain their existing library isolation.
codex_configure_video() {
    CODEX_VIDEO_ENV=()
    if [[ "${CODEX_GRAPHICS_MODE:-auto}" == classic ]]; then
        echo "Codex video: classic graphics, Termux:VA disabled"
        return 0
    fi
    [[ "${CODEX_GRAPHICS_SELECTED:-software}" == hardware
        && -n "${CODEX_VIDEO_SOCKET:-}" && -S "$CODEX_VIDEO_SOCKET" ]] || return 0
    local prefix=${CODEX_GPU_PREFIX:-/opt/codex-gpu/mesa-26.2.2-codex5}
    local va_root=${CODEX_VIDEO_PREFIX:-/opt/termux-va}
    local va="$va_root/usr/lib/aarch64-linux-gnu"
    [[ -r "$va/libtva_drm_shim_wayland.so" && -r "$va/dri/termuxva_drv_video.so" ]] || return 0
    local library_path="" part
    local -a paths
    IFS=: read -ra paths <<< "${LD_LIBRARY_PATH:-}"
    for part in "${paths[@]}"; do
        [[ -z "$part" || "$part" == "$prefix/lib" || "$part" == "$va" ]] && continue
        library_path="${library_path:+$library_path:}$part"
    done
    local -a video_env=(env -u GALLIUM_DRIVER -u LIBGL_ALWAYS_SOFTWARE -u VK_ICD_FILENAMES
        "LD_PRELOAD=$va/libtva_drm_shim_wayland.so${LD_PRELOAD:+:$LD_PRELOAD}"
        "LIBVA_DRIVERS_PATH=$va/dri" "GBM_BACKENDS_PATH=$va/gbm"
        LIBVA_DRIVER_NAME=termuxva TERMUX_VA_GPU_BACKEND=kgsl TERMUX_VA_BRIDGE=1
        TERMUX_VA_X11_DRI3=1 TURNIP_KMD=kgsl "TERMUX_VA_SOCKET=$CODEX_VIDEO_SOCKET")
    local profile=${CODEX_VIDEO_PROFILE:-va}
    if [[ "$profile" == egl ]]; then
        # Android admits this profile only on the tested SM8750 and a driver
        # bundle containing the KGSL KMS fix. Match Demo egl / egl-ui exactly.
        video_env+=("LD_LIBRARY_PATH=$prefix/lib:$va${library_path:+:$library_path}"
            "VK_DRIVER_FILES=$prefix/share/vulkan/icd.d/freedreno_icd.aarch64.json"
            GALLIUM_DRIVER=zink MESA_LOADER_DRIVER_OVERRIDE=zink)
        video_env=("${video_env[@]:0:1}" -u __EGL_VENDOR_LIBRARY_FILENAMES -u LIBGL_DRIVERS_PATH "${video_env[@]:1}")
        local probe=${CODEX_EGL_PROBE:-/usr/local/lib/codex/codex-software-probe.py}
        if ! timeout --kill-after=2s 12s "${video_env[@]}" python3 -B "$probe" --zink-egl >> "$HOME/.local/state/codex-gpu-probe.log" 2>&1; then
            echo "Codex video: Zink EGL probe failed; retaining the selected desktop graphics" >&2
            return 0
        fi
    else
        video_env+=("LD_LIBRARY_PATH=$va${library_path:+:$library_path}"
            "__EGL_VENDOR_LIBRARY_FILENAMES=$va_root/egl-vendor.json"
            "LIBGL_DRIVERS_PATH=$va/dri" MESA_LOADER_DRIVER_OVERRIDE=kgsl
            "VK_DRIVER_FILES=$va_root/usr/share/vulkan/icd.d/freedreno_icd.aarch64.json")
    fi
    local va_on=VaapiVideoDecoder,VaapiVideoDecodeLinux,PlatformHEVCDecoderSupport,AcceleratedVideoDecoder,AcceleratedVideoDecodeLinuxGL
    local va_off=VaapiVideoMinResolutionForPerformance,PreferMappableSharedImage
    local raster=--disable-gpu-rasterization
    if [[ "${CODEX_VIDEO_DIRECT:-0}" == 1 ]]; then
        raster=--enable-gpu-rasterization; va_on+=,AcceleratedVideoDecodeLinuxZeroCopyGL
    else va_off+=,AcceleratedVideoDecodeLinuxZeroCopyGL; fi
    CODEX_VIDEO_ENV=("${video_env[@]}")
    CODEX_GRAPHICS_CLIENT_ARGS=(--use-gl=angle --use-angle=gles-egl "$raster" "--enable-features=$va_on"
        "--disable-features=$va_off" --enable-gpu-compositing --enable-zero-copy --enable-native-gpu-memory-buffers
        --ignore-gpu-blocklist --hardware-video-device-path=/dev/kgsl-3d0)
    echo "Codex video: MediaCodec/Termux:VA (profile=$profile, direct=${CODEX_VIDEO_DIRECT:-0})"
}
