package hmi.patches.log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.util.Vector;

/** HMI stdout goes to QNX slog. DEBUG also records a bounded trace in RAM. */
public final class PatchLogger implements Runnable {
    public static final PatchLogger PARAMETERS = new PatchLogger("HMIParameters");
    public static final PatchLogger WHEEL_HEAT = new PatchLogger("WheelHeatMemory");
    public static final PatchLogger SPEED_WARNING = new PatchLogger("SpeedWarnFix");
    public static final PatchLogger QI_CHARGE = new PatchLogger("QiChargeIcon");
    public static final PatchLogger AWD = new PatchLogger("AWDOffroad");

    private static final int DEBUG = 0;
    private static final int INFO = 1;
    private static final int WARN = 2;
    private static final int ERROR = 3;
    private static final String[] LEVEL_NAMES = {"DEBUG", "INFO", "WARN", "ERROR"};
    private static final int LEVEL = configuredLevel();
    private static final int MAX_PENDING = 128;
    private static final int MAX_LINE_LENGTH = 2048;
    private static final long MAX_FILE_BYTES = 4 * 1024 * 1024;
    private static final Vector PENDING = new Vector();
    private static boolean writerStarted;
    private static int dropped;

    private final String tag;

    private PatchLogger(String tag) {
        this.tag = tag;
    }

    private static int configuredLevel() {
        try {
            String level = System.getProperty("hmi.log.level", "INFO").trim();
            for (int i = 0; i < LEVEL_NAMES.length; i++) {
                if (LEVEL_NAMES[i].equalsIgnoreCase(level)) return i;
            }
        } catch (SecurityException ignored) {
        }
        return INFO;
    }

    public static boolean isDebug() { return LEVEL == DEBUG; }
    public void debug(String message) { log(DEBUG, message, true); }
    public void info(String message) { log(INFO, message, true); }
    public void warn(String message) { log(WARN, message, true); }
    public void error(String message) { log(ERROR, message, true); }

    /** High frequency diagnostics go only to the DEBUG file. */
    public void trace(String message) { log(DEBUG, message, false); }

    private void log(int level, String message, boolean slog) {
        if (level < LEVEL) return;
        String line = "[" + tag + "][" + LEVEL_NAMES[level] + "] " + message;
        if (line.length() > MAX_LINE_LENGTH) line = line.substring(0, MAX_LINE_LENGTH);
        line = line.replace('\r', ' ').replace('\n', ' ');
        if (slog) emit(line);
        if (isDebug()) enqueue(System.currentTimeMillis() + " " + line);
    }

    private static void emit(String line) {
        try {
            System.out.println(line);
        } catch (RuntimeException ignored) {
            // Logging must not break HMI callbacks.
        }
    }

    private void enqueue(String line) {
        synchronized (PENDING) {
            if (PENDING.size() >= MAX_PENDING) {
                dropped++;
                return;
            }
            if (!writerStarted) {
                try {
                    Thread writer = new Thread(new PatchLogger("HMI-PATCHES"), "HMI patch log");
                    writer.setDaemon(true);
                    writer.start();
                    writerStarted = true;
                } catch (SecurityException denied) {
                    return;
                }
            }
            PENDING.addElement(line);
            PENDING.notifyAll();
        }
    }

    public void run() {
        String path;
        try {
            path = System.getProperty("hmi.log.file", "/dev/shmem/hmi-patches.log");
        } catch (SecurityException denied) {
            path = "/dev/shmem/hmi-patches.log";
        }
        boolean writeFailed = false;
        try {
            for (;;) {
                Object[] batch;
                int lost;
                synchronized (PENDING) {
                    while (PENDING.isEmpty()) PENDING.wait();
                    batch = PENDING.toArray();
                    PENDING.removeAllElements();
                    lost = dropped;
                    dropped = 0;
                }
                try {
                    append(new File(path), batch, lost);
                    writeFailed = false;
                } catch (IOException e) {
                    if (!writeFailed) emit("[HMI-PATCHES][WARN] DEBUG_FILE_FAILED " + e);
                    writeFailed = true;
                    Thread.sleep(1000);
                } catch (SecurityException e) {
                    emit("[HMI-PATCHES][WARN] DEBUG_FILE_FAILED " + e);
                    return;
                }
            }
        } catch (InterruptedException stop) {
            // HMI is stopping.
        }
    }

    private static void append(File file, Object[] batch, int lost) throws IOException {
        if (file.length() >= MAX_FILE_BYTES) {
            File old = new File(file.getPath() + ".1");
            if ((old.exists() && !old.delete()) || !file.renameTo(old)) {
                throw new IOException("Cannot rotate " + file);
            }
        }
        OutputStreamWriter out = new OutputStreamWriter(new FileOutputStream(file, true), "UTF-8");
        try {
            if (lost > 0) out.write(System.currentTimeMillis()
                    + " [HMI-PATCHES][WARN] DEBUG_DROPPED " + lost + "\n");
            for (int i = 0; i < batch.length; i++) {
                out.write((String) batch[i]);
                out.write('\n');
            }
        } finally {
            out.close();
        }
    }
}
