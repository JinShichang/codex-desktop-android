"""Build the standalone phone demo on Linux with the existing Codex SDK/JNI inputs."""
import argparse
import gzip
import hashlib
import io
import json
import os
from pathlib import Path
import shutil
import struct
import subprocess
import sys
import tarfile

DEMO = Path(__file__).resolve().parent
REPO = DEMO.parents[1]
DAEMON_COMMIT = '8b3bb8dc87c6f018817da731d5642c644a13d39d'
MESA_SHA = '138fe238957512eeeffaff09035190462cf23cc65f6185bd50b0a5005dac9370'
MESA_COMMIT = '406c855703729224ee9eb2cbe9334f687167f99d'
EGL_SHA = 'b663ad1777df7ed8e320f897bbf678c2baef67f5458fe4a43195ac9b444c7afb'
UI_STYLES = {
    'ui-base.css': ('webview/assets/c151bc2552a4.css', '4ff258a910eb1969446ed36d4de8e1359cb0cae903a6939f5732e2d46e1fc902'),
    'ui-composer.css': ('webview/assets/async/0824b96342a4.css', 'ef81dc4a3eb57e46a227530393c6d5e1177001762c1abcf232e1a54eb60f85c7'),
}


def prepare_ui_styles(source, assets):
    """Read only pinned CSS members; never load production JavaScript or user state."""
    manifest = dict(frontendVersion='26.1209.22210' if source else None,
                    source='verified frontend styles' if source else 'self-contained fixture styles', files=[])
    for target, (name, expected) in UI_STYLES.items():
        if source:
            if source.is_dir():
                data = (source/name).read_bytes()
            else:
                with source.open('rb') as stream:
                    _, header_size, _, json_size = struct.unpack('<IIII', stream.read(16))
                    if not 0 < json_size < header_size < 32*1024*1024:
                        raise ValueError('Unexpected UI ASAR header')
                    member = json.loads(stream.read(json_size))
                    for part in name.split('/'): member = member['files'][part]
                    size, offset = member['size'], int(member['offset'])
                    if not 0 < size < 4*1024*1024 or offset < 0 or 8+header_size+offset+size > source.stat().st_size:
                        raise ValueError('Unexpected UI style member')
                    stream.seek(8+header_size+offset)
                    data = stream.read(size)
            if hashlib.sha256(data).hexdigest() != expected:
                raise ValueError('Unexpected frontend CSS: '+name)
        else:
            data = b'/* Optional verified frontend CSS was not supplied. */\n'
        (assets/target).write_bytes(data)
        manifest['files'].append(dict(asset=target,member=name if source else None,
                                     sha256=hashlib.sha256(data).hexdigest(),bytes=len(data)))
    (assets/'ui-source.json').write_text(json.dumps(manifest))


def sha(path):
    with path.open('rb') as source:
        return hashlib.file_digest(source, 'sha256').hexdigest()


def pack_desktop(out):
    """Pack the demo's own Electron entry point using standard ASAR Pickle framing."""
    entries, payload = {}, bytearray()
    for name in ('package.json', 'main.cjs', 'picker-main.cjs', 'picker-preload.cjs'):
        data = (DEMO/'desktop'/name).read_bytes()
        digest = hashlib.sha256(data).hexdigest()
        entries[name] = dict(size=len(data), offset=str(len(payload)),
                             integrity=dict(algorithm='SHA256',hash=digest,blockSize=4194304,blocks=[digest]))
        payload.extend(data)
    header = json.dumps({'files': entries}, separators=(',', ':')).encode()
    size = (len(header) + 4 + 3) & ~3
    out.write_bytes(struct.pack('<IIII',4,size+4,size,len(header)) + header +
                    bytes(size-4-len(header)) + payload)


