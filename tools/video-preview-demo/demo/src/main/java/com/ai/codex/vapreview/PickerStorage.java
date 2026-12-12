package com.ai.codex.vapreview;

import android.content.*;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class PickerStorage {
    private PickerStorage() {}
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("native-picker",Context.MODE_PRIVATE);}
    static File phoneRoot(Context c) {
        StorageManager storage=c.getSystemService(StorageManager.class);
        if(storage==null)return null;
        for(StorageVolume volume:storage.getStorageVolumes()){
            File dir=volume.getDirectory();
            if(!volume.isPrimary() || dir==null)continue;
            try{return Environment.isExternalStorageManager(dir)?dir:null;}
            catch(IllegalArgumentException | SecurityException unavailable){return null;}
        }
        return null;
    }
    public static PickPaths paths(Context c,boolean shared) throws IOException {
        return new PickPaths(new File(c.getFilesDir(),"picker-projects"),shared?phoneRoot(c):null,embeddedRoot(c));
    }
    // Only the owning Codex app can read its installation receipt. No other app's
    // private directory (including standalone Termux) is probed by the Demo.
    static File embeddedRoot(Context c) {
        if(!"com.ai.codex".equals(c.getPackageName()))return null;
        try {
            File receipt=new File(c.getFilesDir(),"termux-runtime-installed.json");
            if(!receipt.isFile()||receipt.length()>65536)return null;
            org.json.JSONObject row=new org.json.JSONObject(Files.readString(receipt.toPath()));
            if(!"codex.termux.installation.v1".equals(row.optString("schema"))||!"termux".equals(row.optString("backend")))return null;
            File data=c.getDataDir().getCanonicalFile(),r=new File(row.getString("root")).getCanonicalFile();
            return data.equals(r.getParentFile()) && new File(r,"usr").isDirectory()?r:null;
        }catch(Exception unavailable){return null;}
    }
    static synchronized void seed(Context c) throws IOException {
        File root=paths(c,false).local;RuntimeStore.directory(root);
        if(prefs(c).getBoolean("seeded",false))return;
        File example=new File(root,"示例项目"),src=new File(example,"src");
        RuntimeStore.directory(src);
        for(File f:Arrays.asList(new File(example,"README.md"),new File(src,"入口 说明.txt"))) {
            try{Files.write(f.toPath(),("这是文件选择测试的示例。\n"+f.getName()+"\n").getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE_NEW);}
            catch(FileAlreadyExistsException ignored){}
        }
        prefs(c).edit().putBoolean("seeded",true).apply();
    }
    public static File channel(Context c,String id) throws IOException {
        if(!PickerWire.validId(id))throw new IOException("选择会话无效");
        return new File(c.getCacheDir(),"pick-"+id);
    }
    public static void mountpoint(File root,File source) throws IOException {
        Path top=root.getCanonicalFile().toPath();
        Path dir=top.resolve(source.getCanonicalPath().substring(1)).normalize();
        if(!dir.startsWith(top) || !dir.toFile().getCanonicalFile().toPath().equals(dir))throw new IOException("路径映射不可用");
        Files.createDirectories(dir);
    }
}
