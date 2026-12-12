package com.ai.codex.vapreview;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.nio.file.*;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class PickerActivity extends Activity {
    private static final int VIDEO=1, APK=2;
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private TextView status;
    private Button pick,play,importApk,folders,storage,bench;
    private static final String[] PROFILES={"va","zink","turnip27","egl","fence-off","split","zink-raster","va-cpu","egl-copy","egl-no-prewarm","egl-copy-fast","egl-steady","egl-copy-steady","va-ui","egl-ui","alt","alt-turnip","video-split","video-va","video-egl"};
    private Switch va;
    private boolean busy,awaitingPickerApk;
    private String last() {return getPreferences(0).getString("last","");}
    private int dp(int value) {return (int)(value*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(dp(24),dp(32),dp(24),dp(20));
        ScrollView scroller=new ScrollView(this); scroller.addView(box); setContentView(scroller);
        TextView title=new TextView(this); title.setText("视频解码测试"); title.setTextSize(26); box.addView(title);
        va=new Switch(this); va.setText("使用 Termux:VA（骁龙）"); va.setChecked(getPreferences(0).getBoolean("va",true));
        va.setPadding(0,dp(18),0,dp(18)); box.addView(va);
        pick=button(box,"选择视频",v->request(VIDEO,"video/*"));
        play=button(box,"播放上次选择的视频",v->prepare(null,true));
        status=new TextView(this); status.setPadding(0,dp(14),0,dp(14)); status.setTextIsSelectable(true); box.addView(status);
        importApk=button(box,"读取 Codex 完整 APK",v->request(APK,"*/*"));
        TextView section=new TextView(this);section.setText("文件选择");section.setTextSize(22);section.setPadding(0,dp(20),0,dp(4));box.addView(section);
        TextView help=new TextView(this);help.setText("在 Electron 里添加项目、引用文件。示例项目无需存储权限。");box.addView(help);
        folders=button(box,"文件选择测试",v->prepare(null,false,true));
        storage=button(box,"",v->{try{startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,Uri.parse("package:"+getPackageName())));}
            catch(android.content.ActivityNotFoundException e){Toast.makeText(this,"可在系统设置中为本应用开启所有文件访问权限。",Toast.LENGTH_LONG).show();}});
        bench=button(box,"图形性能对照测试",v->new android.app.AlertDialog.Builder(this)
                .setTitle("选择图形路径")
                .setItems(new String[]{"Freedreno · 当前版本","Zink + Turnip 26.2.2","Zink + Turnip 27",
                        "Zink + VA · EGL 单进程","Freedreno · 关闭呈现等待栅栏","Zink · 仅加载 VA 桥","Zink · 强制 GPU 光栅","Freedreno · CPU 光栅","Zink + VA · X11 GPU 复制实验","Zink + VA · 跳过交换预热实验","Zink + VA · 复制与交换组合实验","Zink + VA · 连续滚动 30 秒","Zink + VA · GPU 复制连续滚动 30 秒","Freedreno · 长会话与连续侧栏","Zink + VA · 长会话与连续侧栏"},
                        (d,i)->benchmark(PROFILES[i])).show());
        button(box,"单进程重播 · Zink + VA（实验）",v->benchmark("video-egl"));
        button(box,"双进程重播 · Zink 界面 + VA 播放器",v->benchmark("video-split"));
        refresh();
        // One-shot request only from our private debug directory. No exported command channel.
        File next=new File(getFilesDir(),"bench-next");
        if(state==null && next.isFile())try {
            String profile=new String(Files.readAllBytes(next.toPath()),java.nio.charset.StandardCharsets.UTF_8).trim();
            Files.delete(next.toPath());
            if(java.util.Arrays.asList(PROFILES).contains(profile))benchmark(profile);
        }catch(IOException e){note(e.getMessage());}
    }
    private void benchmark(String profile) {
        if(busy)return;
        busy=true;refresh();
        worker.execute(()->{
            try {
                RuntimeStore.prepare(this,null,this::note);
                boolean video=profile.startsWith("video-");
                if(video&&!hasMedia())throw new IOException("请先选择视频");
                if(java.util.Arrays.asList("zink","turnip27","split","video-split","alt-turnip","zink-raster","video-egl","egl","egl-copy","egl-no-prewarm","egl-copy-fast","egl-steady","egl-copy-steady","egl-ui").contains(profile))
                    RuntimeStore.prepareZink(this);
                String media=last();
                float fps=video?VideoCadence.read(new File(RuntimeStore.mediaDir(this),media)):0;
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    busy=false;refresh();
                    Intent intent=new Intent(this,PlayerActivity.class).putExtra("va",true);
                    if(video)intent.putExtra("media",media).putExtra("fps",fps).putExtra("videoProfile",profile);
                    else intent.putExtra("bench",profile);
                    startActivity(intent);
                });
            }catch(Exception e){finishWork("图形测试准备失败："+e.getMessage());}
        });
    }
    private Button button(LinearLayout parent,String name,View.OnClickListener click) {
        Button b=new Button(this); b.setText(name); b.setOnClickListener(click); parent.addView(b); return b;
    }
    private void request(int id,String mime) {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime),id);
    }
    private boolean hasMedia() {
        String name=last(); return name.matches("input\\.[a-z0-9]{1,8}") && new File(RuntimeStore.mediaDir(this),name).isFile();
    }
    private void refresh() {
        bench.setEnabled(!busy);pick.setEnabled(!busy); play.setEnabled(!busy && hasMedia()); va.setEnabled(!busy);
        folders.setEnabled(!busy);storage.setEnabled(!busy);storage.setText(PickerStorage.phoneRoot(this)!=null?"手机存储已开启 · 管理访问":"选择手机上的项目：开启存储访问");
        importApk.setVisibility(RuntimeStore.engine(this).isDirectory()?View.GONE:View.VISIBLE); importApk.setEnabled(!busy);
        if(!busy && status.getText().length()==0)
            status.setText(RuntimeStore.engine(this).isDirectory()?"请选择视频，或切换模式重播同一文件。":"首次从 Codex 1.0.0.4 完整包提取约 1.0 GiB 运行环境，提取期间约需 2.1 GiB 空闲空间。以后更新测试应用会复用这份环境。");
    }
    private void note(String s) {runOnUiThread(()->{if(!isDestroyed()) status.setText(s);});}
    @Override protected void onActivityResult(int id,int result,Intent data) {
        super.onActivityResult(id,result,data);
        if(result!=RESULT_OK || data==null || data.getData()==null) return;
        Uri uri=data.getData();
        if(id==APK) {prepare(uri,!awaitingPickerApk && hasMedia(),awaitingPickerApk);return;}
        if(id!=VIDEO) return;
        busy=true; refresh(); note("正在读取所选视频…");
        worker.execute(()->{
            try {
                File dir=RuntimeStore.mediaDir(this); RuntimeStore.directory(dir);
                String display="";
                try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)) {
                    if(c!=null && c.moveToFirst() && c.getString(0)!=null) display=c.getString(0);
                }
                int dot=display.lastIndexOf('.');
                String ext=dot<0?"":display.substring(dot+1).toLowerCase(Locale.ROOT);
                if(!ext.matches("[a-z0-9]{1,8}")) {
                    String mime=getContentResolver().getType(uri);
                    ext="video/webm".equals(mime)?"webm":"video/quicktime".equals(mime)?"mov":"mp4";
                }
                String name="input."+ext, previous=last(); Path tmp=new File(dir,"selection.partial").toPath();
                try {
                    try(InputStream in=getContentResolver().openInputStream(uri)) {
                        if(in==null || Files.copy(in,tmp,StandardCopyOption.REPLACE_EXISTING)==0) throw new IOException("视频文件为空");
                    }
                    Files.move(tmp,new File(dir,name).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                } finally {Files.deleteIfExists(tmp);}
                getPreferences(0).edit().putString("last",name).apply();
                if(!previous.equals(name) && previous.matches("input\\.[a-z0-9]{1,8}")) Files.deleteIfExists(new File(dir,previous).toPath());
                runOnUiThread(()->{if(!isDestroyed()) prepare(null,true);});
            } catch(Exception e){finishWork("读取视频失败："+e.getMessage());}
        });
    }
    private void prepare(Uri apk,boolean launch) {
        prepare(apk,launch,false);
    }
    @Override protected void onResume(){super.onResume();if(storage!=null)refresh();}
    private void prepare(Uri apk,boolean launch,boolean fileTest) {
        busy=true; refresh();
        boolean hardware=va.isChecked();
        getPreferences(0).edit().putBoolean("va",hardware).apply();
        worker.execute(()->{
            try {
                RuntimeStore.prepare(this,apk,this::note);
                if(fileTest)PickerStorage.seed(this);
                String selected=last();
                boolean playable=launch && hasMedia();
                float fps=playable && hardware ? VideoCadence.read(new File(RuntimeStore.mediaDir(this),selected)) : 0;
                runOnUiThread(()->{
                    if(isDestroyed() || isFinishing()) return;
                    busy=false; status.setText("已就绪"); refresh();
                    awaitingPickerApk=false;
                    if(fileTest)startActivity(new Intent(this,PlayerActivity.class).putExtra("fileTest",true));
                    else if(playable) startActivity(new Intent(this,PlayerActivity.class)
                            .putExtra("media",selected).putExtra("va",hardware).putExtra("fps",fps));
                });
            } catch(Exception e){runOnUiThread(()->awaitingPickerApk=fileTest && e instanceof RuntimeStore.NeedFullApk);
                finishWork(e instanceof RuntimeStore.NeedFullApk?e.getMessage():"准备失败："+e.getMessage());}
        });
    }
    private void finishWork(String text) {runOnUiThread(()->{if(!isDestroyed()){busy=false;status.setText(text);refresh();}});}
}