def prepare(args):
    if sha(args.mesa) != MESA_SHA or sha(args.egl_deb) != EGL_SHA:
        raise ValueError('Unexpected Debian trixie Mesa/EGL input')
    patched = None
    if args.va_gallium:
        patched = args.va_gallium.read_bytes()
        if (patched[:6] != b'\x7fELF\x02\x01' or len(patched) < 64 or
                struct.unpack_from('<H',patched,18)[0] != 183 or
                b'Demo: KGSL screen without KMS handles' not in patched or
                b'__vaDriverInit_' not in patched):
            raise ValueError('Expected patched ARM64 Mesa 27 with VA frontend')
    def git(*command):
        return subprocess.check_output(['git', '-c', 'safe.directory=' + str(args.upstream),
                                        '-C', args.upstream, *command])
    if git('rev-parse', 'HEAD').decode().strip() != DAEMON_COMMIT:
        raise ValueError('Unexpected termux-va source revision')
    inputs = args.work / 'inputs'
    # Lorie generates Java/resources in its own project tree using the host app ID.
    # A separate project tree keeps both APKs independently rebuildable.
    for module in ('lorie', 'shell-loader/stub'):
        shutil.copytree(REPO/'vendor/termux-x11'/module,inputs/'vendor'/module,dirs_exist_ok=True,
                        ignore=shutil.ignore_patterns('build','.gradle','cpp','.cxx'))
    assets = inputs / 'assets'
    assets.mkdir(parents=True,exist_ok=True)
    prepare_ui_styles(args.ui_asar, assets)
    prefix = args.zink
    if prefix.name != 'mesa-26.2.2-codex5' or not (prefix/'lib/libvulkan_freedreno.so').is_file():
        raise ValueError('Expected Codex Mesa 26.2.2 bundle')
    zink = assets/'zink.tgz'
    members=[]
    with zink.open('wb') as raw, gzip.GzipFile(filename='',mode='wb',fileobj=raw,mtime=0) as gz, \
            tarfile.open(fileobj=gz,mode='w|',format=tarfile.USTAR_FORMAT) as bundle:
        root=tarfile.TarInfo('.')
        root.type,root.mode=tarfile.DIRTYPE,0o755
        members.append(root)
        bundle.addfile(root)
        for sub in ('lib','share'):
            for path in [prefix/sub,*sorted((prefix/sub).rglob('*'))]:
                item=bundle.gettarinfo(str(path),str(path.relative_to(prefix)))
                if not (item.isfile() or item.isdir() or item.issym()):
                    raise ValueError('Unexpected Zink member '+item.name)
                item.uid=item.gid=item.mtime=0
                item.uname=item.gname=''
                members.append(item)
                if item.isfile():
                    with path.open('rb') as src:bundle.addfile(item,src)
                else:bundle.addfile(item)
    with gzip.open(zink) as src:
        limit=sum(map(len,iter(lambda:src.read(1048576),b'')))
    (assets/'zink.json').write_text(json.dumps(dict(sha256=sha(zink),compressedBytes=zink.stat().st_size,
        payloadBytes=sum(m.size for m in members if m.isfile()),maxTarBytes=limit,members=len(members))))
    folder_src=DEMO/'demo/src/main/res'
    folder_notice=assets/'upstream/twig-folders/source'
    folder_notice.mkdir(parents=True,exist_ok=True)
    for vector in (folder_src/'drawable').glob('twig_folder*.xml'):
        shutil.copyfile(vector,folder_notice/vector.name.replace('twig_folder','ic_folder'))
    shutil.copyfile(folder_src/'values/twig_folder_colors.xml',folder_notice/'colors.xml')
    notice = assets / 'upstream/termux-va'
    native = inputs / 'jni/arm64-v8a'
    notice.mkdir(parents=True, exist_ok=True)
    native.mkdir(parents=True, exist_ok=True)
    if patched:
        patch_notice = assets/'upstream/demo-graphics'
        patch_notice.mkdir(parents=True,exist_ok=True)
        for name in ('mesa-kgsl-kms.patch','x11-fd-copy.patch','README.md'):
            shutil.copyfile(DEMO/'native'/name,patch_notice/name)
        (patch_notice/'gallium.sha256').write_text(sha(args.va_gallium)+'\n')
    # Build from the pinned Git objects, including the corresponding source in the demo.
    for name in ['LICENSE', 'common/tva_protocol.h', 'daemon/termux-va.c', 'tools/tva-probe.c', 'scripts/build-ndk.sh']:
        target = notice / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(git('show', DAEMON_COMMIT + ':' + name))
    mesa_notices = assets/'upstream/mesa'
    catalog = subprocess.check_output(['git','-c','safe.directory='+str(args.mesa_source),'-C',args.mesa_source,
        'ls-tree','-r',MESA_COMMIT,'--','licenses','docs/license.rst','src/gallium/frontends/va/tva_protocol.h'],text=True)
    for row in catalog.splitlines():
        meta,name=row.split('\t',1)
        data=(args.mesa_source/name).read_bytes()
        if hashlib.sha1(b'blob '+str(len(data)).encode()+b'\0'+data).hexdigest()!=meta.split()[2]:
            raise ValueError('Unverified Mesa source: '+name)
        if name.endswith('/tva_protocol.h'):
            if data!=(notice/'common/tva_protocol.h').read_bytes():raise ValueError('Mismatched decoder protocol')
        else:
            dest=mesa_notices/name; dest.parent.mkdir(parents=True,exist_ok=True); dest.write_bytes(data)
    for src,dest in [('vendor/termux-x11/LICENSE','termux-x11-license'),('vendor/proot/COPYING','proot-license'),
                     ('THIRD_PARTY_NOTICES.md','runtime-notices.md')]:
        shutil.copyfile(REPO/src,assets/'upstream'/dest)
    cc = args.sdk / 'ndk/29.0.14206865/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android29-clang'
    for program, source, libs in [('termux-va', 'daemon/termux-va.c', ['-lmediandk','-llog','-landroid']),
                                  ('tva-probe', 'tools/tva-probe.c', [])]:
        subprocess.run([cc, '-O2', '-std=c11', '-I', notice/'common', '-Wl,-z,max-page-size=16384',
                        notice/source, '-o', native/('lib'+program+'.so'), *libs], check=True)
    for name in ('libproot.so', 'libproot-loader.so', 'libproot-loader32.so', 'libtalloc.so', 'libandroid-shmem.so'):
        shutil.copyfile(args.runtime_jni / 'arm64-v8a' / name, native / name)
    # The upstream GNU tar is not the POSIX image format accepted on Android.
    driver = assets/'driver.tgz'
    with tarfile.open(args.mesa) as archive, driver.open('wb') as output, \
            gzip.GzipFile(filename='',fileobj=output,mode='wb',mtime=0,compresslevel=6) as gz, \
            tarfile.open(fileobj=gz,mode='w|',format=tarfile.USTAR_FORMAT) as bundle:
        trees = ('usr/lib/aarch64-linux-gnu','usr/share/drirc.d','usr/share/vulkan/icd.d')
        entries = []
        patched_members = 0
        for original in archive:
            name = original.name.removeprefix('./')
            if name != '.' and not any(name == t or name.startswith(t+'/') or t.startswith(name+'/') for t in trees):
                continue
            if not (original.isdir() or original.isfile() or original.issym()):
                raise ValueError('Unsupported driver archive entry: '+name)
            member = tarfile.TarInfo(name)
            member.mode,member.type,member.size,member.linkname = original.mode,original.type,original.size,original.linkname
            entries.append(member)
            body=archive.extractfile(original) if original.isfile() else None
            if patched and name=='usr/lib/aarch64-linux-gnu/libgallium-27.0.0-devel.so':
                if not original.isfile():raise ValueError('Unexpected Gallium entry')
                member.size=len(patched);body=io.BytesIO(patched);patched_members+=1
            if name=='usr/share/vulkan/icd.d/freedreno_icd.aarch64.json':
                descriptor=json.load(body)
                if descriptor['ICD']['library_path']!='/usr/lib/aarch64-linux-gnu/libvulkan_freedreno.so':
                    raise ValueError('Unexpected Turnip library path')
                descriptor['ICD']['library_path']='/opt/termux-va'+descriptor['ICD']['library_path']
                content=json.dumps(descriptor).encode();member.size=len(content);body=io.BytesIO(content)
            bundle.addfile(member,body)
        # The Codex image has libGLdispatch and GLES, but lacks the EGL dispatch library.
        with tarfile.open(fileobj=io.BytesIO(subprocess.check_output(['dpkg-deb','--fsys-tarfile',args.egl_deb]))) as deb:
            for path in ('usr/lib/aarch64-linux-gnu/libEGL.so.1','usr/lib/aarch64-linux-gnu/libEGL.so.1.1.0'):
                original=deb.getmember('./'+path)
                member=tarfile.TarInfo(path)
                member.mode,member.type,member.size,member.linkname=original.mode,original.type,original.size,original.linkname
                bundle.addfile(member,deb.extractfile(original) if member.isfile() else None);entries.append(member)
            copyright=deb.getmember('./usr/share/doc/libegl1/copyright')
            if copyright.isfile():(assets/'upstream/libegl1-copyright').write_bytes(deb.extractfile(copyright).read())
        vendor=json.dumps({'file_format_version':'1.0.0','ICD':{'library_path':'/opt/termux-va/usr/lib/aarch64-linux-gnu/libEGL_mesa.so.0'}}).encode()
        member=tarfile.TarInfo('egl-vendor.json');member.size=len(vendor);member.mode=0o644
        bundle.addfile(member,io.BytesIO(vendor));entries.append(member)
    if not any(m.name.endswith('/termuxva_drv_video.so') and m.issym() for m in entries):
        raise ValueError('Missing termuxva VA driver')
    if patched and patched_members!=1:
        raise ValueError('Patched Gallium must replace exactly one VA bundle member')
    spec = dict(sha256=sha(driver),compressedBytes=driver.stat().st_size,
                payloadBytes=sum(m.size for m in entries if m.isfile()),members=len(entries))
    with gzip.open(driver) as raw:
        spec['maxTarBytes'] = sum(len(block) for block in iter(lambda: raw.read(1024*1024), b''))
    (assets/'driver.json').write_text(json.dumps(spec))
    pack_desktop(assets/'preview.asar')
    (assets/'upstream/sources.txt').write_text('Termux:VA (GPL-3.0) https://github.com/lfdevs/termux-va/commit/'+DAEMON_COMMIT+
        '\nMesa for Android Container https://github.com/lfdevs/mesa-for-android-container/commit/'+MESA_COMMIT+
        '\nDebian Trixie ARM64 release archive SHA-256 '+MESA_SHA+
        '\nDebian libegl1 1.7.0-1+b2 ARM64 SHA-256 '+EGL_SHA+'\n')
    for name in ('RootfsExtractor.java','ProotEnvironment.java'):
        dest = inputs / 'java/com/ai/codex/install' / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(REPO/'android/app/src/main/java/com/ai/codex/install'/name, dest)
    (assets/'engine.json').write_text(json.dumps(dict(
        sha256='1555e6ba46c72db961629c1a96da5da90dff1aa0a31f29eea4eb241ea2775130',
        compressedBytes=1166161293, payloadBytes=2925313503, maxTarBytes=2952181760, members=28175)))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for key in ['sdk','gradle','upstream','mesa','mesa-source','egl-deb','work','runtime-jni','x11-jni','output']:
        parser.add_argument('--'+key, type=Path, required=True)
    parser.add_argument('--offline', action='store_true')
    parser.add_argument('--zink',type=Path,default=Path(os.environ.get('CODEX_DEMO_ZINK','/opt/codex-gpu/mesa-26.2.2-codex5')))
    parser.add_argument('--va-gallium',type=Path,default=os.environ.get('CODEX_DEMO_VA_GALLIUM'),
                        help='Demo-only rebuilt Mesa 27 Gallium with KGSL KMS patch and VA frontend')
    parser.add_argument('--ui-asar',type=Path,default=os.environ.get('CODEX_DEMO_UI_ASAR'),
                        help='Optional pinned 26.1209.22210 webview ASAR: two CSS files only, no production JS')
    args = parser.parse_args()
    prepare(args)
    env = dict(os.environ, ANDROID_HOME=str(args.sdk), ANDROID_SDK_ROOT=str(args.sdk))
    subprocess.run([args.gradle, '-p', DEMO, '--project-cache-dir', args.work/'project-cache',
                    '-PdemoWork='+str(args.work), '-PcodexX11Jni='+str(args.x11_jni),
                    '--no-daemon', '--console=plain', '--max-workers=4',
                    *(['--offline'] if args.offline else []), ':demo:testDebugUnitTest', ':demo:assembleDebug'], check=True, env=env)
    artifact = args.work/'gradle/demo/outputs/apk/debug/demo-debug.apk'
    signer = args.sdk/'build-tools/36.0.0/apksigner'
    certs = subprocess.check_output([signer,'verify','--verbose','--print-certs',artifact],text=True)
    expected = os.environ.get('CODEX_SIGNING_CERT_SHA256')
    if expected and ('Signer #1 certificate SHA-256 digest: '+expected.lower()) not in certs:
        raise ValueError('Unexpected signer')
    subprocess.run([args.sdk/'build-tools/36.0.0/zipalign','-c','-P','16','4',artifact],check=True)
    args.output.mkdir(parents=True, exist_ok=True)
    out = args.output/'Codex-Video-Preview-Demo-debug.apk'
    shutil.copyfile(artifact,out)
    print(json.dumps(dict(file=str(out),bytes=out.stat().st_size,sha256=sha(out))),flush=True)


if __name__ == '__main__':
    main()
