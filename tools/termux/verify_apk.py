"""Verify APK runtime inventories and full/update payload separation."""
import argparse
import hashlib
import json
from pathlib import Path
import zipfile


def digest(archive, name):
    with archive.open(name) as stream:
        return hashlib.file_digest(stream,'sha256').hexdigest()


def verify(path, full=False, hotfix_base=None):
    if hotfix_base:
        if full: raise ValueError('A hotfix cannot be a full APK')
        verify(hotfix_base, full=True)
    with zipfile.ZipFile(path) as archive:
        names=archive.namelist()
        if len(names)!=len(set(names)): raise ValueError('Duplicate APK entries')
        retired=('assets/codex-executor','assets/gnu-engine/','assets/bionic-python/',
                 'assets/codex-python-runtime.json','lib/arm64-v8a/libcodex_')
        if any(name.startswith(retired) for name in names): raise ValueError('Retired executor payload in APK')
        manifest=json.loads(archive.read('assets/termux-runtime/manifest.json'))
        lock=archive.read('assets/termux-runtime/packages.lock.json')
        payload='assets/termux-runtime/runtime.tgz'
        if (manifest.get('schema')!='codex.termux.runtime.v1' or manifest.get('architecture')!='aarch64'
                or hashlib.sha256(lock).hexdigest()!=manifest['packageLockSha256']
                or (not hotfix_base and (archive.getinfo(payload).file_size!=manifest['archiveBytes']
                    or digest(archive,payload)!=manifest['archiveSha256']))):
            raise ValueError('Termux payload differs from its manifest/lock')
        expected=Path(__file__).resolve().parents[2]/'runtime/termux/packages.lock.json'
        if lock!=expected.read_bytes(): raise ValueError('APK Termux packages differ from source lock')
        descriptor=json.loads(archive.read('assets/desktop-client/manifest.json'))
        if descriptor.get('schema')!='codex.desktop.payload.v1' or descriptor.get('architecture')!='arm64':
            raise ValueError('Unsupported desktop payload')
        required=('assets/codex-tools/termux-cli-bridge.py','assets/codex-tools/codex-session.sh',
            'lib/arm64-v8a/libproot.so','lib/arm64-v8a/libXlorie.so',
            'lib/arm64-v8a/libcodex-termux.so', 'lib/arm64-v8a/libtermux-va.so','lib/arm64-v8a/libtva-probe.so',
            'assets/codex-tools/terminal.py','assets/codex-tools/codex-file-picker.cjs',
            'assets/upstream/twig-folders/LICENSE','assets/stock-apt-v4.json')
        driver=json.loads(archive.read('assets/termux-va/driver.json'))
        if digest(archive,'assets/termux-va/driver.tgz')!=driver['sha256']:raise ValueError('Video driver binding differs')
        for name in required:
            if name not in names: raise ValueError('Missing APK entry: '+name)
        image='assets/phone-runtime/codex-phone-rootfs.tgz'
        desktop='assets/desktop-client/client.tgz'
        if hotfix_base:
            if any(entry in names for entry in (image, desktop, payload)):
                raise ValueError('Unexpected runtime payload in hotfix')
            with zipfile.ZipFile(hotfix_base) as base:
                for entry in ('assets/termux-runtime/manifest.json','assets/termux-runtime/packages.lock.json',
                              'assets/desktop-client/manifest.json','assets/phone-runtime/release.json',
                              'assets/phone-runtime/inventory.json','assets/termux-va/driver.json'):
                    if digest(archive,entry)!=digest(base,entry):
                        raise ValueError('Hotfix runtime differs from base: '+entry)
        elif full:
            release=json.loads(archive.read('assets/phone-runtime/release.json'))
            inventory='assets/phone-runtime/inventory.json'
            if (release['clientPayload']!=descriptor or release['accountIncluded'] or release['keyringIncluded']
                    or digest(archive,inventory)!=release['inventorySha256']
                    or archive.getinfo(image).file_size!=release['spec']['compressedBytes']
                    or digest(archive,image)!=release['spec']['sha256'] or desktop in names):
                raise ValueError('Full image binding differs or desktop is duplicated')
        else:
            if image in names: raise ValueError('Update APK unexpectedly contains a complete Debian image')
            if (archive.getinfo(desktop).file_size!=descriptor['compressedBytes']
                    or digest(archive,desktop)!=descriptor['sha256']):
                raise ValueError('Desktop update differs from its descriptor')
    return {'apk':str(path),'full':full,'backend':manifest['codexVersion'],'desktop':descriptor['version']}


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk',type=Path)
    parser.add_argument('--full',action='store_true')
    parser.add_argument('--hotfix-base',type=Path)
    args=parser.parse_args()
    print(json.dumps(verify(args.apk,args.full,args.hotfix_base)))
