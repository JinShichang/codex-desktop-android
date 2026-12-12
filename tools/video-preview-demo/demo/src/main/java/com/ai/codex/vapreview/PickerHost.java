package com.ai.codex.vapreview;

import android.app.Activity;
import android.content.Intent;
import android.os.*;
import android.util.Log;
import java.io.File;
import java.nio.file.Files;
import java.util.UUID;

final class PickerHost implements AutoCloseable,PickerExchange.Host {
    static final int REQUEST=0x5231;
    final String id=UUID.randomUUID().toString();final boolean shared;
    private final Activity activity;private final File dir;private final PickerExchange exchange;
    private final FileObserver listener;private final Handler main=new Handler(Looper.getMainLooper());
    private boolean foreground,closed;
    PickerHost(Activity activity) throws Exception {
        this.activity=activity;shared=PickerStorage.phoneRoot(activity)!=null;
        dir=PickerStorage.channel(activity,id);Files.createDirectory(dir.toPath());
        exchange=new PickerExchange(dir,PickerStorage.paths(activity,shared),this);
        listener=new FileObserver(dir,FileObserver.MOVED_TO|FileObserver.CLOSE_WRITE){
            @Override public void onEvent(int event,String name){if("request.json".equals(name))main.post(PickerHost.this::drain);}
        };listener.startWatching();
    }
    // Also recover a missed inotify notification after resume or on restrictive ROMs.
    private final Runnable sweep=new Runnable(){public void run(){if(!closed && foreground){drain();main.postDelayed(this,1000);}}};
    void active(boolean active){foreground=active;main.removeCallbacks(sweep);if(active)main.post(sweep);}
    public String recent(){return PickerStorage.prefs(activity).getString("lastProject","");}
    public void remember(String path){PickerStorage.prefs(activity).edit().putString("lastProject",path).apply();}
    public void show(String request,String mode,File start){
        activity.startActivityForResult(new Intent(activity,NativePickerActivity.class).putExtra("id",request)
                .putExtra("mode",mode).putExtra("start",start.getPath()).putExtra("shared",shared),REQUEST);
    }
    private void drain(){
        if(closed || !foreground || activity.isFinishing())return;
        try{exchange.drain();}catch(Exception e){Log.w("PickerDemo","Cannot read selection request",e);}
    }
    void result(int code,Intent data){
        try{
            if(data==null || code!=Activity.RESULT_OK)exchange.cancel();
            else exchange.finish(data.getStringExtra("id"),data.getStringArrayListExtra("paths"));
        }catch(Exception e){Log.w("PickerDemo","Cannot return selection",e);}
    }
    public void close(){
        closed=true;listener.stopWatching();main.removeCallbacksAndMessages(null);
        try{exchange.cancel();RuntimeStore.discardStaging(dir.toPath());}catch(Exception e){Log.d("PickerDemo","Session cleanup",e);}
    }
}
