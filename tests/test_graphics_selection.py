"""Exercise the real shell selector; probes are test doubles, never GPU evidence."""
import os
import json
from pathlib import Path
import subprocess
import socket
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]

@unittest.skipUnless(os.name == "posix", "Requires bash/Linux")
class GraphicsSelectionTest(unittest.TestCase):
    def run_selector(self, mode, probe=None):
        with tempfile.TemporaryDirectory() as directory:
            home = Path(directory)
            prefix = home / 'gpu'
            for name in ['lib/libGL.so.1', 'lib/libEGL.so.1', 'lib/libvulkan_freedreno.so', 'share/vulkan/icd.d/freedreno_icd.aarch64.json']:
                file = prefix / name; file.parent.mkdir(parents=True, exist_ok=True); file.touch()
            device = home / 'kgsl'
            software_probe = home / 'software-probe.py'; software_probe.write_text('raise SystemExit(0)\n')
            if probe is not None:
                device.touch()
                file = prefix / 'bin/glx-clear-probe'; file.parent.mkdir(); file.write_text('#!/bin/bash\n' + probe + '\n'); file.chmod(0o700)
            script = 'source "$SELECTOR"; codex_select_graphics; result=$?; printf "RESULT=%s SW=%s GALLIUM=%s VK=%s LD=%s\\n" "$result" "${LIBGL_ALWAYS_SOFTWARE:-}" "${GALLIUM_DRIVER:-}" "${VK_DRIVER_FILES:-}" "${LD_LIBRARY_PATH:-}"; exit "$result"'
            env = dict(os.environ, HOME=str(home), SELECTOR=str(ROOT/'runtime/guest/codex-graphics.sh'),
                CODEX_GRAPHICS_MODE=mode, CODEX_GPU_PREFIX=str(prefix), CODEX_KGSL_DEVICE=str(device),
                CODEX_SOFTWARE_PROBE=str(software_probe),
                LD_LIBRARY_PATH=str(prefix/'lib')+':/keep-native-libs', VK_DRIVER_FILES='stale', LIBGL_ALWAYS_SOFTWARE='stale')
            return subprocess.run(['bash','-c',script], env=env, text=True, capture_output=True, timeout=15)

    def test_auto_without_kgsl_uses_software_and_clears_icd(self):
        run = self.run_selector('auto')
        self.assertEqual(run.returncode,0,run.stderr)
        self.assertIn('SW=true GALLIUM=llvmpipe VK= LD=/keep-native-libs',run.stdout)
    def test_software_does_not_attempt_hardware(self):
        run = self.run_selector('software','exit 99')
        self.assertEqual(run.returncode,0,run.stderr)
        self.assertIn('GALLIUM=llvmpipe',run.stdout)
    def test_failed_hardware_probe_falls_back_in_auto(self):
        run = self.run_selector('auto','exit 1')
        self.assertEqual(run.returncode,0,run.stderr)
        self.assertIn('GALLIUM=llvmpipe',run.stdout)
    def test_passing_probe_selects_hardware_and_clears_software_override(self):
        run = self.run_selector('auto','exit 0')
        self.assertEqual(run.returncode,0,run.stderr)
        self.assertIn('SW= GALLIUM=zink VK=',run.stdout)
    def test_explicit_acceleration_fails_clearly(self):
        run = self.run_selector('hardware','exit 1')
        self.assertNotEqual(run.returncode,0)
        self.assertIn('Select compatibility mode',run.stderr)
    def test_invalid_mode_is_rejected(self):
        self.assertNotEqual(self.run_selector('invalid').returncode,0)
    def test_classic_requires_working_zink(self):
        self.assertIn('SW= GALLIUM=zink VK=', self.run_selector('classic','exit 0').stdout)
        self.assertNotEqual(self.run_selector('classic','exit 1').returncode,0)

