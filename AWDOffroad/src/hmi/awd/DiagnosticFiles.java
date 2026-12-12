package hmi.awd;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.CRC32;
import hmi.patches.log.PatchLogger;

/** Flat files only: QNX /tmp is shared memory and need not support rename/mkdir. */
final class DiagnosticFiles {
    static final String SHA256 = "de8d34d470dd1923942c6658056c54ea027a910cc547526f65898709730b2f55";
    static final int BINARY_SIZE = 28168;
    static final long BINARY_CRC = 1013728945L;
    static final int LOG_LIMIT = 32768;
    final File root;
    private int slot;

    DiagnosticFiles(File root) { this.root = root; }

    File file(String suffix) { return new File(root, "awd-" + suffix); }

    synchronized void log(String message) {
        if (!PatchLogger.isDebug()) return;
        try {
            appendLog("jar-log",System.currentTimeMillis() + " " + clean(message) + "\n");
        } catch (Throwable ignored) { }
    }

    void appendLog(String name, String rows) throws IOException {
        if (!PatchLogger.isDebug()) return;
        byte[] data=rows.getBytes("UTF-8");
        File target=file(name+"-"+slot+".txt");
        boolean append=target.length()+data.length<=LOG_LIMIT;
        if (!append) {
            slot^=1;
            target=file(name+"-"+slot+".txt");
        }
        write(target,data,append);
    }

    void status(String phase, String detail, int sequence, String executable) throws IOException {
        if (!PatchLogger.isDebug()) return;
        String text = "schema=1\npatch=AWDOffroad\nphase=" + clean(phase)
            + "\ndetail=" + clean(detail) + "\nstatus_sequence=" + sequence
            + "\nupdated_wall_ms=" + System.currentTimeMillis()
            + "\nreceiver_sha256=" + SHA256 + "\nexecutable=" + clean(executable)
            + "\nsnapshot_prefix=/tmp/awd\nmeasurement_liveness=check_JSON_heartbeat_and_channel_TTL"
            + "\nwheel_speed_state=estimated_from_esp10\n";
        write(file("jar-status.txt"), text.getBytes("UTF-8"), false);
    }

    static String clean(String text) {
        if (text == null) return "";
        StringBuffer out = new StringBuffer();
        int limit = Math.min(text.length(), 1024);
        for (int i = 0; i < limit; i++) {
            char c = text.charAt(i);
            out.append(c >= 32 && c <= 126 ? c : ' ');
        }
        return out.toString();
    }

    static void write(File path, byte[] bytes, boolean append) throws IOException {
        FileOutputStream out = new FileOutputStream(path.getPath(), append);
        try { out.write(bytes); } finally { out.close(); }
    }

    static byte[] read(InputStream input, int limit) throws IOException {
        try {
            byte[] bytes = new byte[limit + 1];
            int length = 0;
            while (length < bytes.length) {
                int n = input.read(bytes, length, bytes.length - length);
                if (n < 0) break;
                if (n == 0) throw new IOException("Zero-length input read");
                length += n;
            }
            if (length > limit) throw new IOException("File exceeds size limit");
            byte[] result = new byte[length];
            System.arraycopy(bytes, 0, result, 0, length);
            return result;
        } finally { input.close(); }
    }

    static byte[] read(File file, int limit) throws IOException {
        return read(new FileInputStream(file), limit);
    }

    static boolean valid(byte[] data) {
        CRC32 crc = new CRC32();
        crc.update(data);
        return data.length == BINARY_SIZE && crc.getValue() == BINARY_CRC;
    }

    static File extract(InputStream resource, File destination) throws IOException {
        if (resource == null) throw new IOException("Embedded receiver missing");
        byte[] data = read(resource, BINARY_SIZE);
        if (!valid(data)) throw new IOException("Embedded receiver checksum mismatch");
        if (!destination.createNewFile()) {
            if (matches(destination)) return destination;
            File parent = destination.getParentFile();
            String prefix = destination.getName() + "-";
            String[] names = parent.list();
            for (int i = 0; names != null && i < names.length; i++) {
                if (!names[i].startsWith(prefix) || !names[i].endsWith(".elf")) continue;
                File copy = new File(parent, names[i]);
                if (matches(copy)) return copy;
            }
            // A previous HMI may have interrupted extraction. Leave its path alone.
            destination = File.createTempFile(prefix, ".elf", parent);
        }
        boolean verified = false;
        try {
            write(destination, data, false);
            if (!matches(destination)) throw new IOException("J5 executable read-back failed");
            verified = true;
            return destination;
        } finally {
            if (!verified) destination.delete();
        }
    }

    private static boolean matches(File path) throws IOException {
        return path.length() == BINARY_SIZE && valid(read(path, BINARY_SIZE));
    }
}
