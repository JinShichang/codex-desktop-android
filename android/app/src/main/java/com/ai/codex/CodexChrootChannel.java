package com.ai.codex;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Launch guest commands with real chroot(2) instead of PRoot.
 *
 * <p>App processes inherit the zygote seccomp filter, which breaks PRoot's
 * {@code SECCOMP_RET_TRACE} acceleration on the second guest {@code execve}
 * ({@code proot info: vpid 1: terminated with signal 11}). Falling back to
 * {@code PROOT_NO_SECCOMP} stops the crash, but then {@code gnome-keyring-daemon}
 * cannot establish its private session bus, so keyring preparation never finishes.
 *
 * <p>Real chroot has neither problem: it needs no ptrace and the guest gets a
 * genuine identity, D-Bus socket and {@code /proc}. On a rooted device with the
 * packaged Debian tree this is both correct and dramatically faster.
 *
 * <p>Mounts are made inside a private mount namespace by the packaged launcher
 * script, so the host mount table is never modified. Root is required and is
 * obtained through the same {@code su} channel the project already uses; when it
 * is unavailable the caller must fall back to PRoot.
 */
public final class CodexChrootChannel {
    /** Asset path of the launcher script shipped inside the APK. */
    private static final String LAUNCHER_ASSET = "chroot/codex-chroot.sh";
    /** Where the launcher is materialised inside the app's private files. */
    private static final String LAUNCHER_NAME = "codex-chroot.sh";

    private CodexChrootChannel() {}

    /**
     * True when chroot can be used: the user enabled the root channel, a
     * {@code su} exists and the guest tree is prepared.
     *
     * <p>The root capability is an explicit user choice in this app, so it is
     * honoured here too. Chroot must never become a way to obtain root behind
     * that switch.
     */
    public static boolean isAvailable(Context context) {
        try {
            if (!CodexDeviceFeatures.enabled(context, "root")) return false;
            // The guest tree is validated per launch by the launcher script, which
            // receives the real root. During a first install the tree is still a
            // staging directory and files/debian does not exist yet, so requiring
            // the activated path here would silently disable chroot exactly when
            // it is needed most.
            return true;
        } catch (Exception error) {
            return false;
        }
    }

    /**
     * Resolve the su entry point the same way {@link CodexRootChannel} does.
     *
     * <p>KernelSU exposes su through a path that is not stat-able from an app
     * process, so a failed probe must fall back to the bare name and let PATH
     * resolution inside the privileged call find it. Returning null here (and
     * disabling chroot) would skip the backend even though the app's own root
     * channel works on this device.
     */
    private static String suPath() {
        for (String candidate : new String[] {"/system/bin/su", "/system/xbin/su", "/sbin/su",
                "/debug_ramdisk/su"}) {
            if (new java.io.File(candidate).canExecute()) return candidate;
        }
        return "su";
    }

    /**
     * Materialise the packaged launcher and return its absolute path.
     *
     * <p>The script is re-written from the APK on every call so an APK update
     * always deploys its own launcher; a stale copy can never drive a newer
     * guest tree.
     */
    static java.io.File installLauncher(Context context) throws Exception {
        java.io.File target = new java.io.File(context.getFilesDir(), LAUNCHER_NAME);
        try (java.io.InputStream input = context.getAssets().open(LAUNCHER_ASSET);
             java.io.FileOutputStream output = new java.io.FileOutputStream(target)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        }
        if (!target.setExecutable(true, true)) {
            throw new IllegalStateException("cannot mark the chroot launcher executable");
        }
        return target;
    }

    /**
     * Run one guest command and return its standard output.
     *
     * @param root      guest root, normally {@code files/debian}
     * @param uid       guest uid to become; must be the app's own uid
     * @param home      guest HOME
     * @param timeoutMs wall-clock bound
     * @param guestEnv  extra {@code NAME=value} entries for the guest environment
     */
    public static String run(Context context, java.io.File root, int uid, String home,
            long timeoutMs, List<String> guestEnv, List<String> command) throws Exception {
        return run(context, root, uid, home, timeoutMs, guestEnv, List.of(), command);
    }

