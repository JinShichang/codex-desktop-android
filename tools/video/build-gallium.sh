#!/bin/bash
# Rebuild only the VA Gallium library from pinned Git objects, outside the image.
set -euo pipefail
if [[ $# != 4 ]]; then
    echo 'Usage: build-gallium.sh MESA_GIT ARM64_SYSROOT EMPTY_WORK OUTPUT_SO' >&2
    exit 2
fi
repo=$(realpath "$1")
sysroot=$(realpath "$2")
work=$(realpath -m "$3")
output=$(realpath -m "$4")
here=$(cd "$(dirname "$0")" && pwd)
commit=406c855703729224ee9eb2cbe9334f687167f99d
[[ -d "$sysroot/usr/lib/aarch64-linux-gnu" ]]
# Refuse an existing work directory; a pristine Git archive excludes local patches.
mkdir "$work"
mkdir "$work/source"
git -C "$repo" archive --format=tar "$commit" | tar -xf - -C "$work/source"
patch --batch -p1 -d "$work/source" < "$here/mesa-kgsl-kms.patch"
cat > "$work/aarch64.ini" <<EOF
[binaries]
c = 'aarch64-linux-gnu-gcc'
cpp = 'aarch64-linux-gnu-g++'
ar = 'aarch64-linux-gnu-ar'
strip = 'aarch64-linux-gnu-strip'
pkg-config = 'pkg-config'
[host_machine]
system = 'linux'
cpu_family = 'aarch64'
cpu = 'aarch64'
endian = 'little'
[properties]
sys_root = '$sysroot'
pkg_config_libdir = ['$sysroot/usr/lib/aarch64-linux-gnu/pkgconfig', '$sysroot/usr/share/pkgconfig']
needs_exe_wrapper = true
[built-in options]
c_args = ['--sysroot=$sysroot']
cpp_args = ['--sysroot=$sysroot']
c_link_args = ['--sysroot=$sysroot', '-L$sysroot/usr/lib/aarch64-linux-gnu']
cpp_link_args = ['--sysroot=$sysroot', '-L$sysroot/usr/lib/aarch64-linux-gnu']
EOF
export PKG_CONFIG_SYSROOT_DIR="$sysroot"
meson setup "$work/build" "$work/source" --cross-file "$work/aarch64.ini" \
    --prefix /usr --libdir lib/aarch64-linux-gnu --buildtype release --wrap-mode nofallback \
    -Dplatforms=x11 -Dgallium-drivers=freedreno,zink -Dgallium-va=enabled \
    -Dtermux-va-bridge=enabled -Dtermux-va-wayland-shim=disabled -Dvideo-codecs=all \
    -Dvulkan-drivers= -Dfreedreno-kmds=kgsl -Degl=enabled -Dgles2=enabled -Dgles1=disabled \
    -Dglvnd=enabled -Dglx=dri -Dllvm=disabled -Dgallium-rusticl=false -Dlibunwind=disabled \
    -Dintel-rt=disabled -Dmicrosoft-clc=disabled -Dvalgrind=disabled -Dbuild-tests=false -Dtools=
ninja -C "$work/build" -j "${CODEX_MESA_JOBS:-7}" src/gallium/targets/dri/libgallium-27.0.0-devel.so
aarch64-linux-gnu-strip --strip-unneeded -o "$output" "$work/build/src/gallium/targets/dri/libgallium-27.0.0-devel.so"
printf '%s\n' "Mesa commit $commit" > "$work/source-record.txt"
sha256sum "$here/mesa-kgsl-kms.patch" "$output" >> "$work/source-record.txt"
cat "$work/source-record.txt"
# Packaging still enforces prepare.KGSL_GALLIUM_SHA. A new toolchain or sysroot
# can produce different bytes and needs review and device qualification first.
