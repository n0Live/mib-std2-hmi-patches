package hmi.wheelheat;

import hmi.patches.log.PatchLogger;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;

final class WheelHeatStore implements Runnable {
    private static final String DEFAULT_PATH = "/tsd/var/wheel-heat-memory.properties";
    private final File file = new File(System.getProperty("hmi.wheelheat.memory.path", DEFAULT_PATH));
    private final Properties values = new Properties();
    private final Set pendingRemovals = new HashSet();
    private boolean loaded;
    private boolean dirty;
    private boolean pendingResetAll;
    private boolean writerRunning;
    private boolean corruptPrimary;
    private boolean loadFailed;

    synchronized int stepFor(int profile) {
        if (dirty) {
            flush();
        } else {
            load();
        }
        String value = values.getProperty(Integer.toString(profile));
        if ("1".equals(value) || "2".equals(value) || "3".equals(value)) {
            return value.charAt(0) - '0';
        }
        return 0;
    }

    synchronized void save(int profile, int step) {
        load();
        String key = Integer.toString(profile);
        String value = Integer.toString(step);
        pendingRemovals.remove(key);
        if (!value.equals(values.getProperty(key))) {
            values.setProperty(key, value);
            dirty = true;
            log("SAVE profile=" + profile + " step=" + step);
        }
        writeIfReady();
    }

    synchronized void copy(int source, int target) {
        int step = stepFor(source);
        String event = " source=" + source + " target=" + target;
        if (step != 0) {
            save(target, step);
            log("COPY" + event + " step=" + step);
        } else if (loaded || pendingResetAll || pendingRemovals.contains(Integer.toString(source))) {
            reset(target);
            log("COPY" + event + " step=unset");
        } else {
            log("COPY_SOURCE_UNAVAILABLE" + event);
        }
    }

    synchronized void reset(int profile) {
        load();
        if (profile == 0) {
            dirty = dirty || !values.isEmpty() || !loaded;
            values.clear();
            pendingRemovals.clear();
            pendingResetAll = !loaded;
        } else {
            String key = Integer.toString(profile);
            boolean changed = values.remove(key) != null;
            if (!loaded && !pendingResetAll) {
                pendingRemovals.add(key);
            }
            dirty = dirty || changed || !loaded;
        }
        log(profile == 0 ? "RESET all" : "RESET profile=" + profile);
        writeIfReady();
    }

    private void load() {
        if (loaded) {
            return;
        }
        try {
            if (file.getParentFile() == null || !file.getParentFile().isDirectory()) {
                throw new IOException("storage directory unavailable");
            }
            Properties stored = pendingResetAll ? new Properties() : readStored(file);
            // Disk values are older than changes made while storage was unavailable.
            stored.keySet().removeAll(pendingRemovals);
            stored.putAll(values);
            values.clear();
            values.putAll(stored);
            pendingRemovals.clear();
            pendingResetAll = false;
            loaded = true;
            loadFailed = false;
            writeIfReady();
        } catch (Exception e) {
            if (!loadFailed) log("LOAD_FAILED path=" + file + " " + e);
            loadFailed = true;
        }
    }

    private Properties readStored(File file) throws IOException {
        if (file.exists()) {
            try {
                return read(file);
            } catch (IllegalArgumentException malformed) {
                corruptPrimary = true;
                dirty = true;
                log("LOAD_FAILED path=" + file + " " + malformed);
            }
        }
        File backup = new File(file.getPath() + ".bak");
        if (backup.exists()) {
            try {
                dirty = true;
                return read(backup);
            } catch (IllegalArgumentException malformed) {
                log("LOAD_FAILED path=" + backup + " " + malformed);
            }
        }
        return new Properties();
    }

    private static Properties read(File file) throws IOException {
        Properties result = new Properties();
        FileInputStream input = new FileInputStream(file);
        try { result.load(input); }
        finally { input.close(); }
        return result;
    }

    synchronized void flush() {
        if (dirty) {
            load();
            writeIfReady();
        }
    }

    private void writeIfReady() {
        if (!loaded || !dirty || writerRunning) return;
        try {
            Thread writer = new Thread(this, "HMI wheel heat preferences");
            writer.setDaemon(true);
            writer.setPriority(Thread.MIN_PRIORITY);
            writer.start();
            writerRunning = true;
        } catch (RuntimeException e) {
            log("WRITE_FAILED " + e);
        }
    }

    public void run() {
        boolean reported = false;
        for (;;) {
            Properties snapshot = new Properties();
            boolean quarantine;
            synchronized (this) {
                if (!dirty) {
                    writerRunning = false;
                    return;
                }
                snapshot.putAll(values);
                quarantine = corruptPrimary;
                dirty = false;
            }
            try {
                write(file, snapshot, quarantine);
                synchronized (this) { corruptPrimary = false; }
                reported = false;
            } catch (Exception e) {
                synchronized (this) { dirty = true; }
                if (!reported) log("WRITE_FAILED " + e);
                reported = true;
                try { Thread.sleep(5000); }
                catch (InterruptedException stop) {
                    synchronized (this) { writerRunning = false; }
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private static void write(File file, Properties snapshot, boolean quarantine) throws IOException {
        File temporary = new File(file.getPath() + ".tmp");
        File backup = new File(file.getPath() + ".bak");
        FileOutputStream output = new FileOutputStream(temporary);
        try {
            snapshot.store(output, "WheelHeatMemory");
            output.getFD().sync();
        } finally {
            output.close();
        }
        if (quarantine && file.exists()) {
            File rejected = new File(file.getPath() + ".corrupt");
            if (!rejected.exists() && !file.renameTo(rejected))
                throw new IOException("could not preserve " + file);
        }
        if (!temporary.renameTo(file)) {
            // Windows cannot rename over an existing file. QNX uses the atomic path above.
            if (!file.isFile() || (backup.exists() && !backup.delete()) || !file.renameTo(backup))
                throw new IOException("could not replace " + file);
            if (!temporary.renameTo(file)) {
                if (!backup.renameTo(file))
                    throw new IOException("replacement failed; original retained at " + backup);
                throw new IOException("could not replace " + file);
            }
        }
        if (backup.exists() && !backup.delete()) log("WRITE_WARNING old copy retained at " + backup);
    }

    static void log(String message) {
        if (message.startsWith("LOAD_FAILED") || message.startsWith("WRITE_FAILED")
                || message.startsWith("WRITE_WARNING") || message.startsWith("RESTORE_FAILED")
                || message.startsWith("QUEUE_FAILED") || message.startsWith("COPY_TARGET_MISMATCH")
                || message.startsWith("COPY_SOURCE_UNAVAILABLE")) {
            PatchLogger.WHEEL_HEAT.warn(message);
        } else {
            PatchLogger.WHEEL_HEAT.info(message);
        }
    }
}
