import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import javax.imageio.ImageIO;

/** Packs the dial artwork as a centered RGBA texture for the QNX renderer. */
public final class PrepareDrivetrain {
    private static final int DIAL_TEXTURE=256;
    private static final int WHEEL_TEXTURE=64;

    public static void main(String[] args) throws IOException {
        BufferedImage body=readArtwork(Paths.get(args[0]));
        BufferedImage wheel=readArtwork(Paths.get(args[1]));
        if (wheel.getWidth()!=WHEEL_TEXTURE || wheel.getHeight()!=WHEEL_TEXTURE)
            throw new IOException("Front wheel artwork must be centered on a 64 × 64 canvas");
        Path output=Paths.get(args[2]);
        Files.createDirectories(output);
        writeRgba(centerDial(body),output.resolve("drivetrain.rgba"));
        writeRgba(wheel,output.resolve("front-wheel.rgba"));
    }

    private static BufferedImage readArtwork(Path file) throws IOException {
        BufferedImage artwork=ImageIO.read(file.toFile());
        if (artwork==null || !artwork.getColorModel().hasAlpha())
            throw new IOException("Expected PNG artwork with an alpha channel: "+file);
        return artwork;
    }

    private static BufferedImage centerDial(BufferedImage source) throws IOException {
        int size=DIAL_TEXTURE;
        int left = source.getWidth(), top = source.getHeight(), right = -1, bottom = -1;
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                if ((source.getRGB(x, y) >>> 24) < 128) continue;
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
            }
        }
        int width = right-left+1, height = bottom-top+1;
        if (Math.min(width, height) < size || Math.abs(width-height) > Math.min(width, height)/20)
            throw new IOException("Expected a circular dial with a transparent surround");
        double scale = (double)size/Math.max(width, height);
        int scaledWidth = (int)Math.round(source.getWidth()*scale);
        int scaledHeight = (int)Math.round(source.getHeight()*scale);
        int x = (int)Math.round((size-(left+right)*scale)/2);
        int y = (int)Math.round((size-(top+bottom)*scale)/2);
        BufferedImage dial = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = dial.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.Src);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.drawImage(source, x, y, scaledWidth, scaledHeight, null);
        } finally {
            graphics.dispose();
        }
        return dial;
    }

    private static void writeRgba(BufferedImage dial,Path output) throws IOException {
        int width=dial.getWidth(),height=dial.getHeight();
        byte[] pixels = new byte[width*height*4];
        for (int row = 0; row < height; row++) for (int col = 0; col < width; col++) {
            int color = dial.getRGB(col, row);
            int index = (row*width+col)*4;
            pixels[index] = (byte)(color >>> 16);
            pixels[index+1] = (byte)(color >>> 8);
            pixels[index+2] = (byte)color;
            pixels[index+3] = (byte)(color >>> 24);
        }
        Files.write(output, pixels);
    }
}
