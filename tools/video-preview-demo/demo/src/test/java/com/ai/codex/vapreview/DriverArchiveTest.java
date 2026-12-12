package com.ai.codex.vapreview;

import com.ai.codex.install.RootfsExtractor;
import java.io.InputStream;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class DriverArchiveTest {
    @Test public void actualApkDriverExtractsWithTheSameCodeAsFirstLaunch() throws Exception {
        Path assets=Paths.get(System.getProperty("demoInputs"),"assets");
        JSONObject spec=new JSONObject(Files.readString(assets.resolve("driver.json")));
        Path tmp=Files.createTempDirectory("demo-driver-",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        try (InputStream stream=Files.newInputStream(assets.resolve("driver.tgz"))) {
            RootfsExtractor.Prepared result=RootfsExtractor.prepare(stream,tmp,new RootfsExtractor.Spec(spec.getString("sha256"),
                    spec.getLong("compressedBytes"),spec.getLong("payloadBytes"),spec.getLong("maxTarBytes"),spec.getInt("members")),
                    new RootfsExtractor.Posix() {
                        public void chmod(Path path,int mode) throws java.io.IOException {Files.setAttribute(path,"unix:mode",mode);}
                        public void syncDirectory(Path path) {}
                    });
            Path lib=result.root.resolve("usr/lib/aarch64-linux-gnu");
            assertTrue(Files.isSameFile(lib.resolve("dri/termuxva_drv_video.so"),lib.resolve("libgallium-27.0.0-devel.so")));
            assertTrue(Files.size(lib.resolve("libtva_drm_shim_wayland.so"))>0);
            assertTrue(Files.isSameFile(lib.resolve("libEGL.so.1"),lib.resolve("libEGL.so.1.1.0")));
            String vendor=new JSONObject(Files.readString(result.root.resolve("egl-vendor.json"))).getJSONObject("ICD").getString("library_path");
            String turnip=new JSONObject(Files.readString(result.root.resolve("usr/share/vulkan/icd.d/freedreno_icd.aarch64.json")))
                    .getJSONObject("ICD").getString("library_path");
            assertEquals("/opt/termux-va/usr/lib/aarch64-linux-gnu/libEGL_mesa.so.0",vendor);
            assertEquals("/opt/termux-va/usr/lib/aarch64-linux-gnu/libvulkan_freedreno.so",turnip);
        } finally {
            try (var paths=Files.walk(tmp)) {
                for(Path path:paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }
}
