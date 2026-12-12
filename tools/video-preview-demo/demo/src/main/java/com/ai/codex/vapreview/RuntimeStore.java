package com.ai.codex.vapreview;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.system.Os;
import android.system.OsConstants;
import com.ai.codex.install.RootfsExtractor;
import org.json.JSONObject;
import java.io.*;
import java.nio.file.*;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

public final class RuntimeStore {
    public static File engine(Context c) { return new File(c.getFilesDir(), "player-runtime-v1"); }
    public static File driver(Context c) throws Exception { return new File(c.getFilesDir(), "mesa-"+spec(c,"driver.json").sha256.substring(0,16)); }
    public static File mediaDir(Context c) { return new File(c.getCacheDir(), "preview-media"); }
    public static File sessionDir(Context c) { return new File(c.getFilesDir(), "session"); }
    public static File newSessionTemp(Context c) throws IOException {
        File parent=new File(c.getCacheDir(),"vx");directory(parent);
        File current=new File(parent,java.util.UUID.randomUUID().toString().substring(0,8));
        Files.createDirectory(current.toPath());
        return current;
    }
    public static void pruneOldSessions(Context c,File current) throws IOException {
        File parent=new File(c.getCacheDir(),"vx").getCanonicalFile();
        if(!current.getCanonicalFile().getParentFile().equals(parent))throw new IOException("Invalid demo session");
        File[] old=parent.listFiles();
        if(old!=null) for(File file:old) if(!file.getName().equals(current.getName()) && file.getName().matches("[a-f0-9]{8}")) {
            try {discardStaging(file.toPath());}
            catch(IOException e) {android.util.Log.w("VideoPreview","Could not clear a previous session",e);}
        }
    }
    public static void directory(File f) throws IOException {
        if (!f.isDirectory() && !f.mkdirs() && !f.isDirectory()) throw new IOException("无法创建 " + f.getName());
    }
    static class NeedFullApk extends IOException {
        NeedFullApk() { super("请选择 Codex 1.0.0.4 完整 APK，首次只需读取一次。"); }
    }

    private static final RootfsExtractor.Posix POSIX = new RootfsExtractor.Posix() {
        public void chmod(Path path,int mode) throws IOException {
            try { Os.chmod(path.toString(),mode); } catch (android.system.ErrnoException e) {throw new IOException(e);}
        }
        public void syncDirectory(Path path) throws IOException {
            try {
                FileDescriptor fd=Os.open(path.toString(),OsConstants.O_RDONLY|OsConstants.O_NOFOLLOW|OsConstants.O_CLOEXEC,0);
                try {
                    if (!OsConstants.S_ISDIR(Os.fstat(fd).st_mode)) throw new IOException("Not a directory");
                    Os.fsync(fd);
                } finally { Os.close(fd); }
            } catch (android.system.ErrnoException e) { throw new IOException(e); }
        }
        // On Android utimensat on symlinks needs JNI. The demo never uses link mtimes.
        public void setSymlinkModified(Path p, java.nio.file.attribute.FileTime t) {}
    };

    static void discardStaging(Path dir) throws IOException {
        if (!Files.exists(dir,LinkOption.NOFOLLOW_LINKS)) return;
        if (Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS)) {
            // A failed extraction may already have applied guest directory modes.
            POSIX.chmod(dir,0700);
            try(DirectoryStream<Path> children=Files.newDirectoryStream(dir)) {
                for(Path child:children) discardStaging(child);
            }
        }
        Files.delete(dir);
    }
    private static RootfsExtractor.Spec spec(Context c,String file) throws Exception {
        try (InputStream in=c.getAssets().open(file)) {
            JSONObject j=new JSONObject(new BufferedReader(new InputStreamReader(in,java.nio.charset.StandardCharsets.UTF_8)).readLine());
            return new RootfsExtractor.Spec(j.getString("sha256"),j.getLong("compressedBytes"),j.getLong("payloadBytes"),
                    j.getLong("maxTarBytes"),j.getInt("members"));
        }
    }
    private static void install(Context c, InputStream in, RootfsExtractor.Spec expected, File target, EngineLayout layout) throws Exception {
        Path stage=new File(c.getFilesDir(),"prepare-"+target.getName()).getCanonicalFile().toPath();
        discardStaging(stage);
        Files.createDirectory(stage);
        POSIX.chmod(stage,0700);
        try {
            Path root=layout==null ? RootfsExtractor.prepare(in,stage,expected,POSIX).root
                    : layout.prepare(in,stage,expected,POSIX);
            Files.move(root,target.toPath(),StandardCopyOption.ATOMIC_MOVE);
        } finally { discardStaging(stage); }
    }
    static synchronized void prepareZink(Context c) throws Exception {
        File parent=new File(engine(c),"opt/codex-gpu");directory(parent);
        File target=new File(parent,"mesa-26.2.2-codex5");
        if(!target.isDirectory())try(InputStream in=c.getAssets().open("zink.tgz")) {
            install(c,in,spec(c,"zink.json"),target,null);
        }
    }
    static synchronized void prepare(Context c, Uri apk, Consumer<String> progress) throws Exception {
        if(!engine(c).isDirectory()) {
            RootfsExtractor.Spec image=spec(c,"engine.json");
            EngineLayout layout=EngineLayout.read(c.getAssets().open("engine-paths.txt"));
            if (apk!=null) {
                progress.accept("正在读取所选 Codex 完整 APK…");
                // The provider may grant only this stream (including a pipe or a slice).
                // Reopening its descriptor by pathname loses the provider grant.
                try(InputStream document=c.getContentResolver().openInputStream(apk)) {
                    if(document==null) throw new IOException("无法读取所选 APK，请重新选择文件。");
                    try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(document,64*1024))) {
                        if(!ApkImage.positionAtImage(zip,image.compressedBytes)) throw new NeedFullApk();
                        progress.accept("正在校验并提取桌面运行环境…");
                        install(c,zip,image,engine(c),layout);
                    }
                }
            } else {
                String path;
                try { path=c.getPackageManager().getApplicationInfo("com.ai.codex",0).publicSourceDir; }
                catch(PackageManager.NameNotFoundException e) { throw new NeedFullApk(); }
                if(path==null || !new File(path).canRead())throw new NeedFullApk();
                try(ZipFile zip=new ZipFile(path)) {
                    ZipEntry entry=zip.getEntry(ApkImage.ENTRY);
                    if(entry==null || entry.getSize()!=image.compressedBytes) throw new NeedFullApk();
                    progress.accept("正在校验并提取桌面运行环境…");
                    try(InputStream in=zip.getInputStream(entry)) { install(c,in,image,engine(c),layout); }
                }
            }
        }
        if(!driver(c).isDirectory()) {
            progress.accept("正在准备 Termux:VA 驱动…");
            try(InputStream in=c.getAssets().open("driver.tgz")) { install(c,in,spec(c,"driver.json"),driver(c),null); }
        }
        directory(sessionDir(c));
        for(String name:new String[]{"session.py","player.html","picker.html","picker-page.js","audio.pa","preview.asar","bench.html","ui-bench.html","ui-base.css","ui-composer.css","ui-source.json"}) {
            File dest=new File(sessionDir(c),name);
            try(InputStream in=c.getAssets().open(name)) {
                Files.copy(in,dest.toPath(),StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }
}
