package com.ai.codex.vapreview;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.media.MediaMetadataRetriever;
import android.os.Handler;
import android.view.PixelCopy;
import com.termux.x11.LorieView;
import org.json.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.ExecutorService;

/** Optional ADB comparison: only measure a settled paused frame, never export pixels.
 * The fixed request file is in the demo's own private session directory. */
final class PausedFrameCheck {
    private final LorieView view;
    private final File video,session,request;
    private final Handler ui;
    private final ExecutorService worker;
    private boolean busy;
    private volatile boolean closed;
    PausedFrameCheck(LorieView view, File video, File session, Handler ui, ExecutorService worker) {
        this.view=view; this.video=video; this.session=session; this.ui=ui; this.worker=worker;
        request=new File(session,"frame-check.request");
    }
    void close(){closed=true;}
    void poll() {
        if(closed || busy || !request.isFile()) return;
        busy=true;
        worker.execute(()->{
            try {
                JSONObject frames=new JSONObject(new String(Files.readAllBytes(new File(session,"playback.json").toPath()),StandardCharsets.UTF_8)).getJSONObject("frames");
                JSONArray box=frames.optJSONArray("picture");double pts=frames.optDouble("mediaTime");
                if(!frames.optBoolean("paused") || box==null || box.length()!=4 || !Double.isFinite(pts)
                        || Math.abs(pts-frames.getDouble("time"))>.12){done();return;}
                ui.post(()->capture(box,pts));
            }catch(Exception e){done();}
        });
    }
    private void done(){ui.post(()->busy=false);}
    private void capture(JSONArray box,double pts) {
        if(closed)return;
        try {
            Rect vp=view.getInputViewport();
            double x=vp.left+vp.width()*box.getDouble(0), y=vp.top+vp.height()*box.getDouble(1);
            double w=vp.width()*box.getDouble(2),h=vp.height()*box.getDouble(3);
            // Exclude the player's controls and any letterboxing.
            Rect src=new Rect((int)Math.round(x+.1*w),(int)Math.round(y+.15*h),
                    (int)Math.round(x+.9*w),(int)Math.round(y+.75*h));
            if(src.isEmpty() || !new Rect(0,0,view.getWidth(),view.getHeight()).contains(src)){done();return;}
            Bitmap screen=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888);
            PixelCopy.request(view,src,screen,status->{
                if(closed || status!=PixelCopy.SUCCESS){screen.recycle();done();return;}
                worker.execute(()->compare(screen,pts));
            },ui);
        }catch(Exception e){done();}
    }
    private void compare(Bitmap screen,double pts) {
        try(MediaMetadataRetriever m=new MediaMetadataRetriever()) {
            m.setDataSource(video.getAbsolutePath());
            Bitmap source=m.getScaledFrameAtTime(Math.round(pts*1000000),MediaMetadataRetriever.OPTION_CLOSEST,240,240);
            if(source==null)return;
            int sw=source.getWidth(),sh=source.getHeight();
            Bitmap ref=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888);
            try {
                new Canvas(ref).drawBitmap(source,new Rect(Math.round(.1f*sw),Math.round(.15f*sh),Math.round(.9f*sw),Math.round(.75f*sh)),
                        new Rect(0,0,96,96),new Paint(Paint.FILTER_BITMAP_FLAG));
                int[] a=tiles(screen),b=tiles(ref);
                int min=255,max=0,err=0,actualMin=255,actualMax=0;
                for(int i=0;i<b.length;i++){
                    min=Math.min(min,b[i]);max=Math.max(max,b[i]);actualMin=Math.min(actualMin,a[i]);actualMax=Math.max(actualMax,a[i]);
                    err+=Math.abs(a[i]-b[i]);
                }
                JSONObject result=new JSONObject().put("mediaSeconds",pts).put("tileLumaMAE",err/(double)a.length)
                        .put("sourceRange",max-min).put("surfaceRange",actualMax-actualMin);
                Path tmp=new File(session,"frame-check.tmp").toPath();
                Files.write(tmp,result.toString().getBytes(StandardCharsets.UTF_8));
                Files.move(tmp,new File(session,"frame-check.json").toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                Files.deleteIfExists(request.toPath());
            }finally{ref.recycle();source.recycle();}
        }catch(Exception e){android.util.Log.d("VideoPreview","Paused frame check unavailable",e);}
        finally{screen.recycle();done();}
    }
    private static int[] tiles(Bitmap img) {
        int[] pixels=new int[96*96],values=new int[12*12];img.getPixels(pixels,0,96,0,0,96,96);
        for(int y=0;y<96;y++)for(int x=0;x<96;x++){
            int c=pixels[y*96+x];values[y/8*12+x/8]+=(54*((c>>16)&255)+183*((c>>8)&255)+19*(c&255))>>8;
        }
        for(int i=0;i<values.length;i++)values[i]/=64;
        return values;
    }
}
