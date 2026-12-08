package hmi.parameters;

import hmi.patches.log.PatchLogger;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Properties;

/** Owns disk access for gauge selections. UI callers only inspect or change memory. */
final class SelectionStore implements Runnable {
    private final File file;
    private final File temporary;
    private final File backup;
    private Properties choices;
    private boolean dirty;
    private boolean urgent;
    private int revision;
    private boolean started;

    SelectionStore(File file) {
        this.file = file;
        temporary = new File(file.getPath() + ".tmp");
        backup = new File(file.getPath() + ".bak");
    }

    synchronized void start() {
        if (started) return;
        Thread worker = new Thread(this, "HMI instrument selections");
        worker.setDaemon(true);
        worker.setPriority(Thread.MIN_PRIORITY);
        worker.start();
        started = true;
    }

    synchronized boolean ready() { return choices != null; }

    synchronized String get(String key) { return choices == null ? null : choices.getProperty(key); }

    synchronized void remember(String key, String name) {
        if (choices == null || name.equals(choices.getProperty(key))) return;
        choices.setProperty(key, name);
        revision++;
        dirty = true;
        notifyAll();
    }

    synchronized void flush() {
        if (!dirty) return;
        urgent = true;
        notifyAll();
    }

    public void run() {
        try {
            load();
            boolean reported = false;
            for (;;) {
                Properties snapshot = nextWrite();
                try {
                    write(snapshot);
                    reported = false;
                } catch (Exception failure) {
                    synchronized (this) { dirty = true; }
                    if (!reported) PatchLogger.PARAMETERS.warn("Cannot save gauge selections: " + failure);
                    reported = true;
                    Thread.sleep(5000);
                }
            }
        } catch (InterruptedException stop) {
            Thread.currentThread().interrupt();
        }
    }

    private void load() throws InterruptedException {
        boolean reported = false;
        for (;;) {
            try {
                Properties saved = read();
                synchronized (this) { choices = saved; }
                return;
            } catch (Exception failure) {
                if (!reported) PatchLogger.PARAMETERS.warn("Cannot load gauge selections: " + failure);
                reported = true;
                Thread.sleep(2000);
            }
        }
    }

    private Properties read() throws IOException {
        File parent = file.getAbsoluteFile().getParentFile();
        if (parent == null || !parent.isDirectory()) throw new IOException("Storage unavailable: " + parent);
        if (file.exists()) return read(file);
        return backup.exists() ? read(backup) : new Properties();
    }

    private static Properties read(File source) throws IOException {
        Properties saved = new Properties();
        FileInputStream in = new FileInputStream(source);
        try { saved.load(in); }
        finally { in.close(); }
        return saved;
    }

    private synchronized Properties nextWrite() throws InterruptedException {
        while (!dirty) wait();
        while (!urgent) {
            int pending = revision;
            wait(500);
            if (pending == revision) break;
        }
        Properties snapshot = new Properties();
        snapshot.putAll(choices);
        dirty = urgent = false;
        return snapshot;
    }

    private void write(Properties snapshot) throws IOException {
        FileOutputStream out = new FileOutputStream(temporary);
        try {
            snapshot.store(out, "HMI Parameters: instrument names per tube");
            out.getFD().sync();
        } finally { out.close(); }
        if (!temporary.renameTo(file)) {
            // Some JVMs require the rename destination to be absent.
            if (!file.exists() || (backup.exists() && !backup.delete()) || !file.renameTo(backup))
                throw new IOException("Cannot replace " + file);
            if (!temporary.renameTo(file)) {
                backup.renameTo(file);
                throw new IOException("Cannot publish " + file);
            }
        }
        if (backup.exists()) backup.delete();
    }
}
