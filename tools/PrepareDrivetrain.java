import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import javax.imageio.ImageIO;

/** Packs the AWD dial artwork as RGBA textures for the QNX renderer. */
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
        writeRgba(transparentDrivetrain(centerDial(body)),output.resolve("drivetrain.rgba"));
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

    private static BufferedImage transparentDrivetrain(BufferedImage dial) {
        int size=DIAL_TEXTURE;
        // The source has a dark dial painted behind the lighter vehicle artwork.
        for (int y=0; y<size; y++) for (int x=0; x<size; x++) {
            int argb=dial.getRGB(x,y);
            int brightness=Math.max((argb>>>16)&255,Math.max((argb>>>8)&255,argb&255));
            int coverage=Math.min(48,Math.max(0,brightness-16));
            int alpha=(argb>>>24)*coverage/48;
            dial.setRGB(x,y,alpha==0 ? 0 : (alpha<<24)|(argb&0x00ffffff));
        }
        // Retain the local backing for the clutch figure over the body outline.
        BufferedImage artwork=new BufferedImage(size,size,BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics=artwork.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setColor(new Color(0,0,0,128));
            graphics.fillRoundRect(68,117,118,36,10,10);
            graphics.drawImage(dial,0,0,null);
        } finally {
            graphics.dispose();
        }
        return artwork;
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
