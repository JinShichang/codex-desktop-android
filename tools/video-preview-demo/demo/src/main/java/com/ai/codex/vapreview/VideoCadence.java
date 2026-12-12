package com.ai.codex.vapreview;

import android.app.Activity;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.view.Display;
import android.view.WindowManager;
import java.io.File;
import java.io.IOException;

final class VideoCadence {
    private VideoCadence() {}
    // Run on the picker's worker; a missing or invalid track rate leaves Android's choice intact.
    static float read(File file) {
        MediaExtractor reader=new MediaExtractor();
        try {
            reader.setDataSource(file.getPath());
            for(int i=0;i<reader.getTrackCount();i++) {
                MediaFormat f=reader.getTrackFormat(i);
                if(!f.getString(MediaFormat.KEY_MIME,"").startsWith("video/") || !f.containsKey(MediaFormat.KEY_FRAME_RATE))continue;
                Number value=f.getNumber(MediaFormat.KEY_FRAME_RATE);
                if(value!=null){float fps=value.floatValue(); if(Float.isFinite(fps)&&fps>=12&&fps<=240)return fps;}
            }
        }catch(IOException|RuntimeException e){android.util.Log.d("VideoPreview","No fixed track frame rate",e);}
        finally{reader.release();}
        return 0;
    }
    static void preferMatchingMode(Activity player,float fps) {
        if(!(fps>0))return;
        Display display=player.getDisplay();if(display==null)return;
        Display.Mode current=display.getMode(),best=null;
        for(Display.Mode mode:display.getSupportedModes()) {
            if(mode.getPhysicalWidth()!=current.getPhysicalWidth() || mode.getPhysicalHeight()!=current.getPhysicalHeight())continue;
            float rate=mode.getRefreshRate();
            if(Math.abs(rate-fps)<=Math.max(.12f,fps*.006f) && (best==null || Math.abs(rate-fps)<Math.abs(best.getRefreshRate()-fps))) best=mode;
        }
        if(best!=null) {
            WindowManager.LayoutParams params=player.getWindow().getAttributes();
            params.preferredRefreshRate=best.getRefreshRate();params.preferredDisplayModeId=best.getModeId();
            player.getWindow().setAttributes(params);
        }
    }
}
