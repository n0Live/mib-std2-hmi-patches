package hmi.battery;

import java.io.IOException;
import java.nio.ByteBuffer;

final class IconPixels {
    private static final int BYTES = 54 * 54 * 4;

    private IconPixels() {
    }

    static ByteBuffer buffer(String icon) throws IOException {
        String runs;
        if ("battery.png".equals(icon)) runs = EmbeddedIcons.BATTERY;
        else if ("gearbox-c.png".equals(icon)) runs = EmbeddedIcons.GEARBOX_C;
        else if ("gearbox-f.png".equals(icon)) runs = EmbeddedIcons.GEARBOX_F;
        else throw new IOException("Unknown icon: " + icon);

        ByteBuffer pixels = ByteBuffer.allocateDirect(BYTES);
        for (int i = 0; i < runs.length(); i += 10) {
            int count = hexByte(runs, i) & 0xff;
            byte r = hexByte(runs, i + 2);
            byte g = hexByte(runs, i + 4);
            byte b = hexByte(runs, i + 6);
            byte a = hexByte(runs, i + 8);
            while (count-- > 0) {
                pixels.put(r).put(g).put(b).put(a);
            }
        }
        if (pixels.position() != BYTES) throw new IOException("Invalid pixels for " + icon);
        pixels.position(0);
        return pixels;
    }

    private static byte hexByte(String data, int offset) {
        return (byte)((Character.digit(data.charAt(offset), 16) << 4)
                | Character.digit(data.charAt(offset + 1), 16));
    }
}
