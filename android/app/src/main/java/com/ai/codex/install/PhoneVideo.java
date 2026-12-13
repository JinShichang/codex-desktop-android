package com.ai.codex.install;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** One MediaCodec service per desktop session. A failed AVC probe leaves normal graphics available. */
public final class PhoneVideo implements AutoCloseable {
    private Process daemon;
    private File driver, socket;
    private boolean zinkEglKgsl;
    private final Context context;
    public PhoneVideo(Context context){this.context=context;}
    private File nativeFile(String n){return new File(context.getApplicationInfo().nativeLibraryDir,n);}
    private File installDriver() throws Exception {
        JSONObject j;
        try(var in=context.getAssets().open("termux-va/driver.json")){
            j=new JSONObject(new String(com.ai.codex.InputStreams.readNBytes(in,2048),java.nio.charset.StandardCharsets.UTF_8));
        }
        // An older, unpatched driver remains usable through the original VA
        // profile. Only the explicitly rebuilt KGSL bundle admits Zink + VA EGL.
        zinkEglKgsl=j.optBoolean("zinkEglKgsl",false);
        var spec=new RootfsExtractor.Spec(j.getString("sha256"),j.getLong("compressedBytes"),j.getLong("payloadBytes"),j.getLong("maxTarBytes"),j.getInt("members"));
        Path base=context.getFilesDir().getCanonicalFile().toPath(), dest=base.resolve("video-"+spec.sha256.substring(0,16));
        if(!Files.isDirectory(dest,LinkOption.NOFOLLOW_LINKS)){
            Path tmp=Files.createTempDirectory(base,".video-",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
            try(var in=context.getAssets().open("termux-va/driver.tgz")){
                var posix=new AndroidRootfsTransaction.Posix();
                var prepared=RootfsExtractor.prepare(in,tmp,spec,posix);
                Files.move(prepared.root,dest,StandardCopyOption.ATOMIC_MOVE);posix.syncDirectory(base);
            }finally{
                try(var files=Files.walk(tmp)){for(Path p:files.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(p);}
            }
        }
        return dest.toFile();
    }
    public void prepare(File temp,File guest,String token) throws InterruptedException {
        String mode = com.ai.codex.CodexGraphics.mode(context);
        if ("software".equals(mode) || "classic".equals(mode) || !new File("/dev/kgsl-3d0").canRead()) return;
        Process probe=null;
        try{
            driver=installDriver();
            Files.createDirectories(new File(guest,"opt/termux-va").toPath());
            Path channel=Files.createDirectory(new File(temp,"va-"+token.substring(0,8)).toPath());
            socket=channel.resolve("termux-va.sock").toFile();
            ProcessBuilder service=new ProcessBuilder(nativeFile("libtermux-va.so").getPath(),"--sock",socket.getPath(),"-t");
            service.environment().put("TMPDIR",temp.getPath());
            daemon=service.redirectErrorStream(true).redirectOutput(new File(context.getFilesDir(),"termux-va.log")).start();
            long deadline=SystemClock.elapsedRealtime()+4000;
            while(daemon.isAlive()&&!socket.exists()&&SystemClock.elapsedRealtime()<deadline)Thread.sleep(45);
            if(!socket.exists()||!daemon.isAlive())throw new IOException("MediaCodec socket not ready");
            probe=new ProcessBuilder(nativeFile("libtva-probe.so").getPath(),socket.getPath(),"4000")
                .redirectErrorStream(true).redirectOutput(new File(context.getFilesDir(),"termux-va-probe.log")).start();
            if(!probe.waitFor(7,TimeUnit.SECONDS)||probe.exitValue()!=0)throw new IOException("AVC probe did not return a frame");
        }catch(InterruptedException interrupted){close();throw interrupted;}
        catch(Exception failure){Log.w("CodexVideo","保留现有图形模式："+failure.getMessage());close();}
        finally{if(probe!=null&&probe.isAlive())probe.destroyForcibly();}
    }
    public void mount(List<String> args){
        if(daemon!=null){args.add("-b");args.add(driver.getPath()+":/opt/termux-va");}
    }
    public void environment(List<String> args){
        if(daemon==null)return;
        args.add("CODEX_VIDEO_SOCKET=/tmp/"+socket.getParentFile().getName()+"/"+socket.getName());
        boolean tested=Build.VERSION.SDK_INT>=31&&"SM8750".equalsIgnoreCase(Build.SOC_MODEL);
        args.add("CODEX_VIDEO_DIRECT="+(tested?"1":"0"));
        args.add("CODEX_VIDEO_PROFILE="+(tested&&zinkEglKgsl?"egl":"va"));
    }
    public void close(){
        if(daemon!=null){daemon.destroy();try{if(!daemon.waitFor(900,TimeUnit.MILLISECONDS))daemon.destroyForcibly();}
          catch(InterruptedException e){daemon.destroyForcibly();Thread.currentThread().interrupt();}daemon=null;}
        if(socket!=null){socket.delete();socket.getParentFile().delete();socket=null;}
    }
}
