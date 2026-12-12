"""Launch the demo app with the same Linux Chromium binary as the Codex phone build."""
import os
from pathlib import Path
import re
import subprocess
import sys
import time

DESKTOP = '/usr/lib/chatgpt/ChatGPT'
SESSION = Path('/preview')
DRIVER = '/opt/termux-va/usr/lib/aarch64-linux-gnu'
ZINK = '/opt/codex-gpu/mesa-26.2.2-codex5'
PROFILES = ('va','fence-off','zink','turnip27','split','alt','alt-turnip','zink-raster','va-cpu','egl','egl-copy','egl-no-prewarm','egl-copy-fast','egl-steady','egl-copy-steady','va-ui','egl-ui')


def launch_args(filename, mode):
    bench=mode=='bench'
    if not ((bench and filename in PROFILES) or (mode=='picker' and filename=='-') or
            (mode in ('va','baseline') and re.fullmatch(r'input\.[a-z0-9]{1,8}',filename))):
        raise ValueError('无效的视频选择')
    if mode not in ('picker','bench') and not (Path('/media-input')/filename).is_file():
        raise FileNotFoundError('所选视频已不可用')
    args = [DESKTOP, '--no-sandbox', '--no-zygote', '--ozone-platform=x11',
            '--enable-logging=stderr','--password-store=basic','--autoplay-policy=no-user-gesture-required',
            '--user-data-dir=/tmp/home/preview-profile']
    env = dict(os.environ,PREVIEW_MEDIA=filename,PREVIEW_MODE=mode,PULSE_SERVER='unix:/tmp/preview-pulse')
    if mode=='picker':
        try:density=float(os.environ.get('PICKER_DENSITY','1'))
        except ValueError:density=1
        args.append('--force-device-scale-factor='+str(min(4,max(1,density))))
    if bench:args.append('--force-device-scale-factor=1.5')
    split=bench and filename=='split'
    if split or (bench and filename in ('zink','turnip27','alt-turnip','zink-raster')):
        icd=ZINK+'/share/vulkan/icd.d/freedreno_icd.aarch64.json'
        if filename=='turnip27':icd='/opt/termux-va/usr/share/vulkan/icd.d/freedreno_icd.aarch64.json'
        if filename=='alt-turnip':icd='/opt/bench-alt/turnip.json'
        if not Path(icd).is_file():raise FileNotFoundError('缺少测试驱动 '+icd)
        env.update(LD_LIBRARY_PATH=ZINK+'/lib', VK_DRIVER_FILES=icd,
                   GALLIUM_DRIVER='zink', MESA_LOADER_DRIVER_OVERRIDE='zink', TURNIP_KMD='kgsl')
        if filename=='alt-turnip':
            env.update(VK_LOADER_DEBUG='error,warn',LD_LIBRARY_PATH=ZINK+'/lib:/opt/bench-alt')
        if filename=='zink-raster':
            args+=['--enable-gpu-rasterization','--enable-gpu-compositing','--enable-zero-copy',
                   '--enable-native-gpu-memory-buffers','--ignore-gpu-blocklist']
        if split:
            env.update(LIBVA_DRIVER_NAME='termuxva', LIBVA_DRIVERS_PATH=DRIVER+'/dri',
                       TERMUX_VA_SOCKET='/tmp/termux-va/termux-va.sock',TERMUX_VA_BRIDGE='1',
                       TERMUX_VA_GPU_BACKEND='kgsl',LD_PRELOAD=DRIVER+'/libtva_drm_shim_wayland.so')
            args+=['--enable-features=VaapiVideoDecoder,VaapiVideoDecodeLinux,PlatformHEVCDecoderSupport,AcceleratedVideoDecoder,AcceleratedVideoDecodeLinuxGL',
                   '--disable-features=VaapiVideoMinResolutionForPerformance,PreferMappableSharedImage,AcceleratedVideoDecodeLinuxZeroCopyGL',
                   '--hardware-video-device-path=/dev/kgsl-3d0']
    elif mode == 'va' or bench:
        env.update(LD_LIBRARY_PATH=DRIVER, LD_PRELOAD=DRIVER+'/libtva_drm_shim_wayland.so',
                   __EGL_VENDOR_LIBRARY_FILENAMES='/opt/termux-va/egl-vendor.json',
                   LIBGL_DRIVERS_PATH=DRIVER+'/dri', LIBVA_DRIVERS_PATH=DRIVER+'/dri',
                   GBM_BACKENDS_PATH=DRIVER+'/gbm', LIBVA_DRIVER_NAME='termuxva',
                   MESA_LOADER_DRIVER_OVERRIDE='kgsl', TERMUX_VA_GPU_BACKEND='kgsl',
                   TERMUX_VA_BRIDGE='1', TERMUX_VA_X11_DRI3='1', TURNIP_KMD='kgsl',
                   TERMUX_VA_SOCKET='/tmp/termux-va/termux-va.sock',
                   VK_DRIVER_FILES='/opt/termux-va/usr/share/vulkan/icd.d/freedreno_icd.aarch64.json')
        if bench and filename=='fence-off':env['MESA_DRI3_DISABLE_PRESENT_WAIT_FENCE']='1'
        if (bench and filename in ('egl','egl-copy','egl-no-prewarm','egl-copy-fast','egl-steady','egl-copy-steady','egl-ui')) or (mode=='va' and os.environ.get('PREVIEW_VIDEO_PROFILE')=='egl'):
            icd=ZINK+'/share/vulkan/icd.d/freedreno_icd.aarch64.json'
            if not Path(icd).is_file():raise FileNotFoundError('缺少 Zink 测试驱动')
            env.update(LD_LIBRARY_PATH=ZINK+'/lib:'+DRIVER, GALLIUM_DRIVER='zink',
                       VK_DRIVER_FILES=icd,MESA_LOADER_DRIVER_OVERRIDE='zink')
            del env['__EGL_VENDOR_LIBRARY_FILENAMES'],env['LIBGL_DRIVERS_PATH']
        if bench and filename=='alt':
            if not Path('/opt/bench-alt/egl-vendor.json').is_file():raise FileNotFoundError('缺少对照驱动')
            env={k:v.replace('/opt/termux-va/','/opt/bench-alt/') for k,v in env.items()}
        direct=os.environ.get('PREVIEW_DIRECT_IMPORT')=='1'
        enable=['VaapiVideoDecoder','VaapiVideoDecodeLinux','PlatformHEVCDecoderSupport','AcceleratedVideoDecoder','AcceleratedVideoDecodeLinuxGL']
        disable=['VaapiVideoMinResolutionForPerformance','PreferMappableSharedImage']
        (enable if direct else disable).append('AcceleratedVideoDecodeLinuxZeroCopyGL')
        args += ['--use-gl=angle','--use-angle=gles-egl',
                 '--enable-gpu-rasterization' if direct and filename!='va-cpu' else '--disable-gpu-rasterization',
                 '--enable-features='+','.join(enable), '--disable-features='+','.join(disable),
                 '--enable-gpu-compositing','--enable-zero-copy','--enable-native-gpu-memory-buffers',
                 '--ignore-gpu-blocklist','--hardware-video-device-path=/dev/kgsl-3d0']
    else:
        env.update(LIBGL_ALWAYS_SOFTWARE='true',GALLIUM_DRIVER='llvmpipe')
        args += ['--disable-gpu','--disable-gpu-compositing','--disable-accelerated-video-decode']
    return args,env


