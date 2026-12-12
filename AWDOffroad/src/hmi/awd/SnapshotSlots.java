package hmi.awd;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/** Two-slot reader. Each owner polls on its own background thread. */
final class SnapshotSlots {
    private final Slot first;
    private final Slot second;

    SnapshotSlots(File root) {
        first = new Slot(new File(root, "awd-state-0.json"));
        second = new Slot(new File(root, "awd-state-1.json"));
    }

    AwdTelemetry.Snapshot read() { return AwdTelemetry.newer(first.read(), second.read()); }

    private static final class Slot {
        private final File file;
        private byte[] buffer = new byte[8193];
        private byte[] previous = new byte[8193];
        private int length = -1;
        private AwdTelemetry.Snapshot cached;

        Slot(File file) { this.file = file; }

        AwdTelemetry.Snapshot read() {
            try {
                int n = readBytes();
                if (n != length || !sameBytes(n)) {
                    cached = new AwdTelemetry.Snapshot(new String(buffer, 0, n, "UTF-8"));
                    byte[] spare = previous;
                    previous = buffer;
                    buffer = spare;
                    length = n;
                }
                return cached;
            } catch (IOException incomplete) {
                return null;
            } catch (RuntimeException invalid) {
                return null;
            }
        }

        private int readBytes() throws IOException {
            FileInputStream input = new FileInputStream(file);
            try {
                int size = 0;
                while (size < buffer.length) {
                    int count = input.read(buffer, size, buffer.length - size);
                    if (count < 0) return size;
                    if (count == 0) throw new IOException("Empty snapshot read");
                    size += count;
                }
                throw new IOException("Oversized snapshot");
            } finally { input.close(); }
        }

        private boolean sameBytes(int size) {
            for (int i = 0; i < size; i++) if (previous[i] != buffer[i]) return false;
            return true;
        }
    }
}
