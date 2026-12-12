package com.ai.codex.vapreview;

import android.content.Context;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import org.apache.commons.compress.archivers.tar.*;

/** Optional browseable copy of regular files in the pinned stock payload; never installs or runs it. */
final class TermuxPickerCopy {
    static final String ENTRY="assets/termux-runtime/runtime.tgz";
    static final long BYTES=590256498L, ARCHIVE=235912027L;
    static final String HASH="493cb092364a3a18b7cf9d0331764235e17cb8e0f8247de3cbbb1954170fa930";
    static synchronized void prepare(Context c,PickerBookmarks places)throws Exception{
        File dest=places.snapshot();if(new File(dest,"usr").isDirectory())return;
        if(Files.exists(dest.toPath(),LinkOption.NOFOLLOW_LINKS))throw new IOException("副本位置已被占用，未覆盖现有文件");
        List<File> candidates=new ArrayList<>();
        try{String apk=c.getPackageManager().getApplicationInfo("com.ai.codex",0).publicSourceDir;
            if(apk!=null)candidates.add(new File(apk));}catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
        if(places.paths.phone!=null)candidates.add(new File(places.paths.phone,"Download/Codex-Android-1.0.0.4-full.apk"));
        Path stage=c.getFilesDir().toPath().resolve("prepare-picker-termux-v1");
        RuntimeStore.discardStaging(stage);
        for(File apk:candidates){
            if(!apk.isFile()||!apk.canRead())continue;
            try(ZipFile zip=new ZipFile(apk)){
                ZipEntry payload=zip.getEntry(ENTRY);if(payload==null||payload.getSize()!=ARCHIVE)continue;
                if(c.getFilesDir().getUsableSpace()<BYTES+48L*1024*1024)throw new IOException("请至少留出 620 MiB 空间再准备副本");
                Files.createDirectory(stage);
                try(InputStream in=zip.getInputStream(payload)){
                    extract(in,stage);Files.move(stage,dest.toPath(),StandardCopyOption.ATOMIC_MOVE);return;
                }finally{RuntimeStore.discardStaging(stage);}
            }
        }
        throw new IOException("没有找到匹配的完整包。可开启手机存储访问，并将 Codex-Android-1.0.0.4-full.apk 放到 Download 后重试。");
    }
    static void extract(InputStream source,Path stage)throws Exception{
        MessageDigest digest=MessageDigest.getInstance("SHA-256");long total=0;int files=0,entries=0;
        byte[] buf=new byte[65536];
        try(DigestInputStream checked=new DigestInputStream(source,digest);
            TarArchiveInputStream tar=new TarArchiveInputStream(new GZIPInputStream(checked,65536))){
            TarArchiveEntry e;
            while((e=tar.getNextEntry())!=null){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                String name=e.getName();Path out=stage.resolve(name).normalize();
                if(++entries>9096 || !name.startsWith("usr/") || !out.startsWith(stage.resolve("usr"))
                        || !stage.relativize(out).toString().equals(name))throw new IOException("安装包目录不匹配");
                if(e.isSymbolicLink())continue;  // the picker never offers links as original files
                if(!e.isFile()||e.getSize()<0||e.getSize()>BYTES-total)throw new IOException("安装包内容不匹配");
                Files.createDirectories(out.getParent());long n=0;
                try(OutputStream file=Files.newOutputStream(out,StandardOpenOption.CREATE_NEW)){
                    for(int count;(count=tar.read(buf))!=-1;){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                        n+=count;file.write(buf,0,count);}
                }
                if(n!=e.getSize())throw new EOFException();total+=n;files++;
            }
            while(checked.read(buf)!=-1){}
        }
        StringBuilder hex=new StringBuilder();for(byte value:digest.digest())hex.append(String.format(Locale.ROOT,"%02x",value&255));
        if(total!=BYTES||files!=7595||entries!=9096||!HASH.contentEquals(hex))throw new IOException("Termux 安装包校验失败");
    }
}