def companion_args():
    args,env=launch_args('zink','bench')
    args[args.index('--user-data-dir=/tmp/home/preview-profile')]='--user-data-dir=/tmp/home/ui-profile'
    env['PREVIEW_COMPANION']='1'
    return args,env


def main():
    args,env=launch_args(*sys.argv[1:])
    ui=None
    dual=sys.argv[2]=='va' and os.environ.get('PREVIEW_VIDEO_PROFILE')=='dual'
    pulse=None if sys.argv[2] in ('picker','bench') else subprocess.Popen(['/usr/bin/pulseaudio','-n','--daemonize=no','--exit-idle-time=-1','-F','/preview/audio.pa'])
    try:
        if dual:
            ui_args,ui_env=companion_args()
            ui=subprocess.Popen(ui_args,env=ui_env)
            until=time.monotonic()+15
            while not (SESSION/'ui-ready').is_file():
                if ui.poll() is not None or time.monotonic()>until:
                    raise RuntimeError('Zink 界面未就绪')
                time.sleep(.1)
        result=subprocess.run(args,env=env).returncode
        error=SESSION/'error.txt'
        if not (SESSION/'ready').exists() and not error.exists():
            detail=('信号 '+str(-result)) if result<0 else ('退出码 '+str(result))
            error.write_text('Electron 在页面就绪前退出（'+detail+'）。')
        return result if result>=0 else 128-result
    finally:
        for child in (ui,pulse):
            if child is not None and child.poll() is None:
                child.terminate()
                try:child.wait(timeout=2)
                except subprocess.TimeoutExpired:child.kill();child.wait()


if __name__=='__main__':
    try:sys.exit(main())
    except (ValueError,OSError,RuntimeError) as error:
        (SESSION/'error.txt').write_text(str(error)[:512])
        sys.exit(1)
