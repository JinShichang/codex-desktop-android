"""Run one or more graphics tests on an unlocked phone with the debug Demo installed."""
import argparse,json,re,subprocess,time
from pathlib import Path

PACKAGE='com.ai.codex.vapreview'
def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('serial')
    parser.add_argument('out',type=Path)
    parser.add_argument('profiles',nargs='+',choices=['va','zink','turnip27','split','fence-off','alt','alt-turnip','zink-raster','va-cpu','video-va','video-split','egl','video-egl','egl-copy','egl-no-prewarm','egl-copy-fast','egl-steady','egl-copy-steady','va-ui','egl-ui'])
    parser.add_argument('--adb',default='adb')
    parser.add_argument('--screenshots',action='store_true',help='Capture only the foreground Demo after the scroll phase')
    args=parser.parse_args()
    args.out.mkdir(parents=True,exist_ok=True)
    def shell(script,check=True):
        return subprocess.run([args.adb,'-s',args.serial,'shell',script],capture_output=True,encoding='utf8',errors='replace',check=check,timeout=15).stdout.strip()
    def app(cmd):return shell('run-as '+PACKAGE+' '+cmd,False)
    failures=[]
    for i,profile in enumerate(args.profiles):
        folder=args.out/('%02d-'%i+profile)
        folder.mkdir(exist_ok=False)
        print('Starting',profile,flush=True)
        shell('am force-stop '+PACKAGE)
        video=profile.startswith('video-')
        stats='files/session/'+('playback.json' if video else 'bench.json')
        old=app('cat '+stats)
        shell('echo '+profile+' | run-as '+PACKAGE+' tee files/bench-next')
        shell('am start -W -n '+PACKAGE+'/.PickerActivity')
        start=time.monotonic()
        previous=''
        complete=False
        while time.monotonic()-start<(140 if profile.endswith('-ui') else 85):
            time.sleep(2)
            raw=app('cat '+stats)
            if raw and raw!=old and raw!=previous:
                try:r=json.loads(raw)
                except ValueError:continue
                if not video and r.get('profile')!=profile:continue
                previous=raw
                (folder/'result.json').write_text(raw,encoding='utf8')
                if args.screenshots and not video and r.get('results') and r['results'][-1]['mode']=='scroll' and not (folder/'scroll.png').exists():
                    if PACKAGE not in shell('dumpsys window | grep mCurrentFocus',False):
                        raise RuntimeError('Demo is no longer in front')
                    shot=subprocess.check_output([args.adb,'-s',args.serial,'exec-out','screencap','-p'],timeout=15)
                    (folder/'scroll.png').write_bytes(shot)
                if not (folder/'memory.txt').exists() and time.monotonic()-start>10:
                    # Include both Electron instances, X11 and helper processes. PSS
                    # is only comparable between runs on the same unlocked device.
                    memory=app(r"""sh -c 'for pid in $(ps -U "$(id -u)" -o PID=); do
                        awk "/^Pss:/ {print FILENAME, \$2}" "/proc/$pid/smaps_rollup" 2>/dev/null
                    done'""")
                    if memory:(folder/'memory.txt').write_text(memory,encoding='utf8')
                if not (folder/'graphics.txt').exists():
                    log=app('cat files/session/desktop.log')
                    gpu=re.findall(r'\[(\d+):\d+:.*?gpu-process',log)
                    if gpu:
                        maps=app('cat '+' '.join('/proc/'+pid+'/maps' for pid in set(gpu)))
                        libs=sorted({line.split()[-1] for line in maps.splitlines() if any(s in line for s in
                            ('libgallium','libvulkan','libEGL','/kgsl','/bench-alt','drv_video','libtva_'))})
                        if libs:(folder/'graphics.txt').write_text('\n'.join(libs),encoding='utf8')
                if video:
                    if r['frames'].get('ended') or r['frames'].get('error'):
                        complete=bool(r['frames'].get('ended') and not r['frames'].get('error'))
                        print(profile,r['frames'],r.get('media',{}).get('kVideoDecoderName'),flush=True)
                        break
                elif r['results']:
                    print(profile,r['results'][-1],flush=True)
                else:print(profile,r.get('renderer'),r.get('size'),r['features'].get('gpu_compositing'),flush=True)
                if r.get('complete'):
                    complete=True
                    print('Actual renderer',r.get('renderer'),r.get('webgl'),r['features'].get('gpu_compositing'),flush=True)
                    break
            if time.monotonic()-start>6 and app('cat files/session/error.txt'):break
            focus=shell('dumpsys window | grep mCurrentFocus',False)
            if focus and PACKAGE not in focus:raise RuntimeError('Demo is no longer in front')
            if time.monotonic()-start>13 and 'PickerActivity' in focus:break
        for name in ['desktop.log','gpu-info.json','proot-mode.txt','error.txt','android-egl.txt','android-clock.json']+(['termux-va.log','display.json','bench.json'] if video else []):
            data=app(('cat ' if name in ('desktop.log','gpu-info.json') else 'tail -100 ')+'files/session/'+name)
            if data:(folder/name).write_text(data,encoding='utf8')
        lines=[]
        for process in (PACKAGE,PACKAGE+':engine'):
            pid=shell('pidof '+process,False)
            if pid.isdecimal():
                lines.extend(shell('logcat -d -v epoch -t 18000 --pid='+pid+' -s LorieNative:I gles-renderer:I',False).splitlines())
        if lines:
            (folder/'x11.log').write_text('\n'.join(sorted(l for l in lines if 'frames in' in l or 'DEMO_FD_COPY' in l or 'DEMO_X11_TIMING' in l)),encoding='utf8')
        if not previous:print('No result:',app('cat files/session/error.txt'),app('tail -5 files/session/desktop.log'),flush=True)
        if not complete:failures.append(profile)
        if PACKAGE not in shell('dumpsys window | grep mCurrentFocus',False):
            raise RuntimeError('Demo is no longer in front')
        shell('am force-stop '+PACKAGE)
        time.sleep(1)
    if failures:raise SystemExit('Incomplete profiles: '+', '.join(failures))
if __name__=='__main__':main()
