"""Driver repacking checks; no Android compiler, GPU or device is involved."""
import argparse
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import struct
import tarfile
import tempfile
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location('video_prepare', Path(__file__).with_name('prepare.py'))
prepare = importlib.util.module_from_spec(spec); spec.loader.exec_module(prepare)


def tar_bytes(entries):
    out = io.BytesIO()
    with tarfile.open(fileobj=out, mode='w') as archive:
        for name, value in entries.items():
            item = tarfile.TarInfo(name); item.mode = 0o644
            if isinstance(value, tuple):
                item.type = tarfile.SYMTYPE; item.linkname = value[0]; body = None
            else:
                item.size = len(value); body = io.BytesIO(value)
            archive.addfile(item, body)
    return out.getvalue()


class VideoPrepareTest(unittest.TestCase):
    def repack(self, patched):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            binary = bytearray(64); binary[:6] = b'\x7fELF\x02\x01'; struct.pack_into('<H', binary, 18, 183)
            binary += b'Demo: KGSL screen without KMS handles\0__vaDriverInit_1_22'
            gallium = root/'gallium.so'; gallium.write_bytes(binary)
            lib = 'usr/lib/aarch64-linux-gnu/'
            mesa = root/'mesa.tar'; mesa.write_bytes(tar_bytes({
                lib+'libgallium-27.0.0-devel.so': b'original-gallium',
                lib+'dri/termuxva_drv_video.so': ('../libgallium-27.0.0-devel.so',),
                lib+'libgbm.so.1': b'original-gbm',
                'usr/share/vulkan/icd.d/freedreno_icd.aarch64.json': json.dumps({
                    'ICD': {'library_path': '/'+lib+'libvulkan_freedreno.so'}}).encode(),
            }))
            deb = root/'egl.deb'; deb.write_bytes(b'fixture')
            egl_tar = tar_bytes({'./'+lib+'libEGL.so.1': ('libEGL.so.1.1.0',),
                './'+lib+'libEGL.so.1.1.0': b'original-egl', './usr/share/doc/libegl1/copyright': b'fixture notice'})
            args = argparse.Namespace(mesa=mesa, egl_deb=deb, output=root/'out', sdk=root,
                upstream=root, mesa_source=root, va_gallium=gallium if patched else None)
            def check_output(command, **kwargs):
                if command[0] == 'dpkg-deb': return egl_tar
                if 'rev-parse' in command: return (prepare.DAEMON_COMMIT+'\n').encode()
                if 'ls-tree' in command: return ''
                return b'pinned source fixture'
            with patch.object(prepare, 'MESA_SHA', prepare.sha(mesa)), patch.object(prepare, 'EGL_SHA', prepare.sha(deb)), \
                    patch.object(prepare, 'KGSL_GALLIUM_SHA', hashlib.sha256(binary).hexdigest()), \
                    patch.object(prepare.subprocess, 'check_output', side_effect=check_output), patch.object(prepare.subprocess, 'run'):
                prepare.prepare(args)
            assets = args.output/'assets/termux-va'
            metadata = json.loads((assets/'driver.json').read_text())
            self.assertEqual(metadata['sha256'],prepare.sha(assets/'driver.tgz'))
            with tarfile.open(assets/'driver.tgz') as archive:
                self.assertEqual(archive.extractfile(lib+'libgallium-27.0.0-devel.so').read(),bytes(binary) if patched else b'original-gallium')
                self.assertEqual(archive.extractfile(lib+'libgbm.so.1').read(),b'original-gbm')
                self.assertEqual(archive.extractfile(lib+'libEGL.so.1.1.0').read(),b'original-egl')
                self.assertEqual(archive.getmember(lib+'dri/termuxva_drv_video.so').linkname,'../libgallium-27.0.0-devel.so')
            if patched:
                self.assertTrue(metadata['zinkEglKgsl'])
                self.assertEqual(metadata['galliumSha256'],hashlib.sha256(binary).hexdigest())
                self.assertEqual((assets/'upstream/codex-graphics/mesa-kgsl-kms.patch').read_bytes(),prepare.KGSL_KMS_PATCH.read_bytes())
            else:
                self.assertNotIn('zinkEglKgsl',metadata)

    def test_patched_bundle_retains_egl_gbm_and_va_layout(self): self.repack(True)
    def test_original_bundle_does_not_admit_combined_profile(self): self.repack(False)
    def test_rejects_unpatched_or_wrong_architecture_gallium(self):
        with tempfile.TemporaryDirectory() as temp:
            file = Path(temp)/'gallium.so'
            for data in (b'unpatched',b'\x7fELF\x02\x01'+bytes(58)):
                file.write_bytes(data)
                with self.assertRaisesRegex(ValueError,'patched ARM64'): prepare.gallium_input(file)

    def test_rejects_unreviewed_gallium_even_with_patch_marker(self):
        with tempfile.TemporaryDirectory() as temp:
            data = bytearray(64); data[:6] = b'\x7fELF\x02\x01'; struct.pack_into('<H',data,18,183)
            data += b'Demo: KGSL screen without KMS handles __vaDriverInit_1_22'
            file = Path(temp)/'gallium.so'; file.write_bytes(data)
            with self.assertRaisesRegex(ValueError,'Unreviewed KGSL Gallium'): prepare.gallium_input(file)


if __name__ == '__main__': unittest.main()
