package com.ai.codex.vapreview;

import com.ai.codex.install.RootfsExtractor;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Builds the player's private layout from the authenticated stock image. */
final class EngineLayout {
    private final Set<String> payloads = new HashSet<>();
    private final Map<String, String> aliases = new LinkedHashMap<>();

    static EngineLayout read(InputStream manifest) throws IOException {
        EngineLayout layout = new EngineLayout();
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(manifest, StandardCharsets.UTF_8))) {
            for (String line; (line = lines.readLine()) != null;) {
                line = line.trim();
                if (line.isEmpty()) continue;
                int arrow = line.indexOf(" -> ");
                if (arrow < 0) layout.payloads.add(line);
                else layout.aliases.put(line.substring(0, arrow), line.substring(arrow + 4));
            }
        }
        return layout;
    }

    Path prepare(InputStream image, Path stage, RootfsExtractor.Spec spec, RootfsExtractor.Posix posix) throws IOException {
        Path root = RootfsExtractor.prepareSubset(image, stage, spec, posix, payloads).root;
        // prepareSubset requires each selected root to be a real file or directory.
        // Recreate the checked-in Debian aliases only after their payloads are verified.
        for (Map.Entry<String, String> alias : aliases.entrySet()) {
            Path link = root.resolve(alias.getKey());
            Path value = Paths.get(alias.getValue());
            Path target = link.getParent().resolve(value).normalize();
            if (value.isAbsolute() || !target.startsWith(root) || !Files.exists(target))
                throw new IOException("Missing player alias target: " + alias.getKey());
            Files.createSymbolicLink(link, value);
        }
        for (String path : new String[]{"dev/shm", "proc", "sys", "system", "apex", "tmp", "run", "var/lib/dbus", "home",
                "root", "preview", "media-input", "opt/termux-va", "usr/lib/chatgpt/resources"})
            Files.createDirectories(root.resolve(path));
        Files.createFile(root.resolve("usr/lib/chatgpt/resources/app.asar"));
        return root;
    }
}
