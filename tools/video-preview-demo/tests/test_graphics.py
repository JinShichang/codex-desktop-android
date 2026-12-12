import os,sys,unittest
from pathlib import Path
from unittest.mock import patch
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'guest'))
import session

class GraphicsTests(unittest.TestCase):
    def test_rejects_arbitrary_profiles(self):
        for value in ['-','../input.mp4','input.mp4','--foo','va\n']:
            with self.assertRaises(ValueError):session.launch_args(value,'bench')
    @patch.object(Path,'is_file',return_value=True)
    @patch.dict(os.environ,{'PREVIEW_DIRECT_IMPORT':'1'},clear=True)
    def test_isolation(self,_):
        for name in session.PROFILES:
            args,env=session.launch_args(name,'bench')
            self.assertEqual(env['PREVIEW_MODE'],'bench')
            self.assertEqual('--force-device-scale-factor=1.5' in args,True)
            self.assertEqual('MESA_DRI3_DISABLE_PRESENT_WAIT_FENCE' in env,name=='fence-off')
            if name in ('zink','turnip27','zink-raster','split','alt-turnip','egl','egl-copy','egl-no-prewarm','egl-copy-fast','egl-steady','egl-copy-steady','egl-ui'):
                self.assertEqual(env['GALLIUM_DRIVER'],'zink')
                self.assertNotIn('LIBGL_DRIVERS_PATH',env)
                self.assertEqual('LIBVA_DRIVERS_PATH' in env,name in ('split','egl','egl-copy','egl-no-prewarm','egl-copy-fast','egl-steady','egl-copy-steady','egl-ui'))
            else:
                self.assertEqual(env['MESA_LOADER_DRIVER_OVERRIDE'],'kgsl')
                self.assertEqual('--disable-gpu-rasterization' in args,name=='va-cpu')
        for mode in ['va','picker','baseline']:
            args,env=session.launch_args('-' if mode=='picker' else 'input.mp4',mode)
            self.assertNotIn('MESA_DRI3_DISABLE_PRESENT_WAIT_FENCE',env)
            self.assertEqual('TERMUX_VA_SOCKET' in env,mode=='va')
            self.assertNotIn('zink',env.values())
    @patch.object(Path,'is_file',return_value=True)
    @patch.dict(os.environ,{'PREVIEW_VIDEO_PROFILE':'egl','PREVIEW_DIRECT_IMPORT':'1'},clear=True)
    def test_combined(self,_):
        for name,mode in [('input.mp4','va'),('egl','bench'),('egl-copy','bench'),('egl-no-prewarm','bench'),('egl-copy-fast','bench'),('egl-steady','bench'),('egl-copy-steady','bench'),('egl-ui','bench')]:
            args,env=session.launch_args(name,mode)
            self.assertEqual(env['GALLIUM_DRIVER'],'zink')
            self.assertIn('termux-va',env['LIBVA_DRIVERS_PATH'])
            self.assertIn('--use-angle=gles-egl',args)
            self.assertNotIn('__EGL_VENDOR_LIBRARY_FILENAMES',env)
    @patch.object(Path,'is_file',return_value=True)
    def test_steady_uses_matching_graphics(self,_):
        for direct in ('0','1'):
            with patch.dict(os.environ,{'PREVIEW_DIRECT_IMPORT':direct},clear=True):
                for base,steady in [('egl','egl-steady'),('egl-copy','egl-copy-steady'),('egl','egl-ui'),('va','va-ui')]:
                    args,env=session.launch_args(base,'bench')
                    steady_args,steady_env=session.launch_args(steady,'bench')
                    self.assertEqual(steady_args,args)
                    self.assertEqual(steady_env['PREVIEW_MEDIA'],steady)
                    self.assertEqual({k:v for k,v in steady_env.items() if k!='PREVIEW_MEDIA'},
                                     {k:v for k,v in env.items() if k!='PREVIEW_MEDIA'})
    @patch.object(Path,'is_file',return_value=True)
    @patch.dict(os.environ,{'PREVIEW_VIDEO_PROFILE':'dual'},clear=True)
    def test_split_video(self,_):
        args,env=session.launch_args('input.mp4','va')
        ui_args,ui_env=session.companion_args()
        self.assertEqual(ui_env['GALLIUM_DRIVER'],'zink')
        self.assertNotIn('LIBVA_DRIVERS_PATH',ui_env)
        self.assertNotIn('GALLIUM_DRIVER',env)
        self.assertIn('--user-data-dir=/tmp/home/ui-profile',ui_args)
        self.assertIn('termux-va',env['LIBVA_DRIVERS_PATH'])
        self.assertIn('--hardware-video-device-path=/dev/kgsl-3d0',args)
        self.assertIn('LIBGL_DRIVERS_PATH',env)
    @patch.object(Path,'is_file',return_value=False)
    def test_missing_icd(self,_):
        with self.assertRaises(FileNotFoundError):session.launch_args('alt-turnip','bench')
if __name__=='__main__':unittest.main()