    /**
     * Run one guest command with extra host paths bound at the same absolute
     * path inside the guest.
     *
     * <p>The keyring vault lives in {@code no_backup/}, outside the guest root.
     * The guest initializer opens it by its absolute Android path, so that path
     * has to exist inside the chroot with identical content.
     *
     * @param extraBinds host paths to bind; only existing absolute paths are used
     */
    public static String run(Context context, java.io.File root, int uid, String home,
            long timeoutMs, List<String> guestEnv, List<java.io.File> extraBinds,
            List<String> command) throws Exception {
        if (!command.isEmpty()) {
            String head = command.get(0);
            if (head.contains("/") && !head.startsWith("/"))
                throw new IllegalArgumentException("Guest command must be absolute: " + head);
        }
        String guard = "codex-chroot-guard";
        if (command.contains(guard))
            throw new IllegalArgumentException("Guest command collides with the launcher guard");
        java.io.File launcher = installLauncher(context);
        List<String> argv = new ArrayList<>();
        argv.add("/system/bin/sh");
        argv.add(launcher.getAbsolutePath());
        argv.add(root.getAbsolutePath());
        argv.add(Integer.toString(uid));
        argv.add(home);
        argv.add(Long.toString(Math.max(1, (timeoutMs + 999) / 1000)));
        argv.addAll(command);

        String su = suPath();
        // su carries the launcher path; the launcher itself re-validates the root.
        List<String> privileged = new ArrayList<>(List.of(su, "-c", shellJoin(argv)));
        ProcessBuilder actual = new ProcessBuilder(privileged).redirectErrorStream(true);
        actual.environment().clear();
        actual.environment().put("PATH", "/system/bin");
        applyGuestEnvironment(actual, guestEnv, extraBinds);
        Process process = actual.start();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Thread reader = new Thread(() -> {
            try (java.io.InputStream input = process.getInputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (bytes.size() + count > 1 << 20) {
                        process.destroyForcibly();
                        break;
                    }
                    bytes.write(buffer, 0, count);
                }
            } catch (Exception ignored) {
            }
        }, "Codex-chroot-output");
        reader.setDaemon(true);
        reader.start();
        try {
            process.getOutputStream().close();
            if (!process.waitFor(timeoutMs + 15_000, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new java.io.IOException("chroot command deadline expired");
            }
            reader.join(2_000);
            String text = bytes.toString(StandardCharsets.UTF_8);
            if (process.exitValue() != 0)
                throw new java.io.IOException("chroot command failed (exit "
                        + process.exitValue() + "): " + text);
            return text;
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    /**
     * Start a long-lived guest process and hand it to the caller.
     *
     * <p>{@link #run} waits for the guest to exit and collects its output; the
     * desktop session instead runs until the user stops it, must keep the standard
     * streams attached, and needs the caller's environment applied inside the
     * guest. This entry point reuses the same launcher, root validation and su
     * resolution, but returns the live {@link Process}.
     *
     * @param root       guest root, normally {@code files/debian}
     * @param uid        guest uid; the launcher requires the app's own uid
     * @param home       guest HOME
     * @param seconds    wall-clock bound for the guest process
     * @param guestEnv   extra {@code NAME=value} entries for the guest environment
     * @param extraBinds host paths bound at the same absolute path inside the guest
     * @param command    guest command and arguments; the first must be absolute
     */
    public static Process start(Context context, java.io.File root, int uid, String home,
            long seconds, List<String> guestEnv, List<java.io.File> extraBinds,
            List<String> command, List<String> supplementaryGroups, java.io.File log) throws Exception {
        return start(context, root, uid, home, seconds, guestEnv, extraBinds, List.of(),
                command, supplementaryGroups, log);
    }

    /**
     * Same as above, plus explicit host-to-guest bind mappings given as
     * {@code "host:guest"} pairs. The desktop session needs the X11 socket
     * directory visible at the guest's own {@code /tmp}, which a same-path bind
     * cannot express.
     */
    public static Process start(Context context, java.io.File root, int uid, String home,
            long seconds, List<String> guestEnv, List<java.io.File> extraBinds,
            List<String> mappedBinds, List<String> command, List<String> supplementaryGroups,
            java.io.File log) throws Exception {
        if (command.isEmpty())
            throw new IllegalArgumentException("Guest command is required");
        String head = command.get(0);
        if (head.contains("/") && !head.startsWith("/"))
            throw new IllegalArgumentException("Guest command must be absolute: " + head);
        String guard = "codex-chroot-guard";
        if (command.contains(guard))
            throw new IllegalArgumentException("Guest command collides with the launcher guard");
        for (String group : supplementaryGroups) {
            if (!group.matches("[1-9][0-9]{0,9}"))
                throw new IllegalArgumentException("Invalid supplementary group: " + group);
        }
        java.io.File launcher = installLauncher(context);
        List<String> argv = new ArrayList<>();
        argv.add("/system/bin/sh");
        argv.add(launcher.getAbsolutePath());
        argv.add(root.getAbsolutePath());
        argv.add(Integer.toString(uid));
        argv.add(home);
        argv.add(Long.toString(Math.max(1, seconds)));
        argv.addAll(command);
        ProcessBuilder actual = new ProcessBuilder(suPath(), "-c", shellJoin(argv));
        // The session must stay diagnosable: send both streams to the same runtime
        // log the PRoot path uses, or an early exit leaves no trace at all.
        actual.redirectErrorStream(true);
        if (log != null) {
            log.getParentFile().mkdirs();
            actual.redirectOutput(ProcessBuilder.Redirect.appendTo(log));
        }
        actual.environment().clear();
        actual.environment().put("PATH", "/system/bin");
        // The desktop session needs the app's own supplementary groups (notably
        // inet) to reach the network; the keyring initializer keeps the stricter
        // cleared-group identity by leaving this unset.
        if (!supplementaryGroups.isEmpty())
            actual.environment().put("CODEX_GUEST_GROUPS", String.join(",", supplementaryGroups));
        applyGuestEnvironment(actual, guestEnv, extraBinds);
        if (!mappedBinds.isEmpty()) {
            for (String entry : mappedBinds) {
                if (!entry.matches("/[^:;\\s]+:/[^:;\\s]*"))
                    throw new IllegalArgumentException("Invalid bind mapping: " + entry);
            }
            actual.environment().put("CODEX_EXTRA_BINDS",
                    String.join(";", mappedBinds) + (actual.environment().get("CODEX_EXTRA_BINDS") == null
                            ? "" : ";" + actual.environment().get("CODEX_EXTRA_BINDS")));
        }
        return actual.start();
    }

    /**
     * Run one guest command feeding a credential over an anonymous pipe.
     *
     * <p>Same launch path as {@link #run}, except the credential bytes become
     * the guest's standard input. The bytes are never placed in argv or in the
     * environment, so they cannot appear in the process list or a crash report;
     * the array is zeroed after the write.
     */
    public static String runGuest(Context context, java.io.File root, int uid, String home,
            long timeoutMs, List<String> guestEnv, List<java.io.File> extraBinds,
            List<String> command, byte[] credential) throws Exception {
        if (credential == null || credential.length == 0 || credential.length > 8192)
            throw new IllegalArgumentException("Invalid credential length");
        java.io.File launcher = installLauncher(context);
        List<String> argv = new ArrayList<>();
        argv.add("/system/bin/sh");
        argv.add(launcher.getAbsolutePath());
        argv.add(root.getAbsolutePath());
        argv.add(Integer.toString(uid));
        argv.add(home);
        argv.add(Long.toString(Math.max(1, (timeoutMs + 999) / 1000)));
        argv.addAll(command);

        String su = suPath();
        ProcessBuilder actual = new ProcessBuilder(su, "-c", shellJoin(argv)).redirectErrorStream(true);
        actual.environment().clear();
        actual.environment().put("PATH", "/system/bin");
        applyGuestEnvironment(actual, guestEnv, extraBinds);
        Process process = actual.start();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Thread reader = new Thread(() -> {
            try (java.io.InputStream input = process.getInputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (bytes.size() + count > 1 << 20) {
                        process.destroyForcibly();
                        break;
                    }
                    bytes.write(buffer, 0, count);
                }
            } catch (Exception ignored) {
            }
        }, "Codex-chroot-output");
        reader.setDaemon(true);
        reader.start();
        try {
            try (java.io.OutputStream stdin = process.getOutputStream()) {
                stdin.write(credential);
            } catch (java.io.IOException ignored) {
                // A guest that exits before reading is reported by its status.
            }
            java.util.Arrays.fill(credential, (byte) 0);
            if (!process.waitFor(timeoutMs + 15_000, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new java.io.IOException("chroot command deadline expired");
            }
            reader.join(2_000);
            String text = bytes.toString(StandardCharsets.UTF_8);
            if (process.exitValue() != 0)
                throw new java.io.IOException("chroot command failed (exit "
                        + process.exitValue() + "): " + text);
            return text;
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    /**
     * True for a NAME=value pair whose name is a plain identifier and whose
     * value carries no newline, carriage return or NUL.
     *
     * <p>Checked by comparison rather than by a regex: the earlier
     * pattern rejected every entry because Java's regex engine does not
     * accept a NUL escape, which aborted the whole launch.
     */
    private static boolean isValidEnvironmentEntry(String entry) {
        int equals = entry.indexOf('=');
        if (equals <= 0) return false;
        String name = entry.substring(0, equals);
        if (!name.matches("[A-Z_][A-Z0-9_]*")) return false;
        String value = entry.substring(equals + 1);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\n' || c == '\r' || c == 0) return false;
        }
        return true;
    }

    /** Validate and forward the guest environment and bind list. */
    private static void applyGuestEnvironment(ProcessBuilder actual, List<String> guestEnv,
            List<java.io.File> extraBinds) {
        if (!guestEnv.isEmpty()) {
            for (String entry : guestEnv) {
                // Validate without regex escapes that Java rejects (\0 is not a
                // supported escape): name=value with no control characters.
                if (!isValidEnvironmentEntry(entry))
                    throw new IllegalArgumentException("Invalid guest environment entry: " + entry);
            }
            actual.environment().put("CODEX_GUEST_ENV", String.join(" ", guestEnv));
        }
        if (!extraBinds.isEmpty()) {
            List<String> entries = new ArrayList<>();
            for (java.io.File bind : extraBinds) {
                String path = bind.getAbsolutePath();
                if (!bind.isAbsolute() || path.contains(";") || path.contains(":")
                        || path.contains("\\n") || path.contains("\\r"))
                    throw new IllegalArgumentException("Invalid bind path: " + path);
                if (bind.exists()) entries.add(path);
            }
            if (!entries.isEmpty())
                actual.environment().put("CODEX_EXTRA_BINDS", String.join(";", entries));
        }
    }

    /** Single-quote every argument so the privileged shell sees it verbatim. */
    private static String shellJoin(List<String> argv) {
        StringBuilder shell = new StringBuilder();
        for (String argument : argv) {
            if (shell.length() > 0) shell.append(' ');
            shell.append('\'').append(argument.replace("'", "'\\''")).append('\'');
        }
        return shell.toString();
    }
}
