package com.ai.codex.vapreview;

import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Locates the pinned image in a single, forward-only read of a picked document. */
final class ApkImage {
    static final String ENTRY = "assets/phone-runtime/codex-phone-rootfs.tgz";
    // The full 1.0.0.4 APK has 88 entries / 46 MiB uncompressed before the image.
    private static final int MAX_PRECEDING_ENTRIES = 4096;
    private static final long MAX_PRECEDING_BYTES = 256L * 1024 * 1024;

    private ApkImage() {}

    static boolean positionAtImage(ZipInputStream apk, long expectedBytes) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long remaining = MAX_PRECEDING_BYTES;
        for (int i = 0; i <= MAX_PRECEDING_ENTRIES; i++) {
            ZipEntry entry = apk.getNextEntry();
            if (entry == null) return false;
            if (ENTRY.equals(entry.getName())) {
                // A streaming ZIP can specify its size after the data. The extractor
                // enforces the trusted byte count and SHA-256 before using the image.
                return entry.getSize() == -1 || entry.getSize() == expectedBytes;
            }
            if (i == MAX_PRECEDING_ENTRIES || entry.getSize() > remaining) return false;
            for (int n; (n = apk.read(buffer)) != -1;) {
                if (n > remaining) return false;
                remaining -= n;
            }
        }
        return false;
    }
}
