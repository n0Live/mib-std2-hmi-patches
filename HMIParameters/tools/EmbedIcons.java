import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import javax.imageio.ImageIO;

public final class EmbedIcons {
    public static void main(String[] args) throws Exception {
        StringBuilder java = new StringBuilder("package hmi.battery;\nfinal class EmbeddedIcons {\n");
        writeIcon(java, args[0], "BATTERY", "battery.png");
        writeIcon(java, args[0], "GEARBOX_C", "gearbox-c.png");
        writeIcon(java, args[0], "GEARBOX_F", "gearbox-f.png");
        java.append("}\n");
        Files.write(Paths.get(args[1]), java.toString().getBytes(StandardCharsets.US_ASCII));
    }

    private static void writeIcon(StringBuilder java, String assets, String constant, String name) throws Exception {
        BufferedImage image = ImageIO.read(Paths.get(assets, name).toFile());
        if (image.getWidth() != 54 || image.getHeight() != 54) throw new IllegalStateException(name);
        int[] pixels = image.getRGB(0, 0, 54, 54, null, 0, 54);
        StringBuilder runs = new StringBuilder();
        for (int i = 0; i < pixels.length; ) {
            int length = 1;
            while (length < 255 && i + length < pixels.length && pixels[i] == pixels[i + length]) length++;
            int argb = pixels[i];
            int rgba = (argb << 8) | (argb >>> 24);
            runs.append(String.format("%02x%08x", length, rgba));
            i += length;
        }
        java.append("    static final String ").append(constant).append(" =\n");
        for (int i = 0; i < runs.length(); i += 80) {
            java.append("        \"").append(runs, i, Math.min(i + 80, runs.length())).append("\"");
            java.append(i + 80 >= runs.length() ? ";\n" : " +\n");
        }
    }
}
