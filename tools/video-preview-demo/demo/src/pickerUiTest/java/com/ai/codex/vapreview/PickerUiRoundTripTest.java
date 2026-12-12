package com.ai.codex.vapreview;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.media.MediaPlayer;
import android.media.MediaMetadataRetriever;
import android.util.TypedValue;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowMediaPlayer;
import org.robolectric.shadows.ShadowMediaMetadataRetriever;
import org.robolectric.shadows.ShadowPopupMenu;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/** Actual packaged Electron + actual picker Activity under Robolectric. Only touch input is scripted. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=34) @LooperMode(LooperMode.Mode.PAUSED)
public class PickerUiRoundTripTest {
    static void tick() throws Exception {shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));Thread.sleep(25);}
    static <T extends View> T find(View v,Class<T> type,String text){
        if(v.getVisibility()!=View.VISIBLE)return null;
        if(type.isInstance(v) && (text==null || v instanceof TextView && text.contentEquals(((TextView)v).getText())))return type.cast(v);
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){T hit=find(g.getChildAt(i),type,text);if(hit!=null)return hit;}}
        return null;
    }
    static View desc(View v,String description){
        if(v.getVisibility()!=View.VISIBLE)return null;
        if(description.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View hit=desc(g.getChildAt(i),description);if(hit!=null)return hit;}}
        return null;
    }
    static void named(View root,String description){View v=desc(root,description);assertNotNull(description,v);assertTrue(v.performClick());}
    static void menu(Activity a,String label)throws Exception{
        named(a.getWindow().getDecorView(),"更多选项");PopupMenu popup=ShadowPopupMenu.getLatestPopupMenu();assertNotNull(popup);
        Menu m=popup.getMenu();for(int n=0;n<m.size();n++)if(label.contentEquals(m.getItem(n).getTitle())){
            assertTrue(m.performIdentifierAction(m.getItem(n).getItemId(),0));popup.dismiss();tick();return;}fail(label);
    }
    static List<String> names(Activity a){
        var adapter=find(a.getWindow().getDecorView(),ListView.class,null).getAdapter();List<String> out=new ArrayList<>();
        for(int i=0;i<adapter.getCount();i++){Object x=adapter.getItem(i);if(x instanceof PickerTree.Row r && r.note()==null)out.add(r.item().file().getName());}return out;
    }
    static void windowMode(Activity a,boolean full){
        WindowManager.LayoutParams w=a.getWindow().getAttributes();var b=a.getWindowManager().getCurrentWindowMetrics().getBounds();
        assertNotNull(desc(a.getWindow().getDecorView(),full?"恢复浮窗":"切换全屏"));
        if(full){assertEquals(-1,w.width);assertEquals(-1,w.height);assertEquals(0,w.x);assertEquals(0,w.y);assertEquals(0,w.flags&WindowManager.LayoutParams.FLAG_DIM_BEHIND);}
        else{assertTrue(w.width>0&&w.width<b.width());assertTrue(w.height>0&&w.height<b.height());assertNotEquals(0,w.flags&WindowManager.LayoutParams.FLAG_DIM_BEHIND);}
    }
    @Implements(MediaMetadataRetriever.class)
    public static class FrameFixture extends ShadowMediaMetadataRetriever {
        // Robolectric models Android's four-argument scaled-frame call, not its API 30 BitmapParams overload.
        @Implementation(minSdk=30) protected Bitmap getScaledFrameAtTime(long t,int option,int w,int h,MediaMetadataRetriever.BitmapParams params){
            return super.getScaledFrameAtTime(t,option,w,h);}
        @Implementation protected byte[] getEmbeddedPicture(){return null;}
    }
    static View row(Activity a,String name) throws Exception{
        ListView l=find(a.getWindow().getDecorView(),ListView.class,null);
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(6);
        while(System.nanoTime()<end){
            tick();for(int i=0;i<l.getAdapter().getCount();i++){
                View cell=l.getAdapter().getView(i,null,l);if(find(cell,TextView.class,name)!=null)return cell;
            }
        }
        throw new AssertionError("Native row not found: "+name);
    }
    static void press(Activity a,String text){
        Button target=find(a.getWindow().getDecorView(),Button.class,text);
        assertNotNull(text,target);assertTrue(text,target.isEnabled());assertTrue(text,target.performClick());
    }
    static void captureCard(Activity activity,String name)throws Exception{
        WindowManager.LayoutParams a=activity.getWindow().getAttributes();
        View card=((ViewGroup)activity.findViewById(android.R.id.content)).getChildAt(0);
        var bounds=activity.getWindowManager().getCurrentWindowMetrics().getBounds();
        int width=a.width>0?a.width:bounds.width(),height=a.height>0?a.height:bounds.height();
        card.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
        card.layout(0,0,width,height);tick();card.jumpDrawablesToCurrentState();
        Bitmap pic=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);card.draw(new Canvas(pic));
        try(var out=Files.newOutputStream(Paths.get(System.getenv("PICKER_EVIDENCE")).resolveSibling(name))){pic.compress(Bitmap.CompressFormat.PNG,100,out);}pic.recycle();
    }
    static Bitmap thumbnail(Activity a,String name)throws Exception{
        for(int retry=0;retry<100;retry++){
            tick();ListView list=find(a.getWindow().getDecorView(),ListView.class,null);
            for(int i=0;i<list.getChildCount();i++){View cell=list.getChildAt(i);if(find(cell,TextView.class,name)==null)continue;
                PickerThumbnails.Slot s=find(cell,PickerThumbnails.Slot.class,null);if(s!=null && s.getDrawable() instanceof BitmapDrawable d)return d.getBitmap();}
        }throw new AssertionError("No visible bitmap for "+name);
    }
    @Test @Config(qualifiers="zh-rCN-w412dp-h800dp-port-mdpi",shadows=FrameFixture.class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void packagedElectronOpensTheAndroidPagesAndReadsTheOriginal() throws Exception{
        Path work=Files.createTempDirectory(Paths.get(System.getProperty("demoInputs")).getParent(),"picker-ui-");
        ActivityController<PickerActivity> owner=Robolectric.buildActivity(PickerActivity.class).setup();
        PickerActivity parent=owner.get();PickerStorage.seed(parent);
        PickPaths paths=PickerStorage.paths(parent,false);
        Path sample=paths.local.toPath().resolve("示例项目");
        Bitmap pixels=Bitmap.createBitmap(24,12,Bitmap.Config.ARGB_8888);pixels.eraseColor(0xff229944);
        try(var out=Files.newOutputStream(sample.resolve("样图.png"))){assertTrue(pixels.compress(Bitmap.CompressFormat.PNG,100,out));}pixels.recycle();
        Files.copy(Paths.get(System.getenv("PICKER_TEST_VIDEO")),sample.resolve("录屏.mp4"));
        String videoPath=sample.resolve("录屏.mp4").toString();
        Bitmap frame=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);frame.eraseColor(0xff3158a4);
        String decodedPoster=System.getenv("PICKER_TEST_POSTER");
        if(decodedPoster!=null){Bitmap decoded=android.graphics.BitmapFactory.decodeFile(decodedPoster);assertNotNull(decoded);
            new Canvas(frame).drawBitmap(decoded,null,new android.graphics.Rect(0,0,64,64),null);decoded.recycle();}
        ShadowMediaMetadataRetriever.addMetadata(videoPath,MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH,"960");
        ShadowMediaMetadataRetriever.addMetadata(videoPath,MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT,"540");
        ShadowMediaMetadataRetriever.addMetadata(videoPath,MediaMetadataRetriever.METADATA_KEY_DURATION,"2000");
        ShadowMediaMetadataRetriever.addScaledFrame(org.robolectric.shadows.util.DataSource.toDataSource(videoPath),1000000L,64,64,frame);
        long epoch=1700000000000L;for(String s:List.of("README.md","样图.png","录屏.mp4"))
            Files.setLastModifiedTime(sample.resolve(s),java.nio.file.attribute.FileTime.fromMillis(epoch+=5000));
        PickerHost host=new PickerHost(parent);host.active(true);
        Files.writeString(work.resolve("fixture.json"),new JSONObject().put("root",paths.local.getPath())
                .put("wire",PickerStorage.channel(parent,host.id).getPath()).put("host","Android API 34 native picker Activity under Robolectric").toString());
        Process desktop=new ProcessBuilder("python3","-B",System.getProperty("pickerHarness"),work.toString())
                .redirectErrorStream(true).redirectOutput(work.resolve("driver.log").toFile()).start();
        JSONArray visits=new JSONArray();
        try {
            long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(230);
            while(desktop.isAlive() && System.nanoTime()<end){
                tick();ShadowActivity.IntentForResult launch=shadowOf(parent).getNextStartedActivityForResult();
                if(launch==null)continue;
                assertEquals(PickerHost.REQUEST,launch.requestCode);
                assertEquals(NativePickerActivity.class.getName(),launch.intent.getComponent().getClassName());
                String mode=launch.intent.getStringExtra("mode");int index=visits.length();
                String expected=index==0||index==3?"project":"refs";assertEquals(expected,mode);
                host.active(false);
                ActivityController<NativePickerActivity> ctl=Robolectric.buildActivity(NativePickerActivity.class,launch.intent).setup();
                NativePickerActivity picker=ctl.get();
                View decor=picker.getWindow().getDecorView();
                TypedValue floating=new TypedValue();assertTrue(picker.getTheme().resolveAttribute(android.R.attr.windowIsFloating,floating,true));assertNotEquals(0,floating.data);
                windowMode(picker,index==1);
                if(index==0){
                    named(row(picker,"示例项目"),"展开 示例项目");assertNotNull(row(picker,"src"));
                    assertFalse(find(row(picker,"示例项目"),RadioButton.class,null).isChecked());
                    assertTrue(row(picker,"示例项目").performClick());named(decor,"收藏当前目录");
                    press(picker,"书签");assertNotNull(row(picker,"Codex Projects"));assertNotNull(row(picker,"下载"));
                    assertNotNull(row(picker,"SDCard"));assertNotNull(row(picker,"相册"));assertNotNull(row(picker,"图片"));
                    assertNotNull(row(picker,"视频"));assertNotNull(row(picker,"Termux 根目录"));
                    assertTrue(row(picker,"示例项目").performClick());named(decor,"切换全屏");windowMode(picker,true);press(picker,"使用此文件夹");
                }else if(index==1){
                    assertEquals(new File(paths.local,"示例项目").getAbsolutePath(),launch.intent.getStringExtra("start"));
                    menu(picker,"排序方式");AlertDialog sort=ShadowAlertDialog.getLatestAlertDialog();View form=sort.getWindow().getDecorView();
                    find(form,RadioButton.class,"按日期").performClick();find(form,CheckBox.class,"仅应用于此文件夹").performClick();
                    find(form,CheckBox.class,"逆向排序").performClick();sort.getButton(-1).performClick();tick();
                    var dateOrder=new PickerOrder(PickerOrder.Key.DATE,true);
                    var store=new PickerOrder.Store(parent.getSharedPreferences("picker-sort",Context.MODE_PRIVATE));
                    assertEquals(dateOrder,store.forDir(sample.toFile()));assertEquals(PickerOrder.DEFAULT,store.forDir(paths.local));
                    List<String> sorted=List.of("示例项目","src","录屏.mp4","样图.png","README.md");
                    for(int retry=0;retry<80&&!names(picker).equals(sorted);retry++)tick();assertEquals(sorted,names(picker));
                    named(row(picker,"README.md"),"选择文件 README.md");named(row(picker,"src"),"选择文件夹 src");
                    named(row(picker,"src"),"展开 src");assertNotNull(row(picker,"入口 说明.txt"));assertNotNull(row(picker,"README.md"));
                    assertFalse(find(row(picker,"入口 说明.txt"),CheckBox.class,null).isChecked());
                    menu(picker,"过滤");EditText field=find(decor,EditText.class,null);field.setText("*.TXT");
                    assertEquals(List.of("示例项目","src","入口 说明.txt"),names(picker));assertNotNull(find(decor,Button.class,"引用（2）"));
                    named(decor,"恢复浮窗");windowMode(picker,false);assertEquals("*.TXT",field.getText().toString());
                    field.setText("gone.no-such-file");assertEquals(List.of("示例项目"),names(picker));assertNotNull(row(picker,"没有匹配的项目"));
                    named(decor,"清空过滤");named(decor,"关闭过滤");assertNotNull(row(picker,"README.md"));
                    menu(picker,"排序方式");sort=ShadowAlertDialog.getLatestAlertDialog();sort.getButton(-3).performClick();tick();
                    AlertDialog manage=ShadowAlertDialog.getLatestAlertDialog();ListView cases=manage.getListView();assertEquals(1,cases.getCount());
                    cases.performItemClick(cases.getAdapter().getView(0,null,cases),0,0);manage.getButton(-1).performClick();tick();
                    assertFalse(new PickerOrder.Store(parent.getSharedPreferences("picker-sort",Context.MODE_PRIVATE)).isLocal(sample.toFile()));
                    captureCard(picker,"picker-tree.png");
                    assertEquals(0xff229944,thumbnail(picker,"样图.png").getPixel(8,4));
                    assertEquals(frame.getPixel(15,23),thumbnail(picker,"录屏.mp4").getPixel(15,23));captureCard(picker,"picker-tree.png");
                    named(row(picker,"src"),"收起 src");
                    assertTrue(row(picker,"样图.png").performClick());
                    ImageView iv=(ImageView)desc(decor,"图片预览");assertNotNull(iv);
                    for(int retry=0;retry<120&&iv.getDrawable()==null;retry++)tick();
                    assertTrue(iv.getDrawable() instanceof BitmapDrawable);
                    Bitmap real=((BitmapDrawable)iv.getDrawable()).getBitmap();assertEquals(24,real.getWidth());assertEquals(12,real.getHeight());
                    assertEquals(0x229944,real.getPixel(8,4)&0xffffff);named(decor,"切换全屏");windowMode(picker,true);
                    named(decor,"恢复浮窗");windowMode(picker,false);press(picker,"返回");
                    assertFalse(find(row(picker,"样图.png"),CheckBox.class,null).isChecked());
                    // MediaPlayer transport is simulated by Robolectric; no hardware decode is claimed.
                    MediaPlayer[] mp={null};ShadowMediaPlayer[] sm={null};
                    ShadowMediaPlayer.setCreateListener((player,shadow)->{mp[0]=player;sm[0]=shadow;});
                    ShadowMediaPlayer.setMediaInfoProvider(ds->new ShadowMediaPlayer.MediaInfo(12000,5));
                    assertTrue(row(picker,"录屏.mp4").performClick());SurfaceView sv=(SurfaceView)desc(decor,"视频预览");assertNotNull(sv);
                    var holder=shadowOf(sv).getFakeSurfaceHolder();for(var cb:holder.getCallbacks())cb.surfaceCreated(holder);tick();
                    assertNotNull(mp[0]);assertTrue(mp[0].isPlaying());press(picker,"暂停");assertFalse(mp[0].isPlaying());
                    SeekBar slider=find(decor,SeekBar.class,null);assertNotNull(slider);int size=slider.getWidth();
                    if(size==0){size=160;slider.layout(0,0,size,40);}
                    for(int event:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
                        MotionEvent motion=MotionEvent.obtain(1,2,event,size*.67f,18,0);slider.dispatchTouchEvent(motion);motion.recycle();}
                    tick();assertTrue("seek",mp[0].getCurrentPosition()>1000);press(picker,"播放");assertTrue(mp[0].isPlaying());
                    press(picker,"返回");assertEquals("END",sm[0].getState().name());
                    assertFalse(find(row(picker,"录屏.mp4"),CheckBox.class,null).isChecked());
                    press(picker,"书签");View favorite=row(picker,"示例项目");captureCard(picker,"picker-bookmarks.png");named(favorite,"移除书签 示例项目");
                    assertFalse(new PickerBookmarks(paths,PickerStorage.prefs(parent)).isCustom(sample.toFile()));
                    assertTrue(row(picker,"示例目录").performClick());named(row(picker,"示例项目"),"展开 示例项目");
                    assertTrue(find(row(picker,"src"),CheckBox.class,null).isChecked());
                    assertTrue(find(row(picker,"README.md"),CheckBox.class,null).isChecked());press(picker,"引用（2）");
                }else{
                    if(index==2){assertTrue(row(picker,"README.md").performClick());MotionEvent outside=MotionEvent.obtain(0,0,MotionEvent.ACTION_OUTSIDE,-100,-100,0);
                        picker.onTouchEvent(outside);outside.recycle();assertTrue(picker.isFinishing());}
                    else press(picker,"取消");
                }
                int result=shadowOf(picker).getResultCode();Intent data=shadowOf(picker).getResultIntent();
                assertEquals(index<2?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
                visits.put(mode+":"+(result==Activity.RESULT_OK?"ok":"cancel"));ctl.pause().stop().destroy();
                host.result(result,data);host.active(true);
            }
            assertFalse("Timed out: "+work,desktop.isAlive());
            assertEquals("See "+work+" | "+Files.readString(work.resolve("driver.log")),0,desktop.exitValue());
            assertEquals(4,visits.length());
            JSONObject proof=new JSONObject(Files.readString(work.resolve("passed.json"))).put("nativeActivityResults",visits).put("physicalPhoneTested",false)
                .put("inAppFloatingWindow",true).put("treeExpansionIndependentOfSelection",true).put("bookmarksPersistedAndRemoved",true)
                .put("imagePreview","decoded source pixels checked").put("videoControls","Robolectric: play, pause, seek, release; no device decode claimed")
                .put("selectionSurvivedMediaBookmarksAndCollapse",true);
            proof.put("sort","date descending, local scope, persisted and removed through the dialog")
                .put("filter","wildcard, no match, ancestors, selection retained")
                .put("windowMode","first floating; full persisted into next request; floating restored and remembered; preview toggle")
                .put("thumbnails","visible image pixels and video frame checked; platform video retriever simulated");
            Files.writeString(Paths.get(System.getenv("PICKER_EVIDENCE")),proof.toString(2)+"\n");
        }finally{if(desktop.isAlive())desktop.destroy();host.close();owner.pause().stop().destroy();}
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) public void recycledRowDropsLateThumbnailsAndReusesCachedBitmap()throws Exception{
        ActivityController<PickerActivity> ctl=Robolectric.buildActivity(PickerActivity.class).setup();Activity a=ctl.get();
        PickerStyle ui=new PickerStyle(a);CountDownLatch started=new CountDownLatch(1),release=new CountDownLatch(1),done=new CountDownLatch(1);
        AtomicInteger runs=new AtomicInteger();Bitmap first=Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888),second=first.copy(Bitmap.Config.ARGB_8888,true);
        PickerThumbnails th=new PickerThumbnails(ui,(k,sz,cancel)->{if(k.video()){started.countDown();try{release.await(4,TimeUnit.SECONDS);}
            catch(InterruptedException e){Thread.currentThread().interrupt();}done.countDown();return first;}runs.incrementAndGet();return second;});
        FrameLayout panel=new FrameLayout(a);a.setContentView(panel);PickerThumbnails.Slot slot=th.new Slot();panel.addView(slot);
        var key=new PickerThumbnails.Key(new File("b"),2,2,false);
        try{slot.bind(new PickerThumbnails.Key(new File("a"),1,1,true),null,false);assertTrue(started.await(4,TimeUnit.SECONDS));slot.bind(key,null,false);
            for(int i=0;i<80&&!(slot.getDrawable() instanceof BitmapDrawable);i++)tick();
            assertSame(second,((BitmapDrawable)slot.getDrawable()).getBitmap());release.countDown();assertTrue(done.await(4,TimeUnit.SECONDS));tick();
            assertSame(second,((BitmapDrawable)slot.getDrawable()).getBitmap());slot.bind(null,null,false);slot.bind(key,null,false);
            assertSame(second,((BitmapDrawable)slot.getDrawable()).getBitmap());assertEquals(1,runs.get());
        }finally{release.countDown();th.close();ctl.pause().stop().destroy();}
    }
    @Test public void bookmarksUseTheCurrentVolumeAndOnlyTheOwningEmbeddedTermuxReceipt()throws Exception{
        Context c=RuntimeEnvironment.getApplication();File data=c.getDataDir().getCanonicalFile();
        File root=new File(data,"env"),usr=new File(root,"usr");assertTrue(usr.mkdirs()||usr.isDirectory());
        File receipt=new File(c.getFilesDir(),"termux-runtime-installed.json");
        JSONObject stamp=new JSONObject().put("schema","codex.termux.installation.v1").put("backend","termux").put("root",root.getPath());
        Files.writeString(receipt.toPath(),stamp.toString());assertNull(PickerStorage.embeddedRoot(c));
        Context owner=new ContextWrapper(c){@Override public String getPackageName(){return "com.ai.codex";}};
        assertEquals(root,PickerStorage.embeddedRoot(owner));
        File phone=new File(c.getCacheDir(),"emulated/10"),local=c.getFilesDir();
        PickerBookmarks b=new PickerBookmarks(new PickPaths(local,phone,root),PickerStorage.prefs(c));
        Map<String,File> m=new HashMap<>();for(var p:b.entries())m.put(p.name(),p.dir());
        assertEquals(new File(phone,"codex/Projects"),m.get("Codex Projects"));assertEquals(new File(phone,"Download"),m.get("下载"));
        assertEquals(phone,m.get("SDCard"));assertEquals(new File(phone,"DCIM"),m.get("相册"));assertEquals(root,m.get("Termux 根目录"));
        stamp.put("root",phone.getPath());Files.writeString(receipt.toPath(),stamp.toString());assertNull(PickerStorage.embeddedRoot(owner));
    }
}
