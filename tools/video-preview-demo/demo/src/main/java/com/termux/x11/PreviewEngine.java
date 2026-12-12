package com.termux.x11;

import android.app.Service;
import android.content.Intent;
import android.os.*;
import android.system.Os;
import com.ai.codex.vapreview.RuntimeStore;
import com.ai.codex.vapreview.PickerStorage;
import org.json.JSONArray;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.TimeUnit;

public final class PreviewEngine extends Service {
    private final Object lock=new Object();
    private volatile boolean closed;
    private java.lang.Process linux,daemon,probe;
    private final PreviewSpeaker speaker=new PreviewSpeaker();
    private ResultReceiver progress;
    private boolean started;
    private File tmp,logs;
    private void post(int code,String message) {
        if(!closed && progress!=null) {
            Bundle data=new Bundle(); data.putString("message",message); progress.send(code,data);
        }
    }
    @Override public IBinder onBind(Intent intent) {
        progress=intent.getParcelableExtra("progress");
        if(!started) {
            started=true;
            try {
                String media=intent.getStringExtra("media");
                String bench=intent.getStringExtra("bench");
                String picker=intent.getStringExtra("pickerId"); boolean shared=intent.getBooleanExtra("pickerShared",false);
                if(picker!=null && !PickerStorage.channel(this,picker).isDirectory())throw new IOException("文件选择会话已结束");
                if(bench==null && picker==null && (media==null || !media.matches("input\\.[a-z0-9]{1,8}") ||
                    !new File(RuntimeStore.mediaDir(this),media).isFile())) throw new IOException("请重新选择视频");
                boolean va=picker==null && intent.getBooleanExtra("va",true);
                tmp=RuntimeStore.newSessionTemp(this);
                logs=RuntimeStore.sessionDir(this);
                Os.setenv("TMPDIR",tmp.getPath(),true);
                Os.setenv("DEMO_FD_COPY",("egl-copy".equals(bench)||"egl-copy-fast".equals(bench)||"egl-copy-steady".equals(bench))?"1":"0",true);
                Os.setenv("XKB_CONFIG_ROOT",new File(RuntimeStore.engine(this),"usr/share/X11/xkb").getPath(),true);
                System.loadLibrary("Xlorie");
                CmdEntryPoint.ctx=this;
                CmdEntryPoint server=new CmdEntryPoint(new String[]{":91","-nolisten","tcp"});
                Bundle binder=new Bundle(); binder.putBinder(null,server);
                sendBroadcast(new Intent(CmdEntryPoint.ACTION_START).setClass(this,LorieBroadcastReceiver.class).putExtra((String)null,binder));
                String profile=intent.getStringExtra("videoProfile");
                new Thread(()->run(media,va,picker,shared,bench,profile),"demo-desktop").start();
            } catch(Exception e) {post(-1,e.getMessage());}
        }
        return new Binder();
    }
    private String nativeFile(String name) {return new File(getApplicationInfo().nativeLibraryDir,name).getPath();}
    private static void bind(List<String> args,File dir,String guest) {
        args.add("-b"); args.add(dir.getAbsolutePath()+":"+guest);
    }
    private java.lang.Process startLogged(ProcessBuilder builder,String name) throws IOException {
        java.lang.Process child=builder.redirectErrorStream(true).start();
        File current=new File(logs,name),previous=new File(logs,name+".1");
        new Thread(()->{
            try(InputStream in=child.getInputStream()) {
                byte[] block=new byte[8192];
                while(true) {
                    int used=0;
                    try(OutputStream out=new FileOutputStream(current)) {
                        while(used<1048576) {
                            int count=in.read(block);
                            if(count<0)return;
                            out.write(block,0,count);
                            used+=count;
                        }
                    }
                    Files.move(current.toPath(),previous.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } catch(IOException err) {if(!closed) android.util.Log.w("VideoPreview","Log stream closed",err);}
        },"preview-log-"+name).start();
        return child;
    }
    private void run(String media,boolean va,String picker,boolean shared,String bench,String profile) {
        try {
            RuntimeStore.pruneOldSessions(this,tmp);
            File root=RuntimeStore.engine(this),driver=RuntimeStore.driver(this);
            Files.write(new File(logs,"android-clock.json").toPath(),
                    ("{\"unixMs\":"+System.currentTimeMillis()+",\"monotonicNs\":"+System.nanoTime()+"}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            // A software replay must not report a previous hardware probe or codec session.
            for(String name:new String[]{"ready","error.txt","playback.json","display.json","probe.log",
                    "bench.json","gpu-info.json","gpu-info.tmp","ui-ready","desktop.log","desktop.log.1","termux-va.log","termux-va.log.1"})
                Files.deleteIfExists(new File(logs,name).toPath());
            File socketDir=new File(tmp,"termux-va"); RuntimeStore.directory(socketDir);
            File socket=new File(socketDir,"termux-va.sock");
            if(va) {
                if(!new File("/dev/kgsl-3d0").canRead()) throw new IOException("本机未提供可访问的骁龙 KGSL 设备。可返回关闭 Termux:VA 进行对照。");
                post(0,"正在连接 Android MediaCodec…");
                ProcessBuilder d=new ProcessBuilder(nativeFile("libtermux-va.so"),"--sock",socket.getPath(),"-v","-t");
                d.environment().put("TMPDIR",tmp.getPath());
                synchronized(lock) {if(closed)return;daemon=startLogged(d,"termux-va.log");}
                long until=SystemClock.elapsedRealtime()+7000;
                while(!closed && daemon.isAlive() && !socket.exists() && SystemClock.elapsedRealtime()<until) Thread.sleep(60);
                if(closed) return;
                if(!daemon.isAlive() || !socket.exists()) throw new IOException("MediaCodec 服务未启动，请查看 termux-va.log");
                ProcessBuilder p=new ProcessBuilder(nativeFile("libtva-probe.so"),socket.getPath(),"4000");
                p.redirectErrorStream(true).redirectOutput(new File(logs,"probe.log"));
                synchronized(lock) {if(closed)return;probe=p.start();}
                if(!probe.waitFor(7,TimeUnit.SECONDS)) probe.destroyForcibly();
            }
            post(0,bench!=null?"正在启动图形测试 · "+bench:picker!=null?"正在启动 Electron 文件选择测试…":va?"正在打开 Termux:VA 预览…":"正在打开软件解码对照…");
            File shm=new File(tmp,"shm"),home=new File(tmp,"home"),xdg=new File(tmp,"xdg");
            for(File f:new File[]{shm,home,xdg}) RuntimeStore.directory(f);
            Os.chmod(xdg.getPath(),0700);
            // Android can move the native library directory on a cover update.
            // Make the SONAME alias for this launch, alongside its other temporary files.
            File aliases=new File(tmp,"native-alias");RuntimeStore.directory(aliases);
            File talloc=new File(aliases,"libtalloc.so.2");
            Os.symlink(nativeFile("libtalloc.so"),talloc.getPath());
            File ready=new File(logs,"ready");
            if(picker==null && bench==null)speaker.start(new File(tmp,"preview-pcm"));
            // The pinned stock image already contains nobody:nogroup. A real passwd
            // entry is required by D-Bus; no account provisioning or data migration.
            List<String> args=new ArrayList<>(Arrays.asList(nativeFile("libproot.so"),"--kill-on-exit","--link2symlink","--sysvipc","-i","65534:65534","-r",root.getPath(),"-w","/tmp",
                    "-b","/dev","-b","/proc","-b","/sys","-b","/system","-b","/apex"));
            bind(args,tmp,"/tmp");bind(args,shm,"/dev/shm");bind(args,logs,"/preview");
            bind(args,new File(logs,"preview.asar"),"/usr/lib/chatgpt/resources/app.asar");
            JSONArray roots=new JSONArray();
            if(picker!=null){
                RuntimeStore.directory(new File(tmp,"picker-rpc"));
                bind(args,PickerStorage.channel(this,picker),"/tmp/picker-rpc");
                for(File item:PickerStorage.paths(this,shared).roots()){
                    PickerStorage.mountpoint(root,item);bind(args,item,item.getPath());roots.put(item.getPath());
                }
            }else{
                if(bench==null)bind(args,RuntimeStore.mediaDir(this),"/media-input");
                bind(args,driver,"/opt/termux-va");
            }
            // Keep the conservative VA import on chipsets where the direct path
            // has not been checked against the visible X11 output.
            boolean testedImport=Build.VERSION.SDK_INT>=31 && "SM8750".equalsIgnoreCase(Build.SOC_MODEL);
            args.addAll(Arrays.asList("/usr/bin/env","-i","PATH=/usr/bin:/bin","LANG=C.UTF-8","HOME=/tmp/home",
                    "XDG_RUNTIME_DIR=/tmp/xdg","TMPDIR=/tmp","DISPLAY=:91","USER=nobody","LOGNAME=nobody",
                    "PREVIEW_DIRECT_IMPORT="+(testedImport?"1":"0"),
                    "PREVIEW_VIDEO_PROFILE="+("video-split".equals(profile)?"dual":"video-egl".equals(profile)?"egl":"default"),
                    "PICKER_ROOTS="+roots.toString(),
                    "PICKER_DENSITY="+getResources().getDisplayMetrics().density,
                    "/usr/bin/dbus-run-session","--","/usr/bin/python3","-B","/preview/session.py",bench!=null?bench:picker!=null?"-":media,bench!=null?"bench":picker!=null?"picker":va?"va":"baseline"));
            ProcessBuilder p=new ProcessBuilder(args);
            Map<String,String> env=p.environment();
            env.put("LD_LIBRARY_PATH",aliases.getPath()+":"+getApplicationInfo().nativeLibraryDir);
            env.put("PROOT_LOADER",nativeFile("libproot-loader.so"));env.put("PROOT_LOADER_32",nativeFile("libproot-loader32.so"));
            env.put("PROOT_TMP_DIR",tmp.getPath());env.put("TMPDIR",tmp.getPath());
            // Probe this kernel with the same PRoot binary and mounts we will use.
            // Unconditionally tracing every syscall is particularly expensive for video.
            com.ai.codex.install.ProotEnvironment.Selection prootMode =
                    com.ai.codex.install.ProotEnvironment.prepare(p,getFilesDir().toPath(),Build.FINGERPRINT);
            Files.write(new File(logs,"proot-mode.txt").toPath(),prootMode.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            synchronized(lock) {if(closed)return;linux=startLogged(p,"desktop.log");}
            long expires=SystemClock.elapsedRealtime()+100000;
            while(!closed && linux.isAlive() && !ready.isFile() && SystemClock.elapsedRealtime()<expires) Thread.sleep(120);
            if(closed)return;
            if(!ready.isFile()) throw new IOException("桌面播放器未就绪。"+lastError());
            post(1,"");
            int exit=linux.waitFor();
            if(!closed) post(-1,"预览已退出（"+exit+"）。"+lastError());
        } catch(Exception e) {if(!closed)post(-1,e.getMessage()==null?e.getClass().getSimpleName():e.getMessage());}
        finally {synchronized(lock){speaker.close();stop(linux);stop(probe);stop(daemon);}}
    }
    private String lastError() {
        File f=new File(logs,"error.txt");
        try(BufferedReader reader=new BufferedReader(new FileReader(f))) {String line=reader.readLine();return line==null?"":line;}
        catch(IOException e){return "可通过 ADB 查看 files/session/desktop.log。";}
    }
    private static void stop(java.lang.Process p) {
        if(p==null || !p.isAlive())return;
        p.destroy();
        try {if(!p.waitFor(450,TimeUnit.MILLISECONDS))p.destroyForcibly();}
        catch(InterruptedException e){Thread.currentThread().interrupt();p.destroyForcibly();}
    }
    @Override public void onDestroy() {
        synchronized(lock){closed=true;speaker.close();stop(linux);stop(probe);stop(daemon);}
        super.onDestroy();
        // The X11 server owns process-wide native state. This is the demo's private :engine process.
        android.os.Process.killProcess(android.os.Process.myPid());
    }
}
