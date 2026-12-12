package com.ai.codex.vapreview;

import com.ai.codex.install.RootfsExtractor;
import org.json.JSONObject;
import org.junit.Assume;
import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipInputStream;

import static org.junit.Assert.*;

public class FullApkImportTest {
    private static final RootfsExtractor.Posix HOST = new RootfsExtractor.Posix() {
        public void chmod(Path p, int mode) throws IOException { Files.setAttribute(p, "unix:mode", mode); }
        public void syncDirectory(Path p) throws IOException {
            try (FileChannel dir = FileChannel.open(p, StandardOpenOption.READ)) { dir.force(true); }
        }
        public void setSymlinkModified(Path p, FileTime time) { /* matches the Android demo */ }
    };

    @Test public void fullApkImportsFromAnOsPipeAndThePlayerTreeSurvivesPublication() throws Exception {
        String fixture = System.getenv("CODEX_DEMO_TEST_APK");
        Assume.assumeTrue("Set CODEX_DEMO_TEST_APK to the full 1.0.0.4 APK", fixture != null && !fixture.isEmpty());
        Path inputs = Paths.get(System.getProperty("demoInputs"));
        JSONObject json = new JSONObject(Files.readString(inputs.resolve("assets/engine.json")));
        RootfsExtractor.Spec spec = new RootfsExtractor.Spec(json.getString("sha256"), json.getLong("compressedBytes"),
                json.getLong("payloadBytes"), json.getLong("maxTarBytes"), json.getInt("members"));
        EngineLayout layout = EngineLayout.read(Files.newInputStream(Paths.get(System.getProperty("demoGuest"), "engine-paths.txt")));
        var privateDir = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"));
        Path scratch = Files.createTempDirectory(inputs.getParent().toRealPath(), "full-apk-import-", privateDir);
        try {
            Path stage = Files.createDirectory(scratch.resolve("stage"), privateDir);
            Process producer = new ProcessBuilder("cat", "--", fixture).redirectError(ProcessBuilder.Redirect.INHERIT).start();
            Path root = scratch.resolve("player-runtime-v1");
            try (ZipInputStream apk = new ZipInputStream(new BufferedInputStream(producer.getInputStream(), 65536))) {
                assertTrue("No matching engine in picked APK", ApkImage.positionAtImage(apk, spec.compressedBytes));
                Files.move(layout.prepare(apk, stage, spec, HOST), root, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                // The importer ends at the image, before the rest of the APK, as on the phone.
                producer.destroy();
                if (!producer.waitFor(5, TimeUnit.SECONDS)) producer.destroyForcibly().waitFor();
            }
            for (String file : new String[]{"usr/lib/chatgpt/ChatGPT", "bin/sh", "lib/ld-linux-aarch64.so.1",
                    "usr/bin/dbus-run-session", "usr/bin/python3", "usr/bin/pulseaudio"}) {
                Path path = root.resolve(file);
                assertTrue(file, Files.isExecutable(path));
                assertTrue(file, path.toRealPath().startsWith(root));
                try (InputStream in = Files.newInputStream(path)) {
                    byte[] header = in.readNBytes(20);
                    assertEquals(file, 20, header.length);
                    assertArrayEquals(file, new byte[]{127, 'E', 'L', 'F'}, java.util.Arrays.copyOf(header, 4));
                    assertEquals(file, 183, Byte.toUnsignedInt(header[18]) + (Byte.toUnsignedInt(header[19]) << 8));
                }
            }
            assertEquals("usr/bin", Files.readSymbolicLink(root.resolve("bin")).toString());
            assertTrue(Files.isSameFile(root.resolve("sbin"), root.resolve("usr/sbin")));
            assertTrue(Files.isSameFile(root.resolve("lib/ld-linux-aarch64.so.1"), root.resolve("usr/lib/aarch64-linux-gnu/ld-linux-aarch64.so.1")));
            assertEquals(0, Files.size(root.resolve("usr/lib/chatgpt/resources/app.asar")));
            assertTrue(Files.isDirectory(root.resolve("opt/termux-va")));
            assertTrue("D-Bus must resolve the player UID", Files.readAllLines(root.resolve("etc/passwd"))
                    .stream().anyMatch(line -> line.startsWith("nobody:x:65534:65534:")));
            assertTrue(Files.readAllLines(root.resolve("etc/group")).stream().anyMatch(line -> line.startsWith("nogroup:x:65534:")));
            assertFalse(Files.exists(root.resolve("usr/lib/chatgpt/resources/webview.asar")));
        } finally { removePrivateTree(scratch); }
    }

    private static void removePrivateTree(Path path) throws IOException {
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            HOST.chmod(path, 0700);
            try (DirectoryStream<Path> children = Files.newDirectoryStream(path)) {
                for (Path child : children) removePrivateTree(child);
            }
        }
        Files.delete(path);
    }
}
