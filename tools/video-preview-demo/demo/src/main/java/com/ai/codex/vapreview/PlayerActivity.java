package com.ai.codex.vapreview;

import android.app.AlertDialog;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.termux.x11.MainActivity;
import com.termux.x11.PreviewEngine;

public final class PlayerActivity extends MainActivity {
    private TextView status;
    private boolean bound, failed;
    private DisplaySamples samples;
    private PickerHost pickerHost;
    private final ServiceConnection connection=new ServiceConnection() {
        public void onServiceConnected(ComponentName name,IBinder token) {}
        public void onServiceDisconnected(ComponentName name) {error("预览进程已退出，请返回后重试。");}
    };
    @Override protected boolean showsDisplayNotification() {return false;}
    @Override protected void onCreate(Bundle state) {
        String experiment=getIntent().getStringExtra("bench");
        try {
            android.system.Os.setenv("DEMO_SKIP_PREWARM",("egl-no-prewarm".equals(experiment)||"egl-copy-fast".equals(experiment))?"1":"0",true);
            android.system.Os.setenv("DEMO_X11_TIMING",experiment!=null?"1":"0",true);
        } catch(android.system.ErrnoException e) {throw new IllegalStateException("Demo graphics settings",e);}
        super.onCreate(state);
        boolean fileTest=getIntent().getBooleanExtra("fileTest",false);
        String bench=getIntent().getStringExtra("bench");
        if(bench!=null){
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            android.opengl.EGLDisplay display=android.opengl.EGL14.eglGetDisplay(android.opengl.EGL14.EGL_DEFAULT_DISPLAY);
            if(android.opengl.EGL14.eglInitialize(display,null,0,null,0))try{
                String ext=android.opengl.EGL14.eglQueryString(display,android.opengl.EGL14.EGL_EXTENSIONS);
                java.nio.file.Files.write(new java.io.File(RuntimeStore.sessionDir(this),"android-egl.txt").toPath(),
                    String.valueOf(ext).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }catch(java.io.IOException e){android.util.Log.w("VideoPreview","EGL report unavailable",e);}
            finally{android.opengl.EGL14.eglTerminate(display);}
        }
        if(fileTest)try{pickerHost=new PickerHost(this);}catch(Exception e){error("无法打开文件选择测试："+e.getMessage());return;}
        VideoCadence.preferMatchingMode(this,getIntent().getFloatExtra("fps",0));
        status=new TextView(this); status.setText(fileTest?"正在打开文件选择测试…":"正在准备播放器…"); status.setTextColor(0xffffffff);
        status.setBackgroundColor(0xff202020); status.setPadding(24,12,24,12);status.setGravity(Gravity.CENTER);
        addContentView(status,new FrameLayout.LayoutParams(-1,-1));
        ResultReceiver progress=new ResultReceiver(new Handler(Looper.getMainLooper())) {
            @Override protected void onReceiveResult(int code,Bundle data) {
                if(isFinishing() || isDestroyed()) return;
                String message=data.getString("message","");
                if(code<0) error(message);
                else {
                    status.setText(message);status.setVisibility(code==1?View.GONE:View.VISIBLE);
                    if(code==1 && !fileTest && bench==null && samples==null) {
                        samples=new DisplaySamples(getLorieView(),RuntimeStore.sessionDir(PlayerActivity.this),
                                new java.io.File(RuntimeStore.mediaDir(PlayerActivity.this),getIntent().getStringExtra("media"))); samples.start();
                    }
                }
            }
        };
        Intent engine=new Intent(this,PreviewEngine.class)
            .putExtra("videoProfile",getIntent().getStringExtra("videoProfile"))
            .putExtra("bench",bench)
            .putExtra("media",getIntent().getStringExtra("media"))
            .putExtra("va",getIntent().getBooleanExtra("va",true)).putExtra("progress",progress);
        if(fileTest)engine.putExtra("pickerId",pickerHost.id).putExtra("pickerShared",pickerHost.shared);
        bound=bindService(engine,connection,Context.BIND_AUTO_CREATE);
        if(!bound) error("无法连接到预览服务。");
    }
    private void error(String text) {
        if(failed || isFinishing() || isDestroyed()) return;
        failed=true;
        new AlertDialog.Builder(this).setTitle("无法打开预览").setMessage(text)
            .setPositiveButton("返回",(d,w)->finish()).setOnCancelListener(d->finish()).show();
    }
    @Override public void onBackPressed() {finish();}
    @Override public void onResume(){super.onResume();if(pickerHost!=null)pickerHost.active(true);}
    @Override public void onPause(){if(pickerHost!=null)pickerHost.active(false);super.onPause();}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==PickerHost.REQUEST && pickerHost!=null)pickerHost.result(result,data);
    }
    @Override protected void onDestroy() {
        if(samples!=null)samples.close();
        if(pickerHost!=null)pickerHost.close();
        if(bound) {unbindService(connection);bound=false;}
        super.onDestroy();
    }
}
