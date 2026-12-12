package com.ai.codex.vapreview;

import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.SurfaceView;
import org.json.JSONObject;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Measure the middle of the actual X11 surface. Keep only brightness and change counts. */
final class DisplaySamples implements AutoCloseable {
    private final SurfaceView surface;
    private final File log;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService writer=Executors.newSingleThreadExecutor();
    private final Bitmap pixels=Bitmap.createBitmap(16,9,Bitmap.Config.ARGB_8888);
    private int[] previous;
    private int samples,changed,peak;
    private boolean closed;
    private final PausedFrameCheck check;
    DisplaySamples(com.termux.x11.LorieView surface,File directory,File media) {
        this.surface=surface;log=new File(directory,"display.json");check=new PausedFrameCheck(surface,media,directory,ui,writer);
    }
    void start() {ui.postDelayed(this::sample,600);}
    private void sample() {
        if(closed)return;
        check.poll();
        int w=surface.getWidth(),h=surface.getHeight();
        if(w<8 || h<8 || !surface.getHolder().getSurface().isValid()) {again();return;}
        try {
            PixelCopy.request(surface,new Rect(w/4,h/4,3*w/4,2*h/3),pixels,status->{
                if(closed)return;
                if(status==PixelCopy.SUCCESS) record();
                again();
            },ui);
        } catch(IllegalArgumentException e) {again();}
    }
    private void again() {if(!closed)ui.postDelayed(this::sample,1200);}
    private void record() {
        int[] now=new int[16*9]; pixels.getPixels(now,0,16,0,0,16,9);
        int max=0,diff=0;
        for(int i=0;i<now.length;i++) {
            int rgb=now[i]; int luma=(54*((rgb>>16)&255)+183*((rgb>>8)&255)+19*(rgb&255))>>8;
            now[i]=luma; max=Math.max(max,luma);
            if(previous!=null)diff+=Math.abs(luma-previous[i]);
        }
        if(previous!=null && diff>=now.length*2)changed++;
        previous=now; samples++;peak=Math.max(peak,max);
        final int count=samples,changes=changed,maximum=peak,current=max;
        writer.execute(()->{
            try {
                String json=new JSONObject().put("samples",count).put("changedSamples",changes)
                    .put("lastMaxLuma",current).put("highestMaxLuma",maximum).toString();
                File tmp=new File(log.getParentFile(),"display.tmp");
                Files.write(tmp.toPath(),json.getBytes(StandardCharsets.UTF_8));
                Files.move(tmp.toPath(),log.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            } catch(Exception ignored) { /* Diagnostics must never interrupt playback. */ }
        });
    }
    @Override public void close(){closed=true;check.close();ui.removeCallbacksAndMessages(null);writer.shutdown();}
}
