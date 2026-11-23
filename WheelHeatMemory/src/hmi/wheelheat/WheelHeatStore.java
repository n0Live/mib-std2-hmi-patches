package hmi.wheelheat;

import hmi.patches.log.PatchLogger;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;

final class WheelHeatStore {
    private static final String DEFAULT_PATH = "/tsd/var/wheel-heat-memory.properties";
    private final Properties values = new Properties();
    private final Set pendingRemovals = new HashSet();
    private boolean loaded;
    private boolean dirty;
    private boolean pendingResetAll;

    int stepFor(int profile) {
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

    void save(int profile, int step) {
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

    void copy(int source, int target) {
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

    void reset(int profile) {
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

    private static File path() {
        return new File(System.getProperty("hmi.wheelheat.memory.path", DEFAULT_PATH));
    }

    private void load() {
        if (loaded) {
            return;
        }
        File file = null;
        try {
            file = path();
            if (file.getParentFile() == null || !file.getParentFile().isDirectory()) {
                throw new IOException("storage directory unavailable");
            }
            File backup = new File(file.getPath() + ".bak");
            if (!file.exists() && backup.exists() && !backup.renameTo(file)) {
                throw new IOException("could not recover " + backup);
            }
            Properties stored = new Properties();
            if (!pendingResetAll && file.exists()) {
                FileInputStream input = new FileInputStream(file);
                try {
                    stored.load(input);
                } finally {
                    input.close();
                }
            }
            // Disk values are older than changes made while storage was unavailable.
            stored.keySet().removeAll(pendingRemovals);
            stored.putAll(values);
            values.clear();
            values.putAll(stored);
            pendingRemovals.clear();
            pendingResetAll = false;
            loaded = true;
        } catch (IOException e) {
            log("LOAD_FAILED path=" + file + " " + e);
        } catch (IllegalArgumentException e) {
            log("LOAD_FAILED path=" + file + " " + e);
        } catch (SecurityException e) {
            log("LOAD_FAILED path=" + file + " " + e);
        }
    }

    void flush() {
        if (dirty) {
            load();
            writeIfReady();
        }
    }

    private void writeIfReady() {
        if (!loaded || !dirty) {
            return;
        }
        File file = null;
        try {
            file = path();
            File temporary = new File(file.getPath() + ".tmp");
            FileOutputStream output = new FileOutputStream(temporary);
            try {
                values.store(output, "WheelHeatMemory");
                output.getFD().sync();
            } finally {
                output.close();
            }
            if (!temporary.renameTo(file)) {
                // Windows cannot rename over an existing file. QNX uses the atomic path above.
                File backup = new File(file.getPath() + ".bak");
                if (!file.isFile() || backup.exists() || !file.renameTo(backup)) {
                    throw new IOException("could not replace " + file);
                }
                if (!temporary.renameTo(file)) {
                    if (!backup.renameTo(file)) {
                        throw new IOException("replacement failed; original retained at " + backup);
                    }
                    throw new IOException("could not replace " + file);
                }
                if (!backup.delete()) {
                    log("WRITE_WARNING old copy retained at " + backup);
                }
            }
            dirty = false;
            log("STORE_WRITTEN path=" + file);
        } catch (IOException e) {
            log("WRITE_FAILED path=" + file + " " + e);
        } catch (SecurityException e) {
            log("WRITE_FAILED path=" + file + " " + e);
        }
    }

    static void log(String message) {
        if (message.startsWith("LOAD_FAILED") || message.startsWith("WRITE_FAILED")
                || message.startsWith("WRITE_WARNING") || message.startsWith("RESTORE_FAILED")
                || message.startsWith("QUEUE_FAILED") || message.startsWith("COPY_TARGET_MISMATCH")
                || message.startsWith("COPY_SOURCE_UNAVAILABLE")) {
            PatchLogger.WHEEL_HEAT.warn(message);
        } else if (message.startsWith("STORE_WRITTEN")) {
            PatchLogger.WHEEL_HEAT.trace(message);
        } else {
            PatchLogger.WHEEL_HEAT.info(message);
        }
    }
}
