"""Stage verified optional Linux drivers in the debug Demo's private rootfs. No system install."""
import argparse,base64,hashlib,io,json,subprocess,tarfile,zipfile
from pathlib import Path
from struct import unpack_from
HASHES={
    "banners":"a352a46bb579bd9329f308ace826148168d1158af3e22ef8bfb92d6362130d1e",
    "dd":"71cccd8f632145898323605179d0b15f52c3fb04dd31a59a1d7fb15eb4680bc8",
    "mesa":"79e1aaf5a49e204fae68a5c87c76248701ba723f4349bda87d310f456c5705cf",
}
def main():
    p=argparse.ArgumentParser()
    p.add_argument("serial")
    p.add_argument("driver",choices=HASHES)
    p.add_argument("source",type=Path)
    p.add_argument("--adb",default="adb")
    a=p.parse_args()
    pkg="com.ai.codex.vapreview"
    raw=a.source.read_bytes()
    if hashlib.sha256(raw).hexdigest()!=HASHES[a.driver]:raise ValueError("Unexpected driver SHA-256")
    base="/opt/bench-alt/"
    lib="usr/lib/aarch64-linux-gnu/"
    data={}
    if a.driver=="mesa":
        with tarfile.open(fileobj=io.BytesIO(raw)) as t:
            for item in t:
                path=item.name.removeprefix("./")
                if not item.isfile() or not path.startswith(lib) or '..' in path.split('/'):continue
                if ".so" in path:data[path]=t.extractfile(item).read()
        for name,target in [("libEGL_mesa.so.0","libEGL_mesa.so.0.0.0"),("libgbm.so.1","libgbm.so.1.0.0"),
                            ("libGLX_mesa.so.0","libGLX_mesa.so.0.0.0"),("dri/kgsl_dri.so","dri/libdril_dri.so"),
                            ("dri/termuxva_drv_video.so","libgallium-27.0.0-devel.so")]:
            data[lib+name]=data[lib+target]
        data["egl-vendor.json"]=json.dumps({"file_format_version":"1.0.0","ICD":{"library_path":base+lib+"libEGL_mesa.so.0"}}).encode()
        # Keep the packaged EGL dispatcher, change the vendor only.
        for f in ['libEGL.so.1','libEGL.so.1.1.0']:
            data[lib+f]=None
        dst=lib+"libvulkan_freedreno.so"
        icd="usr/share/vulkan/icd.d/freedreno_icd.aarch64.json"
    else:
        dst=a.driver+'.so'
        with zipfile.ZipFile(io.BytesIO(raw)) as z:
            data[dst]=z.read(('linux/' if a.driver=='dd' else '')+'libvulkan_freedreno.so')
        wl=a.source.with_name('libwayland-client.so.0').read_bytes()
        if hashlib.sha256(wl).hexdigest()!='818b9074f5c800ad9b91f6efb4f689ea7e1b2760faad991ddfecfd4de3c40071':
            raise ValueError('Expected libwayland-client0 1.26.0-1~bpo13+1 arm64')
        data['libwayland-client.so.0']=wl
        if a.driver=='dd':
            keys=a.source.with_name('libxcb-keysyms.so.1').read_bytes()
            if hashlib.sha256(keys).hexdigest()!='c0e82ddae5dfe17eadcb26c355714f65e38214b95cac25c2dee3caff1401c157':
                raise ValueError('Expected libxcb-keysyms1 0.4.1-1 arm64')
            data['libxcb-keysyms.so.1']=keys
        icd='turnip.json'
    b=data[dst]
    if b[:6]!=b'\x7fELF\x02\x01' or unpack_from('<H',b,18)[0]!=183 or b'libc.so.6' not in b:raise ValueError('Wrong architecture or ABI')
    data[icd]=json.dumps({"file_format_version":"1.0.1","ICD":{"library_path":base+dst,"library_arch":"64","api_version":"1.4.0"}}).encode()
    adb=[a.adb,"-s",a.serial,"shell","-T"]
    path='files/player-runtime-v1/opt/bench-alt'
    subprocess.run(adb+['run-as '+pkg+' mkdir -p '+path],check=True)
    buf=io.BytesIO()
    with tarfile.open(fileobj=buf,mode="w:gz",format=tarfile.USTAR_FORMAT) as t:
        for name,body in data.items():
            if not body:continue
            m=tarfile.TarInfo(name);m.mode=0o600;m.size=len(body)
            t.addfile(m,io.BytesIO(body))
    subprocess.run(adb+['base64 -d | run-as '+pkg+' tar -xzf - -C '+path],input=base64.encodebytes(buf.getvalue()),check=True)
    if a.driver=="mesa":
        for f in ('libEGL.so.1','libEGL.so.1.1.0'):
            subprocess.run(adb+['run-as '+pkg+' cp -L files/mesa-1cd694e893a59aa7/'+lib+f+' '+path+'/'+lib+f],check=True)
    result=subprocess.check_output(adb+['run-as '+pkg+' sha256sum '+path+'/'+dst]).decode().split()[0]
    if result!=hashlib.sha256(b).hexdigest():raise ValueError('On-phone file mismatch')
    print(a.driver,result)
if __name__=='__main__':main()