@unittest.skipUnless(os.name == 'posix', 'Requires bash/Linux')
class VideoGraphicsSelectionTest(unittest.TestCase):
    def run_video(self, selected='hardware', profile='egl', probe=0, available=True, direct='1', mode='auto'):
        with tempfile.TemporaryDirectory() as directory:
            home = Path(directory); (home/'.local/state').mkdir(parents=True)
            prefix = home/'zink'; va_root = home/'va'; va = va_root/'usr/lib/aarch64-linux-gnu'
            for name in ['libtva_drm_shim_wayland.so','dri/termuxva_drv_video.so']:
                path = va/name; path.parent.mkdir(parents=True, exist_ok=True)
                if available: path.touch()
            egl_probe = home/'egl-probe.py'
            # Dump the real child env before removing the fake shim preload.
            egl_probe.write_text('import os,sys\nassert sys.argv[1:]==["--zink-egl"]\nraise SystemExit('+str(probe)+')\n')
            capture = home/'capture.py'
            capture.write_text('import os,json,sys\nprint("CHILD="+json.dumps(dict(os.environ)))\nprint("ARGS="+json.dumps(sys.argv[1:]))\n')
            channel = home/'va.sock'
            with socket.socket(socket.AF_UNIX) as sock:
                sock.bind(str(channel))
                env = dict(os.environ, HOME=str(home), SELECTOR=str(ROOT/'runtime/guest/codex-graphics.sh'),
                    CODEX_GRAPHICS_MODE=mode, CODEX_GRAPHICS_SELECTED=selected, CODEX_VIDEO_PROFILE=profile, CODEX_VIDEO_DIRECT=direct,
                    CODEX_GPU_PREFIX=str(prefix), CODEX_VIDEO_PREFIX=str(va_root), CODEX_VIDEO_SOCKET=str(channel),
                    CODEX_EGL_PROBE=str(egl_probe), CAPTURE=str(capture),
                    LD_LIBRARY_PATH=str(prefix/'lib')+':/keep-native-libs',
                    GALLIUM_DRIVER='llvmpipe' if selected=='software' else 'zink',
                    __EGL_VENDOR_LIBRARY_FILENAMES='stale-vendor', LIBGL_DRIVERS_PATH='stale-dri')
                script = ('set -euo pipefail; source "$SELECTOR"; CODEX_GRAPHICS_CLIENT_ARGS=(baseline); '
                    'codex_configure_video; printf "PARENT=%s\\n" "$LD_LIBRARY_PATH"; '
                    '"${CODEX_VIDEO_ENV[@]}" python3 "$CAPTURE" "${CODEX_GRAPHICS_CLIENT_ARGS[@]}"')
                run = subprocess.run(['bash','-c',script],env=env,text=True,capture_output=True,timeout=20)
            self.assertEqual(run.returncode,0,run.stderr)
            lines = run.stdout.splitlines()
            child = json.loads(next(line[6:] for line in lines if line.startswith('CHILD=')))
            args = json.loads(next(line[5:] for line in lines if line.startswith('ARGS=')))
            parent = next(line[7:] for line in lines if line.startswith('PARENT='))
            return child,args,parent,str(prefix),str(va),run.stderr

    def test_combined_matches_demo_and_does_not_pollute_parent(self):
        env,args,parent,prefix,va,_ = self.run_video()
        self.assertEqual(env['LD_LIBRARY_PATH'],prefix+'/lib:'+va+':/keep-native-libs')
        self.assertEqual(parent,prefix+'/lib:/keep-native-libs')
        self.assertEqual(env['GALLIUM_DRIVER'],'zink')
        self.assertEqual(env['MESA_LOADER_DRIVER_OVERRIDE'],'zink')
        self.assertTrue(env['VK_DRIVER_FILES'].startswith(prefix+'/'))
        self.assertEqual(env['LIBVA_DRIVERS_PATH'],va+'/dri')
        self.assertNotIn('__EGL_VENDOR_LIBRARY_FILENAMES',env)
        self.assertNotIn('LIBGL_DRIVERS_PATH',env)
        self.assertIn('--use-angle=gles-egl',args)
        self.assertIn('--enable-gpu-rasterization',args)
        self.assertNotIn('DEMO_FD_COPY',env)
        self.assertNotIn('DEMO_SKIP_PREWARM',env)

    def test_untested_device_keeps_original_va_profile(self):
        env,args,_,_,va,_ = self.run_video(profile='va', direct='0')
        self.assertEqual(env['LD_LIBRARY_PATH'],va+':/keep-native-libs')
        self.assertEqual(env['MESA_LOADER_DRIVER_OVERRIDE'],'kgsl')
        self.assertNotIn('GALLIUM_DRIVER',env)
        self.assertEqual(env['LIBGL_DRIVERS_PATH'],va+'/dri')
        self.assertIn('--disable-gpu-rasterization',args)

    def test_failed_egl_probe_keeps_baseline_hardware(self):
        env,args,_,_,_,stderr = self.run_video(probe=1)
        self.assertEqual(args,['baseline'])
        self.assertNotIn('TERMUX_VA_SOCKET',env)
        self.assertIn('retaining the selected desktop graphics',stderr)

    def test_software_fallback_cannot_be_overridden_by_video(self):
        env,args,_,_,_,_ = self.run_video(selected='software')
        self.assertEqual(args,['baseline'])
        self.assertEqual(env['GALLIUM_DRIVER'],'llvmpipe')
        self.assertNotIn('TERMUX_VA_SOCKET',env)

    def test_missing_va_library_keeps_baseline(self):
        env,args,_,_,_,_ = self.run_video(available=False)
        self.assertEqual(args,['baseline'])
        self.assertNotIn('TERMUX_VA_SOCKET',env)

    def test_classic_ignores_even_a_live_va_socket(self):
        for profile in ('egl','va'):
            env,args,*_ = self.run_video(mode='classic',profile=profile)
            self.assertEqual(args,['baseline'])
            self.assertEqual(env['GALLIUM_DRIVER'],'zink')
            self.assertNotIn('TERMUX_VA_SOCKET',env)

if __name__ == '__main__': unittest.main()
