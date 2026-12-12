"""Prepare the pinned Debian/Android video inputs on a fresh Linux builder."""
import argparse
import json
from pathlib import Path
import subprocess
from urllib.request import Request, urlopen
import prepare

TAG = 'mesa-27.0.0-devel-20261129-r1'

def checkout(path, repo, revision, paths):
    path.mkdir(parents=True,exist_ok=True)
    def git(*args):subprocess.run(['git','-C',path,*args],check=True)
    url='https://github.com/lfdevs/'+repo+'.git'
    if not (path/'.git').exists():
        git('init','-q');git('remote','add','origin',url)
    current=subprocess.check_output(['git','-C',path,'remote','get-url','origin'],text=True).strip()
    if current!=url:raise ValueError('Unexpected video source remote')
    git('config','remote.origin.promisor','true');git('config','remote.origin.partialclonefilter','blob:none')
    git('fetch','--depth','1','--filter=blob:none','origin',revision)
    # Only the source and notice files read by prepare.py need working copies.
    git('update-ref','HEAD',revision)
    git('checkout',revision,'--',*paths)

def download(url,path,digest,bound):
    if path.exists() and prepare.sha(path)==digest:return
    tmp=path.with_suffix('.partial')
    with urlopen(Request(url,headers={'User-Agent':'Codex-Android-video'}),timeout=120) as src,tmp.open('wb') as dst:
        size=0
        while block:=src.read(1024**2):
            size+=len(block)
            if size>bound:raise ValueError('Oversized media build input')
            dst.write(block)
    if prepare.sha(tmp)!=digest:raise ValueError('Unverified media build input')
    tmp.replace(path)

def main():
    p=argparse.ArgumentParser(description=__doc__)
    for key in ('sdk','cache','output'):p.add_argument('--'+key,type=Path,required=True)
    p.add_argument('--va-gallium',type=Path,help='Optional rebuilt KGSL KMS Mesa 27 Gallium; keeps the pinned release input')
    args=p.parse_args();args.cache.mkdir(parents=True,exist_ok=True)
    args.upstream=args.cache/'source';args.mesa_source=args.cache/'mesa-src'
    checkout(args.upstream,'termux-va',prepare.DAEMON_COMMIT,['LICENSE','common','daemon','tools','scripts'])
    checkout(args.mesa_source,'mesa-for-android-container',prepare.MESA_COMMIT,['licenses','docs/license.rst','src/gallium/frontends/va/tva_protocol.h'])
    args.mesa=args.cache/'mesa.tar.gz';args.egl_deb=args.cache/'libegl1.deb'
    with urlopen(Request('https://api.github.com/repos/lfdevs/mesa-for-android-container/releases/tags/'+TAG,
                   headers={'User-Agent':'Codex-Android-video'}),timeout=30) as src:
        release=json.load(src)
    asset,=[a for a in release['assets'] if a.get('digest')=='sha256:'+prepare.MESA_SHA]
    url=asset['browser_download_url']
    if not url.startswith('https://github.com/lfdevs/mesa-for-android-container/releases/download/'):raise ValueError(url)
    download(url,args.mesa,prepare.MESA_SHA,32*1024**2)
    download('https://deb.debian.org/debian/pool/main/libg/libglvnd/libegl1_1.7.0-1+b2_arm64.deb',
             args.egl_deb,prepare.EGL_SHA,2*1024**2)
    prepare.prepare(args)

if __name__=='__main__':main()
